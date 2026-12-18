package main

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/json"
	"io"
	"net/http"
	"net/url"
	"os"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
	"unicode/utf8"
)

var (
	errorCode  = regexp.MustCompile("^[a-z_]{1,48}$")
	moviePath  = regexp.MustCompile("^/movie/[0-9]{1,10}$")
	posterPath = regexp.MustCompile(`^/poster/[A-Za-z0-9_-]+[.]jpg$`)
	watchPath  = regexp.MustCompile("^/movie/[0-9]{1,10}/watch/providers$")
	seriesPath = regexp.MustCompile("^/collection/[1-9][0-9]{0,9}$")
	numeric    = regexp.MustCompile("^[0-9]{1,4}$")
	genres     = regexp.MustCompile("^([0-9]{1,5}(,[0-9]{1,5})*)?$")
	language   = regexp.MustCompile("^[a-z]{2}$")
	apiKey     = regexp.MustCompile("^[a-fA-F0-9]{32}$")
)

func movieQuery(path, query string) (url.Values, bool) {
	if posterPath.MatchString(path) || watchPath.MatchString(path) {
		return url.Values{}, query == ""
	}
	if seriesPath.MatchString(path) {
		return url.Values{"language": {"ru-RU"}}, query == "language=ru-RU"
	}
	if path != "/search/movie" && path != "/discover/movie" && !moviePath.MatchString(path) {
		return nil, false
	}
	q, err := url.ParseQuery(query)
	if err != nil || strings.Count(query, "&") >= 12 || strings.HasPrefix(query, "&") || strings.HasSuffix(query, "&") || strings.Contains(query, "&&") {
		return nil, false
	}
	if query != "" {
		for _, field := range strings.Split(query, "&") {
			if !strings.Contains(field, "=") {
				return nil, false
			}
		}
	}
	for k, v := range q {
		if len(v) != 1 || !utf8.ValidString(v[0]) || utf8.RuneCountInString(v[0]) > 180 {
			return nil, false
		}
		x := v[0]
		ok := false
		switch k {
		case "query":
			ok = true
		case "language":
			ok = x == "ru-RU"
		case "include_adult":
			ok = x == "false"
		case "sort_by":
			ok = x == "popularity.desc"
		case "append_to_response":
			ok = x == "keywords" && moviePath.MatchString(path)
		case "year", "vote_count.gte", "with_runtime.lte":
			ok = numeric.MatchString(x)
		case "with_genres", "without_genres":
			ok = genres.MatchString(x)
		case "with_original_language":
			ok = language.MatchString(x)
		}
		if !ok {
			return nil, false
		}
	}
	return q, path != "/search/movie" || strings.TrimSpace(q.Get("query")) != ""
}

type tmdbResult struct {
	key   [32]byte
	body  []byte
	route string
	until time.Time
}
type tmdbStore struct {
	mu    sync.Mutex
	items []tmdbResult
	size  int
	pause [2]time.Time
}

