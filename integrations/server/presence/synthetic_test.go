package main

import (
	"crypto/sha256"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

func TestSyntheticProfile(t *testing.T) {
	t.Setenv("TV_NATIVE_RELAY", "1")
	key := "Bearer synthetic-fixture"
	hash := sha256.Sum256([]byte(key))
	a, e := parseCredentials([]byte(fmt.Sprintf(`{"synthetic_auth_sha256":"%x"}`, hash)))
	if e != nil || a.identify(key) != syntheticID {
		t.Fatal("identity")
	}
	for id, d := range testCreds() {
		a[id] = d
	}
	relay := &providerRelay{auth: a}
	calls := 0
	h := gatewayWithTransport(&service{auth: a}, transportFunc(func(r *http.Request) (*http.Response, error) {
		host := "127.0.0.1:18794"
		if dataPath(r.URL.Path) {
			host = "127.0.0.1:18793"
		}
		if r.URL.Host != host || r.Header.Get("Authorization") != key {
			t.Fatal("wrong relay")
		}
		calls++
		if r.URL.Path == authCheck {
			w := httptest.NewRecorder()
			relay.ServeHTTP(w, r)
			return w.Result(), nil
		}
		return fakeReply(200, "{}"), nil
	}))
	check := func(handler http.Handler, method, path, token string, want int) {
		r := httptest.NewRequest(method, apiPrefix+path, nil)
		r.Header.Set("Authorization", token)
		w := httptest.NewRecorder()
		handler.ServeHTTP(w, r)
		if w.Code != want {
			t.Fatalf("%s %s got %d want %d", method, path, w.Code, want)
		}
		if path == "ai/auth-check" && want == 200 && !strings.Contains(w.Body.String(), `"generation":false`) {
			t.Fatal("unsafe probe")
		}
	}
	for _, path := range []string{"health", "ai/auth-check", "youtube/channel?interval=300", "tmdb/search/movie?query=Matrix&language=ru-RU", "rates", "weather/open_meteo", "weather/wttr"} {
		check(h, "GET", path, key, 200)
		check(h, "GET", path, "serverops-monitor", 403)
		check(h, "GET", path, "", 401)
	}
	for _, path := range []string{"device/status", "dream/catalog", "network/speed", "ai/auth-check?x=1", "health?q=1", "youtube/channel?interval=1", "tmdb/%2e%2e/ai/chat"} {
		check(h, "GET", path, key, 403)
	}
	for _, path := range []string{"health", "ai/auth-check"} {
		check(h, "GET", path, "tv-a", 403)
	}
	for _, handler := range []http.Handler{h, relay} {
		for _, path := range []string{"tmdb/movie/550", "tmdb/discover/movie", "tmdb/poster/test.jpg", "tmdb/search/movie", "tmdb/search/movie?query=X&query=Y", "rates?date=2026-12-21", "weather/other", "tmdb/search/movie?query=X&url=abc"} {
			check(handler, "GET", path, key, 403)
		}
		for path := range postLimits {
			check(handler, "POST", path, key, 403)
		}
		check(handler, "POST", "device/status", key, 403)
		check(handler, "POST", "ai/auth-check", key, 403)
		if invoke(handler, "GET", apiPrefix+"youtube/channel", key, "").Code != 403 {
			t.Fatal("subscriber access")
		}
	}
	if calls != 6 {
		t.Fatalf("unexpected calls %d", calls)
	}
}

func TestProbeWindow(t *testing.T) {
	var p probeWindow
	var ok atomic.Int32
	var wg sync.WaitGroup
	now := time.Unix(10000, 0)
	for i := 0; i < 40; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			if p.reserve(now) == 0 {
				ok.Add(1)
			}
		}()
	}
	wg.Wait()
	if ok.Load() != 11 || p.reserve(now.Add(29*time.Minute)) != time.Minute || p.reserve(now.Add(30*time.Minute)) != 0 {
		t.Fatal("wrong sliding window")
	}
}

func TestSyntheticBudgetIsolation(t *testing.T) {
	t.Setenv("TV_NATIVE_RELAY", "1")
	a := testCreds()
	key := "Bearer probe"
	hash := sha256.Sum256([]byte(key))
	a[syntheticID] = hash[:]
	calls := 0
	h := gatewayWithTransport(&service{auth: a}, transportFunc(func(r *http.Request) (*http.Response, error) {
		calls++
		return fakeReply(200, "{}"), nil
	}))
	get := func(path, auth string, want int) {
		req := httptest.NewRequest("GET", apiPrefix+path, nil)
		req.Header.Set("Authorization", auth)
		w := httptest.NewRecorder()
		h.ServeHTTP(w, req)
		if w.Code != want || want == 429 && w.Header().Get("Retry-After") == "" {
			t.Fatalf("%s got %d", path, w.Code)
		}
	}
	for i := 0; i < 10; i++ {
		get("health", key, 200)
	}
	get("rates", key, 200)
	get("youtube/channel", key, 429)
	get("device/status", key, 403)
	get("ai/chat", key, 403)
	get("weather/wttr", "Bearer weather-fixture", 200)
	get("youtube/channel", "tv-a", 200)
	if calls != 3 {
		t.Fatal(calls)
	}
}
