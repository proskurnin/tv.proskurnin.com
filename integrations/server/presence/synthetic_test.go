package main

import (
	"crypto/sha256"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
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
		if r.URL.Host != "127.0.0.1:18794" || r.Header.Get("Authorization") != key {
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
	for _, path := range []string{"health", "ai/auth-check", "youtube/channel?interval=300", "tmdb/movie/550?language=ru-RU"} {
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
		for path := range postLimits {
			check(handler, "POST", path, key, 403)
		}
		check(handler, "POST", "device/status", key, 403)
		check(handler, "POST", "ai/auth-check", key, 403)
		if invoke(handler, "GET", apiPrefix+"youtube/channel", key, "").Code != 403 {
			t.Fatal("subscriber access")
		}
	}
	if calls != 3 {
		t.Fatalf("unexpected calls %d", calls)
	}
}