func (s *providerRelay) movie(w http.ResponseWriter, r *http.Request, fail func(int, string)) {
	path := strings.TrimPrefix(r.URL.Path, apiPrefix+"tmdb")
	q, ok := movieQuery(path, r.URL.RawQuery)
	if !ok {
		fail(400, "invalid_parameters")
		return
	}
	poster := posterPath.MatchString(path)
	kind := "application/json; charset=utf-8"
	group := 0
	ttl := time.Hour
	if poster {
		kind = "image/jpeg"
		group = 1
		ttl = 24 * time.Hour
	}
	key := sha256.Sum256([]byte(path + "?" + q.Encode()))
	send := func(item tmdbResult) {
		w.Header().Set("Content-Type", kind)
		w.Header().Set("Cache-Control", "private, max-age=3600")
		w.Header().Set("Content-Length", strconv.Itoa(len(item.body)))
		w.Header().Set("X-API-Egress", item.route)
		_, _ = w.Write(item.body)
	}
	c := &s.movies
	c.mu.Lock()
	for _, item := range c.items {
		if item.key == key && time.Now().Before(item.until) {
			c.mu.Unlock()
			send(item)
			return
		}
	}
	direct := !time.Now().Before(c.pause[group])
	c.mu.Unlock()
	var data []byte
	route := "ru"
	if direct {
		data = s.directMovie(r.Context(), path, q, poster)
		if data == nil && r.Context().Err() == nil {
			c.mu.Lock()
			c.pause[group] = time.Now().Add(time.Minute)
			c.mu.Unlock()
		}
	}
	if data == nil && r.Context().Err() == nil {
		route = "us"
		data = s.fetchMovie(r.Context(), path, poster, workerURL+"tmdb"+path+"?"+r.URL.RawQuery, s.Worker, 10*time.Second)
	}
	if data == nil {
		fail(503, "tmdb_unavailable")
		return
	}
	result := tmdbResult{key, data, route, time.Now().Add(ttl)}
	c.mu.Lock()
	for len(c.items) >= 128 || c.size+len(data) > 16<<20 {
		c.size -= len(c.items[0].body)
		c.items[0] = tmdbResult{}
		c.items = c.items[1:]
	}
	c.size += len(data)
	c.items = append(c.items, result)
	c.mu.Unlock()
	send(result)
}

func (s *providerRelay) fetchMovie(ctx context.Context, path string, poster bool, address, auth string, timeout time.Duration) []byte {
	b, status := s.request(ctx, address, auth, nil, false, timeout, 1048576)
	if status != 200 {
		return nil
	}
	if poster {
		if !bytes.HasPrefix(b, []byte{255, 216, 255}) {
			return nil
		}
		return b
	}
	var obj map[string]json.RawMessage
	if json.Unmarshal(b, &obj) != nil || obj == nil {
		return nil
	}
	if moviePath.MatchString(path) && bytes.HasPrefix(obj["belongs_to_collection"], []byte("{")) && string(obj["belongs_to_collection"]) != "{}" {
		obj["collection_lookup"] = json.RawMessage("true")
		b, _ = json.Marshal(obj)
	}
	if len(b) > 1048576 {
		return nil
	}
	return b
}

func (s *providerRelay) directMovie(ctx context.Context, path string, q url.Values, poster bool) []byte {
	if poster {
		return s.fetchMovie(ctx, path, poster, "https://image.tmdb.org/t/p/w342"+strings.TrimPrefix(path, "/poster"), "", 4*time.Second)
	} else {
		auth := "Bearer " + s.TMDB
		if apiKey.MatchString(s.TMDB) {
			q.Set("api_key", s.TMDB)
			auth = ""
		}
		return s.fetchMovie(ctx, path, poster, "https://api.themoviedb.org/3"+path+"?"+q.Encode(), auth, 4*time.Second)
	}
}

// US worker invokes this only on cache misses. The credential and search
// parameters stay off the command line. This mode has no relay fallback.
func lookupMovie(in io.Reader, out io.Writer, client *http.Client) bool {
	var input struct{ Path, Query, Credential string }
	b, e := io.ReadAll(io.LimitReader(in, 16385))
	if e != nil || len(b) > 16384 || json.Unmarshal(b, &input) != nil || input.Credential == "" {
		return false
	}
	q, ok := movieQuery(input.Path, input.Query)
	if !ok {
		return false
	}
	s := providerRelay{client: client, TMDB: input.Credential}
	data := s.directMovie(context.Background(), input.Path, q, posterPath.MatchString(input.Path))
	if data == nil {
		return false
	}
	_, e = out.Write(data)
	return e == nil
}
func movieCLI() {
	client := &http.Client{CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }, Transport: &http.Transport{}}
	if !lookupMovie(os.Stdin, os.Stdout, client) {
		os.Exit(1)
	}
}
