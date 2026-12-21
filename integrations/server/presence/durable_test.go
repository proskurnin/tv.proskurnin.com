package main

import (
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"
	"time"
)

func testCreds() credentials {
	result := credentials{}
	for _, key := range []string{"tv-a", "tv-b", "serverops-monitor"} {
		hash := sha256.Sum256([]byte(key))
		result[key] = hash[:]
	}
	return result
}
func invoke(h http.Handler, method, path, token, body string) *httptest.ResponseRecorder {
	r := httptest.NewRequest(method, path, strings.NewReader(body))
	r.Header.Set("Authorization", token)
	r.Header.Set("X-TV-Subscribers", "1")
	r.Header.Set("Cookie", "discard")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}
func TestDurable(t *testing.T) {
	path := t.TempDir() + "/state.json"
	now := time.Now().Unix()
	auth := testCreds()
	data := fmt.Sprintf(`{"now":%d,"devices":{"tv-a":{"received":%d,"event":"beat","seq":3},"tv-b":{"received":%d,"event":"off","seq":1}}}`, now, now-300, now-50000)
	if seed(path, auth, strings.NewReader("{}")) == nil {
		t.Fatal("empty accepted")
	}
	if err := seed(path, auth, strings.NewReader(data)); err != nil {
		t.Fatal(err)
	}
	if seed(path, auth, strings.NewReader(data)) == nil {
		t.Fatal("overwrote state")
	}
	probe := sha256.Sum256([]byte("synthetic"))
	auth[syntheticID] = probe[:]
	records, err := restore(path, auth, now)
	if err != nil {
		t.Fatal(err)
	}
	s := &service{path: path, auth: auth, devices: records, mirror: &http.Client{Transport: transportFunc(func(r *http.Request) (*http.Response, error) {
		return nil, fmt.Errorf("standby offline")
	})}}
	post := `{"event":"beat","seq":4}`
	if invoke(s, "POST", endpoint, "serverops-monitor", post).Code != 403 {
		t.Fatal("monitor wrote")
	}
	if invoke(s, "POST", endpoint, "tv-a", post).Code != 200 {
		t.Fatal("write failed")
	}
	records, err = restore(path, auth, now+60000)
	if err != nil || records["tv-a"]["seq"] != json.Number("4") || records["tv-b"]["received"] != now-50000 {
		t.Fatal("restart lost records")
	}
	s.path = path + "/bad"
	if invoke(s, "POST", endpoint, "tv-b", post).Code != 503 || s.devices["tv-b"]["event"] != "off" {
		t.Fatal("failed write acknowledged")
	}
	for _, bad := range []string{strings.Replace(data, "tv-a", "other", 1), strings.Replace(data, "off", "unknown", 1), "{}", "{"} {
		if err := os.WriteFile(path, []byte(bad), 0600); err != nil {
			t.Fatal(err)
		}
		if _, err := restore(path, auth, now); err == nil {
			t.Fatal("bad state accepted")
		}
	}
}

func TestGateway(t *testing.T) {
	h := newGateway(&service{auth: testCreds()})
	for _, path := range []string{"network/speed", "dream/catalog", "tmdb/movie/123?language=ru-RU", "youtube/channel?interval=300"} {
		if !gatewayRoute(httptest.NewRequest("GET", "/tv-api/v1/"+path, nil)) {
			t.Fatal(path)
		}
	}
	for _, path := range []string{"unknown", "dream/../api", "tmdb/%2e%2e", "ai/chat", "network/speed?q=x"} {
		if invoke(h, "GET", "/tv-api/v1/"+path, "tv-a", "").Code != 400 {
			t.Fatal(path)
		}
	}
	if invoke(h, "POST", "/tv-api/v1/ai/chat", "tv-a", strings.Repeat("x", 32769)).Code != 400 {
		t.Fatal("oversize")
	}
	if invoke(h, "GET", "/tv-api/v1/youtube/channel", "wrong", "").Code != 401 {
		t.Fatal("unknown token")
	}
	if invoke(h, "GET", "/tv-api/v1/youtube/channel", "serverops-monitor", "").Code != 403 {
		t.Fatal("monitor allowed")
	}
}
func TestProxy(t *testing.T) {
	h := gatewayWithTransport(&service{auth: testCreds()}, transportFunc(func(r *http.Request) (*http.Response, error) {
		if r.URL.Host != "127.0.0.1:18788" || r.Header.Get("Cookie") != "" || r.Header.Get("Authorization") != "tv-a" {
			t.Fatal("routing")
		}
		if (r.Header.Get("X-TV-Subscribers") == "1") != (r.URL.Path == "/tv-api/v1/youtube/channel") {
			t.Fatal("subscriber header")
		}
		return &http.Response{Header: http.Header{}, StatusCode: 200, Body: io.NopCloser(strings.NewReader("ok"))}, nil
	}))
	for path := range postLimits {
		if invoke(h, "POST", "/tv-api/v1/"+path, "tv-a", "{}").Body.String() != "ok" {
			t.Fatal(path)
		}
	}
	if invoke(h, "GET", "/tv-api/v1/youtube/channel?interval=300", "tv-a", "").Body.String() != "ok" {
		t.Fatal("channel")
	}
}

