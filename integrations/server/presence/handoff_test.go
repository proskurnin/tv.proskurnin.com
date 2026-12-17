package main

import (
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

type transportFunc func(*http.Request) (*http.Response, error)

func (f transportFunc) RoundTrip(r *http.Request) (*http.Response, error) { return f(r) }

func TestHandoff(t *testing.T) {
	h := newHandoff()
	now := time.Now().Unix()
	item := func(id string, at int64) string {
		return fmt.Sprintf(`"%s":{"received":%d,"seq":1,"event":"beat","health":{}}`, id, at)
	}
	snapshot := func(at int64, entries ...string) string {
		return fmt.Sprintf(`{"now":%d,"devices":{%s}}`, at, strings.Join(entries, ","))
	}
	code, raw := 200, ""
	calls := 0
	h.client.Transport = transportFunc(func(r *http.Request) (*http.Response, error) {
		calls++
		if r.URL.String() != "http://127.0.0.1:18788"+endpoint || r.Header.Get("Authorization") != "synthetic" || r.Header.Get("Cookie") != "" {
			t.Fatal("wrong forwarding")
		}
		return &http.Response{StatusCode: code, Header: http.Header{"Location": []string{"https://example.invalid/"}}, Body: io.NopCloser(strings.NewReader(raw))}, nil
	})
	call := func(method, body string, want int) {
		req := httptest.NewRequest(method, endpoint, strings.NewReader(body))
		req.Header.Set("Authorization", "synthetic")
		req.Header.Set("Cookie", "ignored")
		w := httptest.NewRecorder()
		h.ServeHTTP(w, req)
		if w.Code != want || w.Header().Get("Cache-Control") != "no-store" {
			t.Fatalf("got %d, want %d", w.Code, want)
		}
	}
	call("POST", "{}", 400)
	if calls != 0 {
		t.Fatal("invalid POST forwarded")
	}
	post := `{"event":"on","seq":9}`
	raw = `{"ok":false}`
	call("POST", post, 503)
	raw = `{"ok":true}`
	call("POST", post, 200)
	for _, status := range []int{401, 403, 400} {
		code = status
		call("GET", "", status)
	}
	code = 302
	before := calls
	call("GET", "", 503)
	if calls != before+1 {
		t.Fatal("redirect followed")
	}
	code = 200
	a, b := item("tv-a", now-800), item("tv-b", now-20)
	raw = snapshot(now, a, b)
	call("GET", "", 200)
	for _, bad := range []string{snapshot(now), snapshot(now, a), snapshot(now-10, a, b), snapshot(now+10, a, b), snapshot(now, a, item("tv-b", now-21)), snapshot(now, a, item("tv-b", now+1)), strings.Replace(snapshot(now, a, b), "beat", "other", 1), "{}"} {
		raw = bad
		call("GET", "", 503)
	}
	raw = snapshot(now, a, item("tv-b", now))
	call("GET", "", 200)
}
