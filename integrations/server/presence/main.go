package main

import (
	"crypto/sha256"
	"crypto/subtle"
	"encoding/hex"
	"encoding/json"
	"errors"
	"flag"
	"io"
	"log"
	"net/http"
	"os"
	"regexp"
	"sync"
	"time"
)

const endpoint = "/tv-api/v1/device/status"

type credentials map[string][]byte

func load(path string) (credentials, error) {
	var cfg struct {
		Legacy  string            `json:"device_auth_sha256"`
		Devices map[string]string `json:"device_auth_hashes"`
	}
	invalid := errors.New("invalid presence configuration or permissions")
	info, err := os.Lstat(path)
	if err != nil || !info.Mode().IsRegular() || info.Mode().Perm()&0077 != 0 {
		return nil, invalid
	}
	data, err := os.ReadFile(path)
	if err != nil || json.Unmarshal(data, &cfg) != nil || len(cfg.Devices) > 32 {
		return nil, invalid
	}
	ids := regexp.MustCompile("^[a-z0-9-]{1,48}$")
	out := credentials{}
	seen := map[string]bool{}
	add := func(id, hash string) bool {
		digest, err := hex.DecodeString(hash)
		if err != nil || len(digest) != sha256.Size || !ids.MatchString(id) || seen[string(digest)] || out[id] != nil {
			return false
		}
		seen[string(digest)] = true
		out[id] = digest
		return true
	}
	if cfg.Legacy != "" && !add("tv-sdx43", cfg.Legacy) {
		return nil, invalid
	}
	for id, h := range cfg.Devices {
		if !add(id, h) {
			return nil, invalid
		}
	}
	if len(out) == 0 {
		return nil, invalid
	}
	return out, nil
}

func (c credentials) identify(value string) string {
	if value == "" || len(value) > 256 {
		return ""
	}
	hash := sha256.Sum256([]byte(value))
	for id, want := range c {
		if subtle.ConstantTimeCompare(hash[:], want) == 1 {
			return id
		}
	}
	return ""
}

type service struct {
	auth    credentials
	mu      sync.Mutex
	devices map[string]object
}

func (s *service) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	reply := func(code int, data object) { w.WriteHeader(code); _ = json.NewEncoder(w).Encode(data) }
	id := s.auth.identify(r.Header.Get("Authorization"))
	if id == "" || len(r.Header.Values("Authorization")) != 1 {
		reply(401, object{"error": "unauthorized"})
		return
	}
	if r.URL.EscapedPath() != endpoint {
		reply(404, object{"error": "unknown_api"})
		return
	}
	switch r.Method {
	case "GET":
		if id != "serverops-monitor" || r.URL.RawQuery != "" {
			reply(403, object{"error": "forbidden"})
			return
		}
		// Reports are immutable after insertion. Release the lock before writing to a slow client.
		s.mu.Lock()
		devices := make(map[string]object, len(s.devices))
		for k, v := range s.devices {
			devices[k] = v
		}
		now := time.Now().Unix()
		s.mu.Unlock()
		reply(200, object{"now": now, "devices": devices})
	case "POST":
		var report object
		if r.URL.RawQuery == "" && r.ContentLength > 0 && r.ContentLength <= 4096 {
			body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, 4096))
			if err == nil && int64(len(body)) == r.ContentLength {
				report = parseReport(body)
			}
		}
		if report == nil {
			reply(400, object{"error": "invalid_parameters"})
			return
		}
		s.mu.Lock()
		report["received"] = time.Now().Unix()
		s.devices[id] = report
		s.mu.Unlock()
		reply(200, object{"ok": true})
	default:
		w.Header().Set("Allow", "GET, POST")
		reply(405, object{"error": "method_not_allowed"})
	}
}

func main() {
	path := flag.String("config", "/etc/proskurnin-api/presence.json", "private JSON with device hashes")
	transition := flag.Bool("handoff", false, "use the existing local Python relay for authentication and state")
	flag.Parse()
	var handler http.Handler
	if *transition {
		handler = newHandoff()
	} else {
		auth, err := load(*path)
		if err != nil {
			log.Fatal(err)
		}
		handler = &service{auth: auth, devices: make(map[string]object)}
	}
	server := http.Server{Addr: "127.0.0.1:18791", Handler: handler,
		ReadTimeout: 5 * time.Second, WriteTimeout: 10 * time.Second, IdleTimeout: 30 * time.Second, MaxHeaderBytes: 8192}
	log.Fatal(server.ListenAndServe())
}
