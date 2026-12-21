package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"io"
	"maps"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"time"
)

var invalidSnapshot = errors.New("invalid or incomplete private presence snapshot")

// A full snapshot contains exactly the configured TVs. A sleeping TV's last
// report can be old. Never move its received timestamp forward during restore.
func restore(path string, auth credentials, now int64) (map[string]object, error) {
	info, err := os.Lstat(path)
	if err != nil || !info.Mode().IsRegular() || info.Mode().Perm()&0077 != 0 || info.Size() > 1<<20 {
		return nil, invalidSnapshot
	}
	raw, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	var stamp struct {
		Now int64 `json:"now"`
	}
	if json.Unmarshal(raw, &stamp) != nil || stamp.Now <= 0 || stamp.Now > now+1 || auth["serverops-monitor"] == nil {
		return nil, invalidSnapshot
	}
	snapshot := newHandoff().snapshot(raw, stamp.Now)
	if snapshot == nil {
		return nil, invalidSnapshot
	}
	records := snapshot["devices"].(object)
	expected := len(auth) - 1
	if auth[syntheticID] != nil {
		expected--
	}
	if len(records) != expected {
		return nil, invalidSnapshot
	}
	devices := make(map[string]object)
	for id, entry := range records {
		if auth[id] == nil || id == "serverops-monitor" || id == syntheticID {
			return nil, invalidSnapshot
		}
		devices[id] = entry.(object)
	}
	return devices, nil
}

func persist(path string, devices map[string]object, now int64) error {
	dir := filepath.Dir(path)
	tmp, err := os.CreateTemp(dir, ".presence-*")
	if err != nil {
		return err
	}
	defer os.Remove(tmp.Name())
	err = json.NewEncoder(tmp).Encode(object{"now": now, "devices": devices})
	if err == nil {
		err = tmp.Sync()
	}
	closeErr := tmp.Close()
	if err != nil {
		return err
	}
	if closeErr != nil {
		return closeErr
	}
	if err = os.Rename(tmp.Name(), path); err != nil {
		return err
	}
	directory, err := os.Open(dir)
	if err != nil {
		return err
	}
	defer directory.Close()
	return directory.Sync()
}

func (s *service) put(id string, report object) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	now := time.Now().Unix()
	report["received"] = now
	if s.path != "" {
		next := maps.Clone(s.devices)
		next[id] = report
		if err := persist(s.path, next, now); err != nil {
			return err
		}
	}
	s.devices[id] = report
	return nil
}

// Seed from a fresh, authenticated GET, supplied through stdin by the operator.
// Never replace an existing database, even when the input is valid.
func seed(path string, auth credentials, src io.Reader) error {
	raw, err := io.ReadAll(io.LimitReader(src, (1<<20)+1))
	if err != nil || len(raw) > 1<<20 {
		return invalidSnapshot
	}
	var stamp struct {
		Now int64 `json:"now"`
	}
	now := time.Now().Unix()
	if json.Unmarshal(raw, &stamp) != nil || stamp.Now < now-60 {
		return invalidSnapshot
	}
	tmp, err := os.CreateTemp(filepath.Dir(path), ".seed-*")
	if err != nil {
		return err
	}
	defer os.Remove(tmp.Name())
	_, err = tmp.Write(raw)
	if err == nil {
		err = tmp.Sync()
	}
	closeErr := tmp.Close()
	if err != nil {
		return err
	}
	if closeErr != nil {
		return closeErr
	}
	if _, err = restore(tmp.Name(), auth, now); err != nil {
		return err
	}
	return os.Link(tmp.Name(), path)
}

// A standby write never controls whether Go accepts or stores the event.
// Copy only the original validated fields, not the reception timestamp.
func (s *service) backup(token string, report object) bool {
	copy := maps.Clone(report)
	delete(copy, "received")
	// The standby Python service may still use the pre-1.63 schema.
	// Keep all timing fields in the primary immutable snapshot.
	if health, ok := report["health"].(object); ok {
		legacy := maps.Clone(health)
		switch report["event"] {
		case "standby", "poweroff", "poweroff_failed":
			copy["event"] = "off"
			for _, k := range []string{"standby_keep_wifi", "standby_poweroff_min", "sleep_s", "reason"} {
				delete(legacy, k)
			}
		}
		for k := range legacy {
			if strings.HasPrefix(k, "net_") {
				delete(legacy, k)
			}
		}
		copy["health"] = legacy
	}
	data, err := json.Marshal(copy)
	if err != nil {
		return false
	}
	req, err := http.NewRequest(http.MethodPost, "http://127.0.0.1:18788"+endpoint, bytes.NewReader(data))
	if err != nil {
		return false
	}
	req.Header.Set("Authorization", token)
	req.Header.Set("Content-Type", "application/json")
	resp, err := s.mirror.Do(req)
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	return resp.StatusCode == 200
}
