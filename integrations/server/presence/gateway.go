package main

import (
	"encoding/json"
	"io"
	"log"
	"net/http"
	"net/http/httputil"
	"net/url"
	"os"
	"strconv"
	"strings"
	"time"
)

// This identity is never a TV. Keep the same allowlist at both hops.
const syntheticID = "tv-synthetic-monitor"
const authCheck = apiPrefix + "ai/auth-check"
const gatewayHealth = apiPrefix + "health"

// The existing worker contracts remain the authority on request fields.
// This edge accepts only named routes, not caller-supplied upstreams.
var postLimits = map[string]int64{
	"ai/chat": 32768, "ai/movies": 98304, "ai/cinema": 4096, "ai/speech": 4096, "ai/transcribe": 1010000,
}

func gatewayRoute(r *http.Request) bool {
	const prefix = "/tv-api/v1/"
	if !strings.HasPrefix(r.URL.Path, prefix) || r.URL.EscapedPath() != r.URL.Path || strings.ContainsAny(r.URL.Path, "\\\r\n") {
		return false
	}
	path := strings.TrimPrefix(r.URL.Path, prefix)
	if r.Method == "POST" {
		return r.ContentLength > 0 && r.ContentLength <= postLimits[path] && r.URL.RawQuery == ""
	}
	if r.Method != "GET" || r.ContentLength != 0 || len(r.URL.RawQuery) > 4096 {
		return false
	}
	for _, part := range strings.Split(path, "/") {
		if part == "" || part == "." || part == ".." {
			return false
		}
	}
	switch {
	case path == "youtube/channel", strings.HasPrefix(path, "tmdb/"):
		return true
	case path == "network/speed", strings.HasPrefix(path, "dream/"):
		return r.URL.RawQuery == ""
	}
	return false
}

func newGateway(s *service) http.Handler {
	return gatewayWithTransport(s, &http.Transport{ResponseHeaderTimeout: 50 * time.Second, DisableCompression: true})
}
func gatewayWithTransport(s *service, transport http.RoundTripper) http.Handler {
	return gatewayMedia(s, transport, "/opt/proskurnin-api/dream-media")
}
func gatewayMedia(s *service, transport http.RoundTripper, root string) http.Handler {
	var budget probeWindow
	native := os.Getenv("TV_NATIVE_RELAY") == "1"
	upstream := &url.URL{Scheme: "http", Host: "127.0.0.1:18788"}
	proxy := &httputil.ReverseProxy{
		Transport: &movieCache{backend: transport, clock: time.Now},
		ErrorLog:  log.New(io.Discard, "", 0),
		Rewrite: func(p *httputil.ProxyRequest) {
			p.SetURL(upstream)
			if dataPath(p.In.URL.Path) {
				p.Out.URL.Host = "127.0.0.1:18793"
			} else if native && relayRoute(p.In.URL.Path) {
				p.Out.URL.Host = "127.0.0.1:18794"
			}
			p.Out.Header = make(http.Header)
			p.Out.Header.Set("Authorization", p.In.Header.Get("Authorization"))
			if p.In.Method == "POST" {
				p.Out.Header.Set("Content-Type", "application/json")
			}
			if p.In.URL.Path == "/tv-api/v1/youtube/channel" && p.In.Header.Get("X-TV-Subscribers") == "1" {
				p.Out.Header.Set("X-TV-Subscribers", "1")
			}
		},
	}
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == endpoint {
			s.ServeHTTP(w, r)
			return
		}
		reject := func(code int, reason string) {
			w.Header().Set("Content-Type", "application/json; charset=utf-8")
			w.Header().Set("Cache-Control", "no-store")
			w.WriteHeader(code)
			_ = json.NewEncoder(w).Encode(object{"error": reason})
		}
		id := s.auth.identify(r.Header.Get("Authorization"))
		// Widget credentials differ from API credentials. Only data validates
		// them. Never pass an unrecognized token to relay or presence.
		widget := dataPath(r.URL.Path)
		if len(r.Header.Values("Authorization")) != 1 || (id == "" && !(widget && strings.HasPrefix(r.Header.Get("Authorization"), "Bearer "))) {
			reject(401, "unauthorized")
			return
		}
		if id == syntheticID {
			if !syntheticRead(r) {
				reject(403, "forbidden")
				return
			}
			if wait := budget.reserve(time.Now()); wait > 0 {
				w.Header().Set("Retry-After", strconv.Itoa(int((wait+time.Second-1)/time.Second)))
				reject(429, "rate_limit")
				return
			}
			if r.URL.Path == gatewayHealth {
				w.Header().Set("Cache-Control", "no-store")
				w.Header().Set("Content-Type", "application/json")
				_ = json.NewEncoder(w).Encode(object{"ok": true, "service": "gateway"})
				return
			}
			if !native && !widget {
				reject(503, "relay_unavailable")
				return
			}
		} else if id == "serverops-monitor" || r.URL.Path == authCheck || r.URL.Path == gatewayHealth {
			reject(403, "forbidden")
			return
		}
		if widget {
			if r.Method != "GET" || r.ContentLength != 0 || r.URL.EscapedPath() != r.URL.Path || len(r.URL.RawQuery) > 4096 {
				reject(400, "invalid_parameters")
				return
			}
		} else if r.URL.Path != authCheck && !gatewayRoute(r) {
			reject(400, "invalid_parameters")
			return
		}
		w.Header().Set("X-TV-Gateway", "go")
		if strings.HasPrefix(r.URL.Path, "/tv-api/v1/dream/") && serveDream(w, r.URL.Path, root) {
			return
		}
		proxy.ServeHTTP(w, r)
	})
}
