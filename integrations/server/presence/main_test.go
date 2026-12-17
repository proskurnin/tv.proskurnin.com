package main

import (
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"net/http/httptest"
	"os"
	"strings"
	"sync"
	"testing"
)

func TestPresence(t *testing.T) {
	path := t.TempDir() + "/presence.json"
	hash := func(s string) string { return fmt.Sprintf("%x", sha256.Sum256([]byte(s))) }
	cfg := fmt.Sprintf(`{"device_auth_sha256":"%s","device_auth_hashes":{"serverops-monitor":"%s","tv2":"%s"}}`, hash("tv"), hash("monitor"), hash("second"))
	if err := os.WriteFile(path, []byte(cfg), 0600); err != nil {
		t.Fatal(err)
	}
	auth, err := load(path)
	if err != nil {
		t.Fatal(err)
	}
	if err = os.Chmod(path, 0644); err != nil {
		t.Fatal(err)
	}
	if _, err = load(path); err == nil {
		t.Fatal("public config accepted")
	}
	s := service{auth: auth, devices: map[string]object{}}
	call := func(method, key, path, body string, status int) object {
		req := httptest.NewRequest(method, path, strings.NewReader(body))
		req.Header.Set("Authorization", key)
		w := httptest.NewRecorder()
		s.ServeHTTP(w, req)
		var data object
		if w.Code != status || w.Header().Get("Cache-Control") != "no-store" || json.Unmarshal(w.Body.Bytes(), &data) != nil {
			t.Errorf("%s expected %d, got %d", method, status, w.Code)
		}
		return data
	}
	call("POST", "bad", endpoint, "", 401)
	call("GET", "tv", endpoint, "", 403)
	call("GET", "monitor", endpoint+"?query=x", "", 403)
	call("GET", "monitor", "/elsewhere", "", 404)
	call("DELETE", "monitor", endpoint, "", 405)
	beat := `{"event":"beat","seq":7,"health":{"wifi_rssi":null,"api":{"ai":{"ok":true}}}}`
	call("POST", "tv", endpoint+"?x", beat, 400)
	for _, body := range []string{beat + "{}", beat + strings.Repeat(" ", 4096), `{"event":"on","seq":true}`, `{"event":"on","seq":0,"extra":1}`, `{"event":"on","seq":1,"health":{"ssid":"x"}}`, `{"event":"on","seq":1,"health":{"api":{"ai":{"ok":1}}}}`} {
		call("POST", "tv", endpoint, body, 400)
	}
	var wg sync.WaitGroup
	for i := 0; i < 20; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			call("POST", "tv", endpoint, beat, 200)
			call("POST", "second", endpoint, `{"event":"off","seq":0}`, 200)
			call("GET", "monitor", endpoint, "", 200)
		}()
	}
	wg.Wait()
	snapshot := call("GET", "monitor", endpoint, "", 200)
	devices := snapshot["devices"].(object)
	tv := devices["tv-sdx43"].(object)
	if tv["received"] == nil || snapshot["now"] == nil || devices["tv2"].(object)["event"] != "off" {
		t.Fatal("bad snapshot")
	}
	b, _ := json.Marshal(tv["health"])
	if string(b) != `{"api":{"ai":{"age_s":0,"code":"","ms":0,"ok":true}}}` {
		t.Fatal("health normalization")
	}
}
