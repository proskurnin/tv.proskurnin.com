package main

import (
	"bytes"
	"encoding/json"
	"encoding/xml"
	"io"
	"math"
	"net/url"
	"strconv"
	"strings"
	"time"
)

const meteo = "https://api.open-meteo.com/v1/forecast?latitude=55.75&longitude=37.62&current=temperature_2m,weather_code,is_day,wind_speed_10m&wind_speed_unit=ms&timeformat=unixtime"
const wttr = "https://wttr.in/55.75,37.62?format=j1&lang=ru"

func forecast(name string, ttl int64) (source, error) {
	address := map[string]string{"open_meteo": meteo, "wttr": wttr}[name]
	if address == "" {
		return source{}, unavailable
	}
	return source{name, address, ttl, 21600, func(b []byte, now int64) (json.RawMessage, error) {
		var temp float64
		if name == "open_meteo" {
			var payload struct {
				Current struct {
					Time int64    `json:"time"`
					Temp *float64 `json:"temperature_2m"`
					Code *int     `json:"weather_code"`
				} `json:"current"`
			}
			if json.Unmarshal(b, &payload) != nil || payload.Current.Code == nil || payload.Current.Temp == nil {
				return nil, unavailable
			}
			age := now - payload.Current.Time
			if age < -3600 || age > 21600 {
				return nil, unavailable
			}
			temp = *payload.Current.Temp
		} else {
			var payload struct {
				Conditions []struct {
					Temp string                   `json:"temp_C"`
					Lang []struct{ Value string } `json:"lang_ru"`
					Desc []struct{ Value string } `json:"weatherDesc"`
				} `json:"current_condition"`
			}
			if json.Unmarshal(b, &payload) != nil || len(payload.Conditions) == 0 {
				return nil, unavailable
			}
			c := payload.Conditions[0]
			if (len(c.Lang) == 0 || c.Lang[0].Value == "") && (len(c.Desc) == 0 || c.Desc[0].Value == "") {
				return nil, unavailable
			}
			var err error
			temp, err = strconv.ParseFloat(c.Temp, 64)
			if err != nil {
				return nil, unavailable
			}
		}
		if math.IsNaN(temp) || temp < -90 || temp > 65 {
			return nil, unavailable
		}
		return b, nil
	}}, nil
}

func positive(s string) float64 {
	v, err := strconv.ParseFloat(strings.ReplaceAll(strings.TrimSpace(s), ",", "."), 64)
	if err != nil || v <= 0 || math.IsNaN(v) || math.IsInf(v, 0) {
		return 0
	}
	return v
}
func cbr(b []byte, _ int64) (json.RawMessage, error) {
	var feed struct {
		XMLName xml.Name                                    `xml:"ValCurs"`
		Date    string                                      `xml:"Date,attr"`
		Rows    []struct{ CharCode, Nominal, Value string } `xml:"Valute"`
	}
	d := xml.NewDecoder(bytes.NewReader(b))
	d.CharsetReader = func(label string, r io.Reader) (io.Reader, error) {
		if !strings.EqualFold(label, "windows-1251") {
			return nil, unavailable
		}
		// Only ASCII tags, dates, currency codes and numeric fields are consumed.
		raw, err := io.ReadAll(r)
		for i, x := range raw {
			if x >= 128 {
				raw[i] = '?'
			}
		}
		return bytes.NewReader(raw), err
	}
	if d.Decode(&feed) != nil {
		return nil, unavailable
	}
	if _, err := time.Parse("02.01.2006", feed.Date); err != nil {
		return nil, unavailable
	}
	rates := map[string]float64{}
	for _, row := range feed.Rows {
		switch row.CharCode {
		case "USD", "EUR", "CNY":
			value, n := positive(row.Value), positive(row.Nominal)
			if value == 0 || n == 0 {
				return nil, unavailable
			}
			rates[row.CharCode] = value / n
		}
	}
	if len(rates) != 3 {
		return nil, unavailable
	}
	return json.Marshal(map[string]any{"date": feed.Date, "rates": rates, "source": "CBR"})
}
func rate(query string, now time.Time) (source, error) {
	q, err := url.ParseQuery(query)
	if err != nil {
		return source{}, unavailable
	}
	for k, v := range q {
		if len(v) != 1 || v[0] == "" || (k != "base" && k != "quote" && k != "date") {
			return source{}, unavailable
		}
	}
	day, base, quote := q.Get("date"), q.Get("base"), q.Get("quote")
	dateSuffix := ""
	if day != "" {
		d, e := time.Parse("2006-01-02", day)
		if e != nil || d.After(now.UTC().Add(24*time.Hour)) || d.Before(now.UTC().Add(-8*24*time.Hour)) {
			return source{}, unavailable
		}
		dateSuffix = "?date_req=" + d.Format("02/01/2006")
	}
	if base == "" && quote == "" {
		return source{"CBR-" + day, "https://www.cbr.ru/scripts/XML_daily.asp" + dateSuffix, 21600, 21600, cbr}, nil
	}
	switch base {
	case "USD", "EUR", "CNY", "GBP", "CHF", "JPY", "AED", "RUB", "BTC", "ETH", "SOL":
	default:
		return source{}, unavailable
	}
	if quote == base || (quote != "USD" && quote != "EUR" && quote != "RUB") {
		return source{}, unavailable
	}
	addr := "https://api.coinbase.com/v2/exchange-rates?currency=" + base
	ttl := int64(300)
	if day != "" {
		addr = "https://api.coinbase.com/v2/prices/" + base + "-" + quote + "/spot?date=" + day
		ttl = 21600
	}
	return source{"Coinbase-" + base + "-" + quote + "-" + day, addr, ttl, ttl, func(raw []byte, _ int64) (json.RawMessage, error) {
		var data struct {
			Data struct {
				Base, Currency, Amount string
				Rates                  map[string]string
			}
		}
		if json.Unmarshal(raw, &data) != nil {
			return nil, unavailable
		}
		row := data.Data
		amount := positive(row.Amount)
		if day == "" {
			if row.Currency != base {
				return nil, unavailable
			}
			amount = positive(row.Rates[quote])
		} else if row.Base != base || row.Currency != quote {
			return nil, unavailable
		}
		if amount == 0 {
			return nil, unavailable
		}
		return json.Marshal(map[string]any{"base": base, "currency": quote, "amount": amount, "source": "Coinbase"})
	}}, nil
}
