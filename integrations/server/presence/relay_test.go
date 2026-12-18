package main

import (
	"encoding/json"
	"io"
	"net/http"
	"os/exec"
	"strings"
	"testing"
)

func TestRelayContract(t *testing.T) {
	// Reference validators only. No network or provider credentials.
	cmd := exec.Command("python3", "-c", `
import sys,json,base64
sys.path.insert(0,'..')
import tmdb_proxy,cinema_contract,movie_contract,chat_contract,transcription
cases=[]
def check(path,fn,*args):
 try:fn(*args);valid=True
 except (ValueError,TypeError):valid=False
 cases.append(dict(path=path,args=args,valid=valid))
for path in ['/movie/12','/search/movie','/discover/movie','/poster/a-b.jpg','/collection/1','/movie/12/watch/providers','/bad','/movie/1/../']:
 for q in ['','language=ru-RU','include_adult=true','query=abc','query=a&query=b','sort_by=popularity.desc&vote_count.gte=50&with_genres=1,2','append_to_response=keywords','year=33333','api_key=bad','with_original_language=ru','without_genres=','query='+('я'*181)]:
  check('tmdb',tmdb_proxy.validate,path,q)
film=dict(id=1,title='Test',original_title='Test',year='2012')
candidate=dict(film,runtime=50,genres=[],keywords=[],original_language='ru',overview='',rating=7.1)
chat=dict(query='Test',history=[dict(role='user',content='a'),dict(role='assistant',content='b')])
for name,fn,examples in [
 ('chat',chat_contract.validate_chat,[chat,dict(chat,history=[]),dict(chat,history=chat['history'][:1]),dict(chat,web_search=1),dict(chat,query='а'*801)]),
 ('speech',chat_contract.validate_speech,[dict(speech_id='a'*32),dict(speech_id='z'*32)]),
 ('movies',movie_contract.validate,[dict(query='Test',research=True),dict(query='abc',exclude_titles=['Test']),dict(query='abc',candidates=[candidate]),dict(query='abc',candidates=[candidate]*2),dict(query='abc',candidates=[dict(candidate,runtime=2.1)])]),
 ('cinema',cinema_contract.validate,[dict(film,provider=k) for k in [*cinema_contract.PROVIDERS,'other']]),
 ('transcribe',transcription.validate,[dict(mime='audio/mp4',audio=base64.b64encode(b'0000ftyp'+bytes(n)).decode()) for n in [100,256]])]:
 for x in examples+[{},None,dict(examples[0],extra=True)]:check('ai/'+name,fn,x)
print(json.dumps(cases))
`)
	raw, err := cmd.Output()
	if err != nil {
		t.Fatal(err)
	}
	var cases []struct {
		Path  string
		Args  []json.RawMessage
		Valid bool
	}
	if json.Unmarshal(raw, &cases) != nil || len(cases) < 100 {
		t.Fatal("cases")
	}
	for i, c := range cases {
		var got bool
		if c.Path == "tmdb" {
			var p, q string
			_ = json.Unmarshal(c.Args[0], &p)
			_ = json.Unmarshal(c.Args[1], &q)
			_, got = movieQuery(p, q)
		} else {
			got = validAI(c.Path, c.Args[0])
		}
		if got != c.Valid {
			t.Errorf("case %d %s", i, c.Path)
		}
	}
	t.Log(len(cases), "reference cases")
}
func fakeReply(status int, data string) *http.Response {
	return &http.Response{StatusCode: status, Header: http.Header{}, Body: io.NopCloser(strings.NewReader(data))}
}
func TestRelayIsolation(t *testing.T) {
	calls := 0
	s := &providerRelay{auth: testCreds(), TMDB: "fixture", Worker: "relay", slots: make(chan struct{}, 1)}
	s.client = &http.Client{Transport: transportFunc(func(r *http.Request) (*http.Response, error) {
		calls++
		if r.Header.Get("Cookie") != "" || r.Header.Get("Authorization") == "tv-a" {
			t.Fatal("device headers")
		}
		switch r.URL.Host {
		case "api.themoviedb.org":
			if r.Header.Get("Authorization") != "Bearer fixture" {
				t.Fatal("auth")
			}
			return fakeReply(503, ""), nil
		case "image.tmdb.org":
			if r.Header.Get("Authorization") != "" {
				t.Fatal("poster credentials")
			}
			return fakeReply(200, "\xff\xd8\xff"), nil
		case "127.0.0.1:18888":
			if r.Header.Get("Authorization") != "relay" || strings.Contains(r.URL.RawQuery, "api_key") {
				t.Fatal("wrong credential")
			}
			if (r.Header.Get("X-TV-Subscribers") == "1") != (r.URL.Path == "/v1/youtube/channel") {
				t.Fatal("subscriber flag")
			}
			if r.URL.Path == "/v1/ai/chat" {
				return fakeReply(503, `{"error":"daily_limit","extra":"secret"}`), nil
			}
			return fakeReply(200, `{"belongs_to_collection":{"id":3}}`), nil
		}
		t.Fatal("unknown host")
		return nil, nil
	})}
	for _, tc := range []struct {
		path, key, body string
		code            int
	}{
		{"tmdb/movie/1", "", "", 401}, {"tmdb/movie/1", "serverops-monitor", "", 403}, {"tmdb/movie/1?url=x", "tv-a", "", 400}, {"ai/chat", "tv-a", "{}", 400}, {"youtube/channel?interval=1", "tv-a", "", 400}, {"network/speed", "tv-a", "", 400},
	} {
		method := "GET"
		if tc.body != "" {
			method = "POST"
		}
		if invoke(s, method, apiPrefix+tc.path, tc.key, tc.body).Code != tc.code {
			t.Fatal(tc.path)
		}
	}
	if calls != 0 {
		t.Fatal("invalid request reached backend")
	}
	for _, p := range []string{"1", "1", "2"} {
		res := invoke(s, "GET", apiPrefix+"tmdb/movie/"+p, "tv-a", "")
		if res.Header().Get("X-API-Egress") != "us" || !strings.Contains(res.Body.String(), "collection_lookup") {
			t.Fatal("fallback")
		}
	}
	if calls != 3 {
		t.Fatal("cache or backoff")
	}
	if invoke(s, "GET", apiPrefix+"tmdb/poster/test.jpg", "tv-a", "").Code != 200 {
		t.Fatal("poster")
	}
	if invoke(s, "GET", apiPrefix+"youtube/channel", "tv-a", "").Code != 200 {
		t.Fatal("channel")
	}
	res := invoke(s, "POST", apiPrefix+"ai/chat", "tv-a", `{"query":"test","history":[]}`)
	if res.Code != 503 || strings.TrimSpace(res.Body.String()) != `{"error":"daily_limit"}` {
		t.Fatal("worker error")
	}
}
func TestNativeRoutes(t *testing.T) {
	t.Setenv("TV_NATIVE_RELAY", "1")
	want := "127.0.0.1:18794"
	h := gatewayWithTransport(&service{auth: testCreds()}, transportFunc(func(r *http.Request) (*http.Response, error) {
		if r.URL.Host != want {
			t.Fatal("routing")
		}
		return fakeReply(200, "{}"), nil
	}))
	for p := range postLimits {
		invoke(h, "POST", apiPrefix+p, "tv-a", "{}")
	}
	invoke(h, "GET", apiPrefix+"tmdb/movie/1", "tv-a", "")
	invoke(h, "GET", apiPrefix+"youtube/channel", "tv-a", "")
	want = "127.0.0.1:18788"
	invoke(h, "GET", apiPrefix+"network/speed", "tv-a", "")
}

func TestUSMovieCLI(t *testing.T) {
	var output strings.Builder
	calls := 0
	client := &http.Client{Transport: transportFunc(func(r *http.Request) (*http.Response, error) {
		calls++
		if r.URL.Host != "api.themoviedb.org" || r.URL.Query().Get("api_key") != strings.Repeat("a", 32) || r.Header.Get("Authorization") != "" {
			t.Fatal("provider auth")
		}
		return fakeReply(200, `{"id":7}`), nil
	})}
	for _, path := range []string{"/collection/7", "/collection/../bad", "https://invalid.test"} {
		data, _ := json.Marshal(object{"credential": strings.Repeat("a", 32), "path": path, "query": "language=ru-RU"})
		if lookupMovie(strings.NewReader(string(data)), &output, client) != (path == "/collection/7") {
			t.Fatal("invalid path")
		}
	}
	if calls != 1 || output.String() != `{"id":7}` {
		t.Fatal("unexpected output")
	}
}
