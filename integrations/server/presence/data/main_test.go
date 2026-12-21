package main

import (
	"crypto/sha256"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

type transport func(*http.Request) (*http.Response, error)

func (f transport) RoundTrip(r *http.Request) (*http.Response, error) { return f(r) }
func digest(v string) string                                          { return fmt.Sprintf("%x", sha256.Sum256([]byte(v))) }
func TestCacheAndAuth(t *testing.T) {
	now := time.Unix(1800000000, 0)
	var calls atomic.Int32
	s := server{dir: t.TempDir(), cfg: config{TTL: 60, Synthetic: digest("Bearer synthetic"), Legacy: digest("wx"), API: digest("Bearer tv"), Devices: map[string]string{"serverops-monitor": digest("Bearer ops")}}, clock: func() time.Time { return now }}
	s.client = &http.Client{Transport: transport(func(r *http.Request) (*http.Response, error) {
		if r.URL.String() != meteo || r.Header.Get("Authorization") != "" {
			t.Error("invalid upstream")
		}
		if calls.Add(1) > 1 {
			return nil, unavailable
		}
		return &http.Response{StatusCode: 200, Body: io.NopCloser(strings.NewReader(`{"current":{"temperature_2m":0,"weather_code":0,"time":1800000000}}`))}, nil
	})}
	const wx = "/tv-api/v1/weather/open_meteo"
	const rates = "/tv-api/v1/rates"
	get := func(path, key string, want int) string {
		r := httptest.NewRequest("GET", path, nil)
		r.Header.Set("Authorization", "Bearer "+key)
		w := httptest.NewRecorder()
		s.ServeHTTP(w, r)
		if w.Code != want {
			t.Errorf("%s got %d expected %d", path, w.Code, want)
		}
		return w.Body.String()
	}
	get(wx, "tv", 401)
	get(rates, "wx", 401)
	get(rates, "ops", 401)
	get(rates+"?base=BTC&quote=USD", "synthetic", 403)
	get(wx+"?query=bad", "synthetic", 403)
	get("/tv-api/v1/weather/other", "synthetic", 403)
	get(wx, "ops", 401)
	get(wx+"?a=1", "wx", 404)
	get(rates+"?url=x", "tv", 400)
	var wg sync.WaitGroup
	for i := 0; i < 15; i++ {
		wg.Add(1)
		go func() { defer wg.Done(); get(wx, "wx", 200) }()
	}
	wg.Wait()
	get(wx, "synthetic", 200)
	if calls.Load() != 1 {
		t.Fatal(calls.Load())
	}
	now = now.Add(time.Minute)
	for i := 0; i < 2; i++ {
		if !strings.Contains(get(wx, "wx", 200), `"stale":true`) {
			t.Fatal("missing stale")
		}
	}
	if calls.Load() != 2 {
		t.Fatal(calls.Load())
	}
	now = now.Add(6 * time.Hour)
	get(wx, "wx", 503)
}
func TestRates(t *testing.T) {
	now := time.Date(2026, 12, 18, 1, 0, 0, 0, time.UTC)
	for _, q := range []string{"date=2025-01-01", "base=BTC", "base=USD&quote=USD", "base=../../x&quote=USD", "date=x&date=y", "base=USD&quote=ZAR"} {
		if _, err := rate(q, now); err == nil {
			t.Fatal(q)
		}
	}
	src, err := rate("base=BTC&quote=USD", now)
	if err != nil {
		t.Fatal(err)
	}
	if _, e := src.check([]byte(`{"data":{"currency":"ETH","rates":{"USD":"5"}}}`), 0); e == nil {
		t.Fatal("wrong currency")
	}
	if _, e := src.check([]byte(`{"data":{"currency":"BTC","rates":{"USD":"5"}}}`), 0); e != nil {
		t.Fatal(e)
	}
	x := `<?xml version="1.0" encoding="windows-1251"?><ValCurs Date="18.12.2026">`
	for _, k := range []string{"USD", "EUR", "CNY"} {
		x += "<Valute><CharCode>" + k + "</CharCode><Nominal>10</Nominal><Value>25,00</Value></Valute>"
	}
	b, e := cbr([]byte(x+"</ValCurs>"), 0)
	if e != nil || !strings.Contains(string(b), `"USD":2.5`) {
		t.Fatal(e, string(b))
	}
	s := server{dir: t.TempDir(), clock: func() time.Time { return now }}
	for _, name := range []string{"CBR-2026-11-11.json", "CBR-.json", "Coinbase-BTC-USD-2026-12-17.json", "other.json"} {
		if err := os.WriteFile(filepath.Join(s.dir, name), nil, 0600); err != nil {
			t.Fatal(err)
		}
	}
	s.prune()
	files, _ := os.ReadDir(s.dir)
	if len(files) != 3 {
		t.Fatal(files)
	}
}
func TestChannel(t *testing.T) {
	sample := `{"items":[{"id":"` + channelID + `","snippet":{"title":"Test"},"statistics":{"hiddenSubscriberCount":true}}]}`
	data, e := channelData([]byte(sample), 100)
	if e != nil || data["subscriber_count"] != nil {
		t.Fatal(data, e)
	}
	if _, e := channelData([]byte(strings.Replace(sample, channelID, "wrong", 1)), 100); e == nil {
		t.Fatal("wrong channel")
	}
}

func TestProbeRates(t *testing.T) {
	s := server{dir: t.TempDir(), clock: time.Now, cfg: config{Synthetic: digest("Bearer monitor")}}
	s.client = &http.Client{Transport: transport(func(r *http.Request) (*http.Response, error) {
		if r.Header.Get("Authorization") != "" || r.URL.Host != "www.cbr.ru" {
			t.Fatal("unexpected request")
		}
		rows := "<ValCurs Date=\"18.12.2026\">"
		for _, code := range []string{"USD", "EUR", "CNY"} {
			rows += "<Valute><CharCode>" + code + "</CharCode><Nominal>1</Nominal><Value>25,00</Value></Valute>"
		}
		return &http.Response{StatusCode: 200, Body: io.NopCloser(strings.NewReader(rows + "</ValCurs>"))}, nil
	})}
	r := httptest.NewRequest("GET", "/tv-api/v1/rates", nil)
	r.Header.Set("Authorization", "Bearer monitor")
	w := httptest.NewRecorder()
	s.ServeHTTP(w, r)
	if w.Code != 200 || !strings.Contains(w.Body.String(), `"USD":25`) {
		t.Fatal(w.Code)
	}
}
