// Fixed upstreams for launcher widgets. Device keys never go to a provider.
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
	"path/filepath"
	"regexp"
	"strings"
	"sync"
	"time"
)

type config struct {
	Synthetic string            `json:"synthetic_auth_sha256"`
	Legacy    string            `json:"device_token_sha256"`
	Weather   map[string]string `json:"device_token_hashes"`
	API       string            `json:"device_auth_sha256"`
	Devices   map[string]string `json:"device_auth_hashes"`
	TTL       int64             `json:"cache_seconds"`
}

func allowed(token string, legacy string, others map[string]string) bool {
	if !strings.HasPrefix(token, "Bearer ") || len(token) <= 7 || len(token) > 256 {
		return false
	}
	return allowedDigest(token, legacy, others)
}
func allowedDigest(token string, legacy string, others map[string]string) bool {
	hash := sha256.Sum256([]byte(token))
	matches := func(expected string) bool {
		v, err := hex.DecodeString(expected)
		return err == nil && subtle.ConstantTimeCompare(v, hash[:]) == 1
	}
	if matches(legacy) {
		return true
	}
	for id, expected := range others {
		if id != "serverops-monitor" && matches(expected) {
			return true
		}
	}
	return false
}

type record struct {
	At   float64         `json:"fetched_at"`
	Data json.RawMessage `json:"payload"`
}
type entry struct {
	sync.Mutex
	retry map[string]int64
}
type server struct {
	cfg    config
	dir    string
	locks  [32]entry
	client *http.Client
	clock  func() time.Time
}

var unavailable = errors.New("provider unavailable")

func fixedClient(timeout time.Duration) *http.Client {
	return &http.Client{Timeout: timeout, Transport: &http.Transport{MaxIdleConns: 6, IdleConnTimeout: 30 * time.Second},
		CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
}
func fetch(client *http.Client, url, key string) ([]byte, error) {
	req, err := http.NewRequest("GET", url, nil)
	if err != nil {
		return nil, unavailable
	}
	req.Header.Set("User-Agent", "ProskurninTVWeather/1.0")
	if key != "" {
		req.Header.Set("X-Goog-Api-Key", key)
	}
	r, err := client.Do(req)
	if err != nil {
		return nil, unavailable
	}
	defer r.Body.Close()
	if r.StatusCode == 401 || r.StatusCode == 403 || r.StatusCode == 429 {
		return nil, quota
	}
	if r.StatusCode != 200 {
		return nil, unavailable
	}
	b, err := io.ReadAll(io.LimitReader(r.Body, 262145))
	if err != nil || len(b) > 262144 {
		return nil, unavailable
	}
	return b, nil
}
func save(path string, value any) error {
	f, err := os.CreateTemp(filepath.Dir(path), ".data-")
	if err != nil {
		return err
	}
	defer os.Remove(f.Name())
	err = json.NewEncoder(f).Encode(value)
	e := f.Close()
	if err != nil {
		return err
	}
	if e != nil {
		return e
	}
	return os.Rename(f.Name(), path)
}

type source struct {
	name, url   string
	ttl, maxAge int64
	check       func([]byte, int64) (json.RawMessage, error)
}

func (s *server) get(src source) (map[string]any, error) {
	hash := sha256.Sum256([]byte(src.name))
	lock := &s.locks[int(hash[0])%len(s.locks)]
	lock.Lock()
	defer lock.Unlock()
	now := s.clock().Unix()
	path := filepath.Join(s.dir, src.name+".json")
	var cached record
	raw, err := os.ReadFile(path)
	valid := err == nil && json.Unmarshal(raw, &cached) == nil && cached.At > 0 && len(cached.Data) > 0 && cached.Data[0] == '{'
	age := now - int64(cached.At)
	valid = valid && age >= 0 && age <= src.maxAge
	stale := false
	if !valid || age >= src.ttl {
		payload, err := s.refresh(src, now, lock)
		if err == nil {
			cached = record{float64(now), payload}
			age = 0
			if save(path, cached) != nil {
				log.Print("cache write failed")
			}
		} else if valid {
			stale = true
		} else {
			return nil, unavailable
		}
	}
	var data map[string]any
	if json.Unmarshal(cached.Data, &data) != nil || data == nil {
		return nil, unavailable
	}
	data["_proskurnin"] = map[string]any{"provider": strings.Split(src.name, "-")[0], "stale": stale, "age_seconds": age}
	return data, nil
}
func (s *server) refresh(src source, now int64, lock *entry) (json.RawMessage, error) {
	if now < lock.retry[src.name] {
		return nil, unavailable
	}
	b, err := fetch(s.client, src.url, "")
	if err == nil {
		payload, e := src.check(b, now)
		if e == nil {
			delete(lock.retry, src.name)
			return payload, nil
		}
	}
	if lock.retry == nil {
		lock.retry = make(map[string]int64)
	}
	for name, until := range lock.retry {
		if until <= now {
			delete(lock.retry, name)
		}
	}
	lock.retry[src.name] = now + 60
	return nil, unavailable
}
func (s *server) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-TV-Data", "go")
	fail := func(status int, code string) {
		w.WriteHeader(status)
		_ = json.NewEncoder(w).Encode(map[string]string{"error": code})
	}
	if r.Method != "GET" || r.ContentLength != 0 || r.URL.EscapedPath() != r.URL.Path {
		fail(400, "invalid_parameters")
		return
	}
	auth := r.Header.Get("Authorization")
	weather := strings.HasPrefix(r.URL.Path, "/tv-api/v1/weather/")
	ok := false
	if s.cfg.Synthetic != "" && allowed(auth, s.cfg.Synthetic, nil) {
		if (r.URL.Path != "/tv-api/v1/weather/open_meteo" && r.URL.Path != "/tv-api/v1/weather/wttr" && r.URL.Path != "/tv-api/v1/rates") ||
			r.URL.RawQuery != "" || r.URL.ForceQuery || len(r.Header.Values("X-TV-Subscribers")) != 0 {
			fail(403, "forbidden")
			return
		}
		ok = true
	} else if weather && strings.HasPrefix(auth, "Bearer ") {
		ok = matchesWeather(auth[7:], s.cfg)
	} else if !weather {
		ok = allowed(auth, s.cfg.API, s.cfg.Devices)
	}
	if !ok || len(r.Header.Values("Authorization")) != 1 {
		fail(401, "unauthorized")
		return
	}
	var src source
	var err error
	if weather {
		src, err = forecast(strings.TrimPrefix(r.URL.Path, "/tv-api/v1/weather/"), s.cfg.TTL)
		if r.URL.RawQuery != "" || err != nil {
			fail(404, "unknown_api")
			return
		}
	} else if r.URL.Path == "/tv-api/v1/rates" {
		src, err = rate(r.URL.RawQuery, s.clock())
		if err != nil {
			fail(400, "invalid_parameters")
			return
		}
	} else {
		fail(404, "unknown_api")
		return
	}
	data, err := s.get(src)
	if err != nil {
		if weather {
			fail(503, "weather_unavailable")
		} else {
			fail(503, "rates_unavailable")
		}
		return
	}
	_ = json.NewEncoder(w).Encode(data)
}
func matchesWeather(token string, c config) bool {
	if len(token) == 0 || len(token) > 256 {
		return false
	}
	return allowedDigest(token, c.Legacy, c.Weather)
}

