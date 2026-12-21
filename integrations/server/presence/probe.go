package main

import (
	"net/http"
	"sync"
	"time"
)

// One process-wide sliding window for the synthetic identity, independent of
// IP, provider, and TV requests. A restart begins a new window.
type probeWindow struct {
	mu   sync.Mutex
	next int
	used [11]time.Time
}

func (p *probeWindow) reserve(now time.Time) time.Duration {
	p.mu.Lock()
	defer p.mu.Unlock()
	oldest := p.used[p.next]
	if !oldest.IsZero() {
		if wait := oldest.Add(30 * time.Minute).Sub(now); wait > 0 {
			return wait
		}
	}
	p.used[p.next] = now
	p.next = (p.next + 1) % len(p.used)
	return 0
}

func dataPath(path string) bool {
	switch path {
	case apiPrefix + "weather/open_meteo", apiPrefix + "weather/wttr", apiPrefix + "rates":
		return true
	}
	return false
}

func syntheticRead(r *http.Request) bool {
	if r.Method != "GET" || r.ContentLength != 0 || len(r.TransferEncoding) != 0 ||
		r.URL.EscapedPath() != r.URL.Path || len(r.Header.Values("X-TV-Subscribers")) != 0 ||
		r.URL.ForceQuery || len(r.URL.RawQuery) > 4096 {
		return false
	}
	if dataPath(r.URL.Path) || r.URL.Path == authCheck || r.URL.Path == gatewayHealth {
		return r.URL.RawQuery == ""
	}
	switch r.URL.Path {
	case apiPrefix + "youtube/channel":
		switch r.URL.RawQuery {
		case "", "interval=300", "interval=600", "interval=900", "interval=1800", "interval=3600":
			return true
		}
	case apiPrefix + "tmdb/search/movie":
		q, ok := movieQuery("/search/movie", r.URL.RawQuery)
		if !ok {
			return false
		}
		for k := range q {
			if k != "query" && k != "language" && k != "include_adult" {
				return false
			}
		}
		return true
	}
	return false
}
