package main

import (
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

func TestLocalDream(t *testing.T) {
	d := t.TempDir()
	for name, data := range map[string]string{"catalog.json": `{"clips":[{"id":"sky","source":"secret","name":"sky"},{"id":"link"}]}`, "sky.mp4": "movie", "unlisted.mp4": "private"} {
		if err := os.WriteFile(filepath.Join(d, name), []byte(data), 0600); err != nil {
			t.Fatal(err)
		}
	}
	if err := os.Symlink("sky.mp4", filepath.Join(d, "link.mp4")); err != nil {
		t.Fatal(err)
	}
	h := gatewayMedia(&service{auth: testCreds()}, nil, d)
	get := func(path, key string, status int) string {
		r := invoke(h, "GET", "/tv-api/v1/dream/"+path, key, "")
		if r.Code != status {
			t.Fatalf("%s got %d", path, r.Code)
		}
		return r.Body.String()
	}
	get("catalog", "", 401)
	get("catalog", "serverops-monitor", 403)
	if strings.Contains(get("catalog", "tv-a", 200), "secret") || get("clip/sky.mp4", "tv-a", 200) != "movie" {
		t.Fatal("catalog or stream")
	}
	get("clip/link.mp4", "tv-a", 404)
	get("clip/unlisted.mp4", "tv-a", 404)
	get("clip/../sky.mp4", "tv-a", 400)
}
func TestMovieIsolation(t *testing.T) {
	now := time.Now()
	calls := 0
	cache := movieCache{clock: func() time.Time { return now }, backend: transportFunc(func(r *http.Request) (*http.Response, error) {
		calls++
		h := http.Header{}
		h.Set("Cache-Control", "private, max-age=3600")
		h.Set("Content-Length", "2")
		return &http.Response{Header: h, ContentLength: 2, StatusCode: 200, Body: io.NopCloser(strings.NewReader("{}"))}, nil
	})}
	check := func(path, key string, want int) {
		r, _ := http.NewRequest("GET", "http://localhost/tv-api/v1/"+path, nil)
		r.Header.Set("Authorization", key)
		resp, err := cache.RoundTrip(r)
		if err != nil {
			t.Fatal(err)
		}
		b, e := io.ReadAll(resp.Body)
		resp.Body.Close()
		if e != nil || string(b) != "{}" || calls != want {
			t.Fatal(path, calls)
		}
	}
	check("tmdb/movie/1", "a", 1)
	check("tmdb/movie/1", "a", 1)
	check("tmdb/movie/1", "b", 2)
	check("tmdb/movie/1?language=ru-RU", "b", 3)
	now = now.Add(time.Minute)
	check("tmdb/movie/1", "a", 4)
	check("youtube/channel", "a", 5)
	check("youtube/channel", "a", 6)
}
