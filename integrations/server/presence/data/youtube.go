package main

import (
	"encoding/json"
	"errors"
	"io"
	"os"
	"strconv"
	"time"
)

var quota = errors.New("quota_or_rate_limit")

const channelID = "UCIJ1iB_5TQf-NUCkzrvXn4w"

func channelData(b []byte, now int64) (map[string]any, error) {
	var ch struct {
		Items []struct {
			ID         string
			Snippet    struct{ Title string }
			Statistics struct {
				HiddenSubscriberCount bool
				SubscriberCount       string
			}
		}
	}
	if json.Unmarshal(b, &ch) != nil || len(ch.Items) == 0 || ch.Items[0].ID != channelID || ch.Items[0].Snippet.Title == "" {
		return nil, unavailable
	}
	c := ch.Items[0]
	var count any
	if !c.Statistics.HiddenSubscriberCount {
		n, err := strconv.ParseUint(c.Statistics.SubscriberCount, 10, 63)
		if err != nil {
			return nil, unavailable
		}
		count = n
	}
	return map[string]any{"channel_id": c.ID, "title": c.Snippet.Title, "handle": "@ProskurninLife", "hidden": c.Statistics.HiddenSubscriberCount, "subscriber_count": count, "rounded": true, "fetched_at": now}, nil
}

// US worker invokes this only for a cache miss. The API key is read over
// stdin, never from the command line. No credentials enter the result.
func youtubeCLI() {
	key, err := io.ReadAll(io.LimitReader(os.Stdin, 1025))
	if err != nil || len(key) == 0 || len(key) > 1024 {
		os.Exit(1)
	}
	b, err := fetch(fixedClient(8*time.Second), "https://www.googleapis.com/youtube/v3/channels?part=snippet%2Cstatistics&forHandle=ProskurninLife", string(key))
	if errors.Is(err, quota) {
		os.Exit(2)
	}
	if err != nil {
		os.Exit(1)
	}
	data, err := channelData(b, time.Now().Unix())
	if err != nil {
		os.Exit(3)
	}
	_ = json.NewEncoder(os.Stdout).Encode(data)
}
