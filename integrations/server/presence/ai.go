package main

import (
	"bytes"
	"encoding/base64"
	"encoding/json"
	"regexp"
	"slices"
	"strings"
	"unicode/utf8"
)

func only(m object, fields ...string) bool {
	for key := range m {
		if !slices.Contains(fields, key) {
			return false
		}
	}
	return m != nil
}
func textRange(v any, min, max int) bool {
	s, ok := v.(string)
	n := utf8.RuneCountInString(s)
	return ok && n >= min && n <= max
}
func option(m object, k string, choices ...string) bool {
	v, present := m[k]
	s, ok := v.(string)
	return !present || (ok && slices.Contains(choices, s))
}
func optionalBool(m object, k string) bool { v, has := m[k]; _, ok := v.(bool); return !has || ok }
func labels(v any, count, min, max int) bool {
	a, ok := v.([]any)
	if !ok || len(a) > count {
		return false
	}
	for _, s := range a {
		if !textRange(s, min, max) {
			return false
		}
	}
	return true
}

var speechID = regexp.MustCompile("^[0-9a-f]{32}$")
var cinemaYear = regexp.MustCompile("^(18|19|20|21)[0-9]{2}$")

func validAI(path string, raw []byte) bool {
	var m object
	dec := json.NewDecoder(bytes.NewReader(raw))
	dec.UseNumber()
	if !utf8.Valid(raw) || !json.Valid(raw) || dec.Decode(&m) != nil || m == nil {
		return false
	}
	query, _ := m["query"].(string)
	switch path {
	case "ai/speech":
		id, _ := m["speech_id"].(string)
		return len(m) == 1 && speechID.MatchString(id)
	case "ai/transcribe":
		audio, _ := m["audio"].(string)
		if len(m) != 2 || len(audio) > 1000000 || strings.ContainsAny(audio, "\r\n") {
			return false
		}
		b, e := base64.StdEncoding.DecodeString(audio)
		return e == nil && len(b) >= 256 && len(b) <= 750000 && (m["mime"] == "audio/webm" && bytes.HasPrefix(b, []byte{26, 69, 223, 163}) || m["mime"] == "audio/mp4" && string(b[4:8]) == "ftyp")
	case "ai/cinema":
		year, _ := m["year"].(string)
		return len(m) == 5 && m["provider"] != nil && option(m, "provider", "kinopoisk", "ivi", "okko", "premier", "kion", "wink", "zona") && integer(m["id"], 1, 9999999999) && cinemaYear.MatchString(year) && textRange(m["title"], 1, 160) && textRange(m["original_title"], 1, 160)
	case "ai/chat":
		history, ok := m["history"].([]any)
		if !only(m, "query", "history", "web_search") || !optionalBool(m, "web_search") || !textRange(strings.TrimSpace(query), 2, 800) || !ok || len(history) > 6 || len(history)%2 != 0 {
			return false
		}
		total := 0
		for i, v := range history {
			item, _ := v.(object)
			if len(item) != 2 || item["role"] != [2]string{"user", "assistant"}[i%2] || !textRange(item["content"], 1, 1200) {
				return false
			}
			total += utf8.RuneCountInString(item["content"].(string))
		}
		return total <= 4000
	case "ai/movies":
		if !textRange(strings.TrimSpace(query), 3, 400) || !option(m, "type_override", "none", "film", "animation") {
			return false
		}
		if _, ok := m["candidates"]; !ok {
			titles, present := m["exclude_titles"]
			return only(m, "query", "exclude_titles", "research", "type_override") && optionalBool(m, "research") && (!present || labels(titles, 60, 1, 160))
		}
		a, ok := m["candidates"].([]any)
		if !only(m, "query", "candidates", "requested_type", "type_override") || !option(m, "requested_type", "any", "film", "animation", "documentary") || !ok || len(a) > 12 {
			return false
		}
		seen := map[int64]bool{}
		for _, v := range a {
			c, _ := v.(object)
			if !only(c, "id", "title", "original_title", "year", "runtime", "overview", "keywords", "genres", "original_language", "popularity", "rating") || !integer(c["runtime"], 0, 2000) {
				return false
			}
			n, _ := c["id"].(json.Number)
			id, err := n.Int64()
			if err != nil || id <= 0 || seen[id] {
				return false
			}
			seen[id] = true
			if !short(c["title"], 160) || !short(c["original_title"], 160) || !short(c["year"], 4) || !short(c["overview"], 2500) || !short(c["original_language"], 2) || !labels(c["keywords"], 40, 0, 100) || !labels(c["genres"], 40, 0, 100) {
				return false
			}
			for _, k := range []string{"popularity", "rating"} {
				if value, has := c[k]; has {
					n, _ := value.(json.Number)
					f, e := n.Float64()
					if e != nil || f < 0 || f > 1e6 {
						return false
					}
				}
			}
		}
		return true
	}
	return false
}
