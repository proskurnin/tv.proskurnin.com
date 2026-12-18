package main

import (
	"bytes"
	"crypto/sha256"
	"encoding/json"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
)

var clipPath = regexp.MustCompile(`^/tv-api/v1/dream/clip/([a-z0-9]{1,40})[.]mp4$`)

// When the local media library is absent, retain the existing relay route.
func serveDream(w http.ResponseWriter, path, root string) bool {
	f, e := os.Open(filepath.Join(root, "catalog.json"))
	if e != nil {
		return false
	}
	defer f.Close()
	var catalog struct {
		Clips []map[string]json.RawMessage `json:"clips"`
	}
	raw, e := io.ReadAll(io.LimitReader(f, 262145))
	if e != nil || len(raw) > 262144 || json.Unmarshal(raw, &catalog) != nil || catalog.Clips == nil {
		return false
	}
	w.Header().Set("Cache-Control", "private, no-store")
	w.Header().Set("X-TV-Media", "go")
	match := clipPath.FindStringSubmatch(path)
	for _, clip := range catalog.Clips {
		for k := range clip {
			switch k {
			case "id", "name", "bytes", "sha256", "duration_seconds", "fps":
			default:
				delete(clip, k)
			}
		}
		if match == nil || string(clip["id"]) != strconv.Quote(match[1]) {
			continue
		}
		name := filepath.Join(root, match[1]+".mp4")
		info, err := os.Lstat(name)
		if err != nil || !info.Mode().IsRegular() || info.Size() > 40000000 {
			break
		}
		video, err := os.Open(name)
		if err != nil {
			break
		}
		defer video.Close()
		actual, err := video.Stat()
		if err != nil || !os.SameFile(info, actual) || actual.Size() != info.Size() {
			break
		}
		w.Header().Set("Content-Type", "video/mp4")
		w.Header().Set("Content-Length", strconv.FormatInt(info.Size(), 10))
		_, _ = io.CopyN(w, video, info.Size())
		return true
	}
	if path == "/tv-api/v1/dream/catalog" {
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(object{"version": 1, "clips": catalog.Clips})
	} else {
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(404)
		_, _ = io.WriteString(w, `{"error":"media_unavailable"}`)
	}
	return true
}

// Short-lived, per-device working set. Never store query text, credentials,
// errors, AI responses or subscriber data. Provider policy remains upstream.
type movieItem struct {
	key    [32]byte
	until  time.Time
	data   []byte
	header http.Header
}
type movieCache struct {
	backend http.RoundTripper
	clock   func() time.Time
	mu      sync.Mutex
	items   []movieItem
	size    int
}

func (c *movieCache) RoundTrip(r *http.Request) (*http.Response, error) {
	if r.Method != "GET" || !strings.HasPrefix(r.URL.Path, "/tv-api/v1/tmdb/") {
		return c.backend.RoundTrip(r)
	}
	key := sha256.Sum256([]byte(r.Header.Get("Authorization") + "\x00" + r.URL.RequestURI()))
	now := c.clock()
	c.mu.Lock()
	for _, item := range c.items {
		if item.key == key && now.Before(item.until) {
			c.mu.Unlock()
			h := item.header.Clone()
			h.Set("X-TV-Movie-Cache", "hit")
			h.Set("Age", strconv.Itoa(int(now.Sub(item.until.Add(-time.Minute))/time.Second)))
			return &http.Response{StatusCode: 200, Header: h, Body: io.NopCloser(bytes.NewReader(item.data)), ContentLength: int64(len(item.data)), Request: r}, nil
		}
	}
	c.mu.Unlock()
	res, err := c.backend.RoundTrip(r)
	if err != nil || res.StatusCode != 200 || res.Header.Get("Cache-Control") != "private, max-age=3600" || res.ContentLength <= 0 || res.ContentLength > 1048576 {
		return res, err
	}
	defer res.Body.Close()
	data, err := io.ReadAll(io.LimitReader(res.Body, res.ContentLength+1))
	if err != nil {
		return nil, err
	}
	if int64(len(data)) != res.ContentLength {
		return nil, io.ErrUnexpectedEOF
	}
	res.Body = io.NopCloser(bytes.NewReader(data))
	h := make(http.Header)
	for _, k := range []string{"Content-Type", "Cache-Control", "Content-Length", "X-API-Egress"} {
		h.Set(k, res.Header.Get(k))
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	for len(c.items) >= 64 || c.size+len(data) > 8<<20 {
		c.size -= len(c.items[0].data)
		c.items[0] = movieItem{}
		c.items = c.items[1:]
	}
	c.items = append(c.items, movieItem{key, now.Add(time.Minute), data, h})
	c.size += len(data)
	res.Header.Set("X-TV-Movie-Cache", "miss")
	return res, nil
}