var datedFile = regexp.MustCompile(`^(CBR|Coinbase-[A-Z]{3}-[A-Z]{3})-([0-9]{4}-[0-9]{2}-[0-9]{2})[.]json$`)

func (s *server) prune() {
	files, err := os.ReadDir(s.dir)
	if err != nil {
		return
	}
	cutoff := s.clock().UTC().AddDate(0, 0, -8).Format("2006-01-02")
	for _, f := range files {
		match := datedFile.FindStringSubmatch(f.Name())
		if f.Type().IsRegular() && match != nil && match[2] < cutoff {
			if os.Remove(filepath.Join(s.dir, f.Name())) != nil {
				log.Print("cache expiration failed")
			}
		}
	}
}
func main() {
	path := flag.String("config", "/etc/proskurnin-data/auth.json", "device hashes")
	dir := flag.String("dir", "/var/lib/proskurnin-data", "cache")
	channel := flag.Bool("youtube", false, "US channel lookup with key supplied over stdin")
	flag.Parse()
	if *channel {
		youtubeCLI()
		return
	}
	st, err := os.Lstat(*path)
	if err != nil || !st.Mode().IsRegular() || st.Mode().Perm()&0077 != 0 {
		log.Fatal("private config required")
	}
	raw, err := os.ReadFile(*path)
	s := &server{clock: time.Now, dir: *dir, client: fixedClient(4 * time.Second)}
	if err != nil || json.Unmarshal(raw, &s.cfg) != nil || s.cfg.TTL < 60 || s.cfg.TTL > 21600 {
		log.Fatal("invalid config")
	}
	go func() {
		for {
			s.prune()
			time.Sleep(24 * time.Hour)
		}
	}()
	httpd := http.Server{Addr: "127.0.0.1:18793", Handler: s, ReadTimeout: 5 * time.Second, WriteTimeout: 9 * time.Second, IdleTimeout: 15 * time.Second, MaxHeaderBytes: 8192}
	log.Fatal(httpd.ListenAndServe())
}
