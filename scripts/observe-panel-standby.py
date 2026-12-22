#!/usr/bin/env python3
"""Bounded, passive sampling of Sber or Xiaomi events from a local gateway snapshot.
No credentials, network calls or actions on the TV. Redirect stdout to a private file.
"""
import argparse
import json
from pathlib import Path
import time


def extract(snapshot, model="SaluteTV"):
    devices = snapshot["devices"].values()
    tv, = [v for v in devices if v["health"].get("model") == model]
    h = tv["health"]
    return dict(model=model, keep_wifi=h.get("standby_keep_wifi"), received=tv["received"], seq=tv["seq"], event=tv["event"],
                sleep_s=h.get("sleep_s"), timer=h.get("standby_poweroff_min"),
                net_ms=h.get("net_ready_ms"), uptime_s=h.get("uptime_s"),
                rssi=h.get("wifi_rssi"))


def observe(path, hours, model="SaluteTV"):
    end = time.monotonic() + hours * 3600
    previous = None
    last = 0
    while time.monotonic() < end:
        try:
            current = extract(json.loads(path.read_bytes()), model)
        except (OSError, ValueError, KeyError, TypeError, AttributeError):
            current = {"error": "snapshot_unavailable"}
        if current != previous or time.monotonic() - last >= 300:
            print(json.dumps(dict(at=int(time.time()), **current)), flush=True)
            previous = current
            last = time.monotonic()
        time.sleep(2)
    print(json.dumps(dict(at=int(time.time()), complete=True)), flush=True)


def summarize(rows):
    previous = None
    first = last = None
    gaps = []
    sessions = []
    sleep = None
    complete = False
    unavailable = 0
    for row in rows:
        if last is not None and row["at"] - last > 320:
            gaps.append((last, row["at"]))
        last = row["at"]
        first = last if first is None else first
        if row.get("complete"):
            complete = True
            continue
        key = row.get("received"), row.get("seq"), row.get("error")
        if previous != key:
            print(json.dumps(row))
            if row.get('error'):
                unavailable += 1
            elif row.get('event') == 'standby':
                started = row['received'] - (row.get('sleep_s') or 0)
                if sleep is None or abs(started - sleep['start']) > 120:
                    sleep = dict(start=started, timer=row.get('timer'), reports=0,
                                 last_report=row['received'], max_interval=0, end_event=None)
                    sessions.append(sleep)
                interval = row['received'] - sleep['last_report']
                sleep.update(reports=sleep['reports']+1, last_report=row['received'],
                             max_interval=max(interval, sleep['max_interval']))
            elif sleep is not None and row.get('event') in ('on','off','beat','poweroff'):
                sleep.update(end_event=row['event'], end_received=row['received'])
                sleep = None
            previous = key
    for session in sessions:
        end = session.get('end_received', last)
        session['tail_s'] = end - session['last_report']
        session['gap_over_70min'] = max(session['max_interval'], session['tail_s']) > 4200
    print(json.dumps(dict(start=first, end=last, observer_gaps=gaps, complete=complete,
                          read_errors=unavailable, sessions=sessions)))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("path", type=Path)
    parser.add_argument("--hours", type=int, choices=range(1,97), default=12)
    parser.add_argument("--model", choices=("SaluteTV", "MiTV-MSSP1"), default="SaluteTV")
    parser.add_argument("--summary", action="store_true")
    args = parser.parse_args()
    if args.summary:
        with args.path.open() as f:
            summarize(json.loads(line) for line in f if line.strip())
    else:
        observe(args.path, args.hours, args.model)
