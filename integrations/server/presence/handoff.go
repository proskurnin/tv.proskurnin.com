package main

import (
	"bytes"
	"encoding/json"
	"io"
	"net/http"
	"regexp"
	"sync"
	"time"
)

// During handoff the existing relay remains the only authority for credentials,
// timestamps and state. Requests in flight on either Nginx generation reach it.
type handoff struct {
	client *http.Client
	mu     sync.Mutex
	seen   map[string]int64
}

func newHandoff() *handoff {
	return &handoff{
		client: &http.Client{
			Transport:     &http.Transport{DisableKeepAlives: true, MaxResponseHeaderBytes: 8192},
			Timeout:       3 * time.Second,
			CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse },
		},
		seen: map[string]int64{},
	}
}

var deviceName = regexp.MustCompile("^[a-z0-9-]{1,48}$")

// Check snapshot generation time separately from the age of individual beats.
// The latter must remain visible to the monitor's real 12-minute timeout.
func (h *handoff) snapshot(raw []byte, now int64) object {
	var data struct {
		Now     int64                                 `json:"now"`
		Devices map[string]map[string]json.RawMessage `json:"devices"`
	}
	if json.Unmarshal(raw, &data) != nil || data.Now < now-5 || data.Now > now+1 || len(data.Devices) == 0 || len(data.Devices) > 33 {
		return nil
	}
	next := map[string]int64{}
	devices := object{}
	for id, fields := range data.Devices {
		var received int64
		if !deviceName.MatchString(id) || json.Unmarshal(fields["received"], &received) != nil || received <= 0 || received > data.Now {
			return nil
		}
		delete(fields, "received")
		body, err := json.Marshal(fields)
		if err != nil {
			return nil
		}
		report := parseReport(body)
		if report == nil {
			return nil
		}
		report["received"] = received
		next[id] = received
		devices[id] = report
	}
	h.mu.Lock()
	defer h.mu.Unlock()
	for id, last := range h.seen {
		if next[id] < last {
			return nil
		}
	}
	h.seen = next
	return object{"now": data.Now, "devices": devices}
}

func (h *handoff) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-Presence-Mode", "handoff")
	reply := func(code int, data object) { w.WriteHeader(code); _ = json.NewEncoder(w).Encode(data) }
	unavailable := func() { reply(503, object{"error": "status_unavailable"}) }
	token := r.Header.Get("Authorization")
	if len(r.Header.Values("Authorization")) != 1 || token == "" || len(token) > 256 {
		reply(401, object{"error": "unauthorized"})
		return
	}
	if r.URL.EscapedPath() != endpoint {
		reply(404, object{"error": "unknown_api"})
		return
	}
	var body []byte
	switch r.Method {
	case http.MethodGet:
		if r.URL.RawQuery != "" {
			reply(403, object{"error": "forbidden"})
			return
		}
	case http.MethodPost:
		if r.URL.RawQuery == "" && r.ContentLength > 0 && r.ContentLength <= 4096 {
			b, err := io.ReadAll(http.MaxBytesReader(w, r.Body, 4096))
			if err == nil && int64(len(b)) == r.ContentLength && parseReport(b) != nil {
				body = b
			}
		}
		if body == nil {
			reply(400, object{"error": "invalid_parameters"})
			return
		}
	default:
		w.Header().Set("Allow", "GET, POST")
		reply(405, object{"error": "method_not_allowed"})
		return
	}
	// No caller-controlled destination, redirects, environment proxies or extra headers.
	req, err := http.NewRequestWithContext(r.Context(), r.Method, "http://127.0.0.1:18788"+endpoint, bytes.NewReader(body))
	if err != nil {
		unavailable()
		return
	}
	req.Header.Set("Authorization", token)
	req.Header.Set("Content-Type", "application/json")
	resp, err := h.client.Do(req)
	if err != nil {
		unavailable()
		return
	}
	defer resp.Body.Close()
	switch resp.StatusCode {
	case 401:
		reply(401, object{"error": "unauthorized"})
		return
	case 403:
		reply(403, object{"error": "forbidden"})
		return
	case 400:
		reply(400, object{"error": "invalid_parameters"})
		return
	case 200:
	default:
		unavailable()
		return
	}
	const limit = 1 << 20
	raw, err := io.ReadAll(io.LimitReader(resp.Body, limit+1))
	if err != nil || len(raw) > limit {
		unavailable()
		return
	}
	if r.Method == http.MethodPost {
		var ack struct {
			OK bool `json:"ok"`
		}
		if json.Unmarshal(raw, &ack) != nil || !ack.OK {
			unavailable()
			return
		}
		reply(200, object{"ok": true})
		return
	}
	data := h.snapshot(raw, time.Now().Unix())
	if data == nil {
		unavailable()
		return
	}
	reply(200, data)
}
