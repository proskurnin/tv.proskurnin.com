package main

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"log"
	"net/http"
	"os"
	"strconv"
	"strings"
	"time"
)

const apiPrefix = "/tv-api/v1/"
const workerURL = "http://127.0.0.1:18888/v1/"

type providerRelay struct {
	auth       credentials
	TMDB       string `json:"tmdb_credential"`
	Worker     string `json:"relay_authorization"`
	client     *http.Client
	movies     tmdbStore
	slots      chan struct{}
	probeSlots chan struct{}
}

func relayRoute(path string) bool {
	if !strings.HasPrefix(path, apiPrefix) {
		return false
	}
	name := strings.TrimPrefix(path, apiPrefix)
	return path == authCheck || name == "youtube/channel" || strings.HasPrefix(name, "tmdb/") || postLimits[name] > 0
}
func runRelay(path string) {
	// systemd grants the service read access via an ACL in a private mount.
	// Only use this loader for the named credential, never for ordinary files.
	dir := os.Getenv("CREDENTIALS_DIRECTORY")
	if dir != "/run/credentials/proskurnin-relay.service" || path != dir+"/relay.json" {
		log.Fatal("invalid relay credential path")
	}
	info, e := os.Lstat(path)
	if e != nil || !info.Mode().IsRegular() || info.Mode().Perm()&^os.FileMode(0440) != 0 || info.Size() > 65536 {
		log.Fatal("invalid relay credential mode")
	}
	b, e := os.ReadFile(path)
	if e != nil {
		log.Fatal("cannot read relay credential")
	}
	auth, e := parseCredentials(b)
	if e != nil {
		log.Fatal("invalid relay hashes")
	}
	s := &providerRelay{auth: auth, slots: make(chan struct{}, 24), probeSlots: make(chan struct{}, 2), client: &http.Client{
		Transport:     &http.Transport{IdleConnTimeout: 30 * time.Second, MaxIdleConns: 12},
		CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse },
	}}
	if json.Unmarshal(b, s) != nil || s.TMDB == "" || s.Worker == "" {
		log.Fatal("missing provider config")
	}
	server := http.Server{Addr: "127.0.0.1:18794", Handler: s, ReadTimeout: 5 * time.Second, WriteTimeout: 52 * time.Second, IdleTimeout: 30 * time.Second, MaxHeaderBytes: 8192}
	log.Fatal(server.ListenAndServe())
}
func (s *providerRelay) request(ctx context.Context, address, auth string, body []byte, subs bool, timeout time.Duration, limit int64) ([]byte, int) {
	ctx, cancel := context.WithTimeout(ctx, timeout)
	defer cancel()
	method := "GET"
	if body != nil {
		method = "POST"
	}
	req, e := http.NewRequestWithContext(ctx, method, address, bytes.NewReader(body))
	if e != nil {
		return nil, 0
	}
	req.Header.Set("User-Agent", "ProskurninTV/1.18")
	if auth != "" {
		req.Header.Set("Authorization", auth)
	}
	if subs {
		req.Header.Set("X-TV-Subscribers", "1")
	}
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	res, e := s.client.Do(req)
	if e != nil {
		return nil, 0
	}
	defer res.Body.Close()
	b, e := io.ReadAll(io.LimitReader(res.Body, limit+1))
	if e != nil || int64(len(b)) > limit {
		return nil, 0
	}
	return b, res.StatusCode
}
func (s *providerRelay) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-TV-Relay", "go")
	fail := func(status int, reason string) {
		w.WriteHeader(status)
		_ = json.NewEncoder(w).Encode(object{"error": reason})
	}
	id := s.auth.identify(r.Header.Get("Authorization"))
	if id == "" || len(r.Header.Values("Authorization")) != 1 {
		fail(401, "unauthorized")
		return
	}
	if id == syntheticID && syntheticRead(r) && r.URL.Path == authCheck {
		_ = json.NewEncoder(w).Encode(object{"ok": true, "generation": false})
		return
	}
	if id == "serverops-monitor" || r.URL.Path == authCheck || (id == syntheticID && (!syntheticRead(r) || !relayRoute(r.URL.Path))) {
		fail(403, "forbidden")
		return
	}
	if !gatewayRoute(r) || !relayRoute(r.URL.Path) {
		fail(400, "invalid_parameters")
		return
	}
	slots := s.slots
	if id == syntheticID {
		slots = s.probeSlots
	}
	select {
	case slots <- struct{}{}:
		defer func() { <-slots }()
	default:
		fail(503, "rate_limit")
		return
	}
	path := strings.TrimPrefix(r.URL.Path, apiPrefix)
	if strings.HasPrefix(path, "tmdb/") {
		s.movie(w, r, fail)
		return
	}
	var body []byte
	subs := false
	limit := int64(1048576)
	if path == "youtube/channel" {
		q := r.URL.RawQuery
		switch q {
		case "":
			q = "interval=300"
		case "interval=300", "interval=600", "interval=900", "interval=1800", "interval=3600":
		default:
			fail(400, "invalid_parameters")
			return
		}
		path += "?" + q
		subs = r.Header.Get("X-TV-Subscribers") == "1" && len(r.Header.Values("X-TV-Subscribers")) == 1
	} else {
		var e error
		body, e = io.ReadAll(io.LimitReader(r.Body, postLimits[path]+1))
		if e != nil || int64(len(body)) != r.ContentLength || !validAI(path, body) {
			fail(400, "invalid_parameters")
			return
		}
		if path == "ai/speech" {
			limit = 1500000
		}
	}
	b, status := s.request(r.Context(), workerURL+path, s.Worker, body, subs, 45*time.Second, limit)
	if status != 200 || !json.Valid(b) {
		var result struct{ Error string }
		if status >= 400 && json.Unmarshal(b, &result) == nil && errorCode.MatchString(result.Error) {
			fail(503, result.Error)
		} else {
			fail(503, "us_worker_unavailable")
		}
		return
	}
	w.Header().Set("Content-Length", strconv.Itoa(len(b)))
	_, _ = w.Write(b)
}
