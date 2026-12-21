package main

import (
	"bytes"
	"encoding/json"
	"strings"
	"unicode/utf8"
)

type object = map[string]any

var textLimits = map[string]int{"version": 24, "profile": 16, "remote_version": 24, "model": 40}
var bounds = map[string][2]int64{
	"sleep_s": {0, 1e8}, "standby_poweroff_min": {0, 10080},
	"net_ready_ms": {0, 1e9}, "net_wifi_start_ms": {0, 1e9}, "net_search_ms": {0, 1e9},
	"net_connect_ms": {0, 1e9}, "net_ip_ms": {0, 1e9}, "net_validate_ms": {0, 1e9},
	"code": {0, 1e6}, "uptime_s": {0, 1e8}, "screen_on_s": {0, 1e8},
	"wifi_rssi": {-127, 0}, "mem_free_mb": {0, 1e6}, "storage_free_mb": {0, 1e7},
}

func integer(value any, low, high int64) bool {
	n, ok := value.(json.Number)
	if !ok {
		return false
	}
	i, err := n.Int64()
	return err == nil && low <= i && i <= high
}
func short(value any, n int) bool {
	s, ok := value.(string)
	return ok && utf8.RuneCountInString(s) <= n
}

func validAPI(value any) bool {
	groups, ok := value.(object)
	if !ok {
		return false
	}
	for group, item := range groups {
		switch group {
		case "weather", "youtube", "ai", "cinema", "tmdb", "speech", "dream":
		default:
			return false
		}
		result, ok := item.(object)
		if !ok {
			return false
		}
		for k := range result {
			switch k {
			case "ok", "age_s", "ms", "code":
			default:
				return false
			}
		}
		for k, v := range (object{"age_s": json.Number("0"), "ms": json.Number("0"), "code": ""}) {
			if _, present := result[k]; !present {
				result[k] = v
			}
		}
		if _, ok := result["ok"].(bool); !ok || !integer(result["age_s"], 0, 1e8) || !integer(result["ms"], 0, 1e6) || !short(result["code"], 24) {
			return false
		}
	}
	return true
}

// Keep the same closed schema as device_status.py. Never retain raw requests.
func parseReport(body []byte) object {
	if !utf8.Valid(body) || !json.Valid(body) {
		return nil
	}
	d := json.NewDecoder(bytes.NewReader(body))
	d.UseNumber()
	var report object
	if d.Decode(&report) != nil || !integer(report["seq"], 0, 1e9) {
		return nil
	}
	switch report["event"] {
	case "on", "beat", "off", "standby", "poweroff", "poweroff_failed":
	default:
		return nil
	}
	if _, ok := report["health"]; !ok {
		report["health"] = object{}
	}
	health, ok := report["health"].(object)
	if !ok || len(report) != 3 {
		return nil
	}
	poweroff := report["event"] == "poweroff" || report["event"] == "poweroff_failed"
	for k, v := range health {
		switch k {
		case "reason":
			if !poweroff || v != "auto_after_sleep" {
				return nil
			}
			continue
		case "sleep_s", "standby_poweroff_min", "standby_keep_wifi":
			if v == nil || (!poweroff && report["event"] != "standby") {
				return nil
			}
		}
		if limit, ok := textLimits[k]; ok {
			if !short(v, limit) {
				return nil
			}
		} else if b, ok := bounds[k]; ok {
			if strings.HasPrefix(k, "net_") && (report["event"] != "on" || v == nil) {
				return nil
			}
			if v == nil {
				delete(health, k)
			} else if !integer(v, b[0], b[1]) {
				return nil
			}
		} else {
			switch k {
			case "home_service", "voice_service", "dream_ours", "standby_keep_wifi":
				if _, ok := v.(bool); !ok {
					return nil
				}
			case "api":
				if !validAPI(v) {
					return nil
				}
			default:
				return nil
			}
		}
	}
	return report
}