func TestBringupBackup(t *testing.T) {
	report := parseReport([]byte(`{"event":"on","seq":4,"health":{"code":113,"net_ready_ms":12000,"net_search_ms":4000}}`))
	if report == nil {
		t.Fatal("new launch report rejected")
	}
	s := service{mirror: &http.Client{Transport: transportFunc(func(r *http.Request) (*http.Response, error) {
		raw, err := io.ReadAll(r.Body)
		if err != nil || strings.Contains(string(raw), "net_") || !strings.Contains(string(raw), `"code":113`) {
			t.Fatal("invalid standby copy")
		}
		return &http.Response{StatusCode: 200, Body: http.NoBody}, nil
	})}}
	if !s.backup("test", report) || report["health"].(object)["net_ready_ms"] != json.Number("12000") {
		t.Fatal("primary lost timing fields")
	}
}

func TestBringupMonitor(t *testing.T) {
	path := t.TempDir() + "/state.json"
	auth := testCreds()
	svc := &service{path: path, auth: auth, devices: make(map[string]object)}
	for _, name := range []string{"tv-a", "tv-b"} {
		res := invoke(svc, "POST", endpoint, name, `{"event":"on","seq":1,"health":{"net_ready_ms":12000,"net_wifi_start_ms":5000,"net_search_ms":4000,"net_connect_ms":1000,"net_ip_ms":1000,"net_validate_ms":1000}}`)
		if res.Code != 200 {
			t.Fatal(res.Code)
		}
	}
	records, err := restore(path, auth, time.Now().Unix())
	if err != nil {
		t.Fatal(err)
	}
	monitor := invoke(&service{auth: auth, devices: records}, "GET", endpoint, "serverops-monitor", "")
	if monitor.Code != 200 || strings.Count(monitor.Body.String(), `"net_ready_ms":12000`) != 2 || strings.Count(monitor.Body.String(), `"net_validate_ms":1000`) != 2 {
		t.Fatal("timings missing from monitor")
	}
}

func TestPanelEventsSurviveRestartAndMirror(t *testing.T) {
	for _, event := range []string{"standby", "poweroff", "poweroff_failed"} {
		t.Run(event, func(t *testing.T) {
			path := t.TempDir() + "/state.json"
			auth := testCreds()
			svc := &service{path: path, auth: auth, devices: make(map[string]object)}
			if invoke(svc, "POST", endpoint, "tv-b", `{"event":"beat","seq":1}`).Code != 200 {
				t.Fatal("second TV")
			}
			reason := ""
			if event != "standby" {
				reason = `,"reason":"auto_after_sleep"`
			}
			body := fmt.Sprintf(`{"event":"%s","seq":2,"health":{"code":119,"standby_keep_wifi":true,"standby_poweroff_min":2,"sleep_s":118%s}}`, event, reason)
			if invoke(svc, "POST", endpoint, "tv-a", body).Code != 200 {
				t.Fatal("first TV")
			}
			saved, err := restore(path, auth, time.Now().Unix())
			if err != nil || len(saved) != 2 {
				t.Fatal("restart", err)
			}
			svc.mirror = &http.Client{Transport: transportFunc(func(r *http.Request) (*http.Response, error) {
				raw, err := io.ReadAll(r.Body)
				if err != nil || string(raw) != `{"event":"off","health":{"code":119},"seq":2}` {
					t.Fatal("bad compatibility report")
				}
				return &http.Response{StatusCode: 200, Body: http.NoBody}, nil
			})}
			if !svc.backup("test", saved["tv-a"]) {
				t.Fatal("backup")
			}
			m := invoke(&service{auth: auth, devices: saved}, "GET", endpoint, "serverops-monitor", "")
			if m.Code != 200 || !strings.Contains(m.Body.String(), `"event":"`+event+`"`) || !strings.Contains(m.Body.String(), `"sleep_s":118`) {
				t.Fatal("monitor lost event")
			}
		})
	}
}
