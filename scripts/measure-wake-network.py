#!/usr/bin/env python3
"""Sample an already connected TV. Does not wake it, change settings or start apps.

Widget and video counters are untagged wlan0 totals by UID [rx bytes, tx bytes].
TCP counters are system-wide [out segments, retransmitted segments].
Null means no comparable reading. The Android interval can precede this test.
"""
import argparse
import ipaddress
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import time

MODELS = {"sber": ("SaluteTV", "m7332_eu"), "xiaomi": ("MiTV-MSSP1", "nino")}
ADB = shutil.which("adb") or str(Path.home() / "Library/Android/sdk/platform-tools/adb")
PROBE = r"""
cat /proc/sys/kernel/random/boot_id
date +%s
cat /proc/sys/net/ipv6/conf/wlan0/disable_ipv6
dumpsys power | grep -E 'mWakefulness=|mLast(Wake|Sleep)Time='
dumpsys connectivity | grep 'NetworkAgentInfo{ ni' | grep 'type: WIFI' | grep -o VALIDATED
awk '/^Tcp: [0-9]/{print "tcp",$12,$13}' /proc/net/snmp
if test -r /proc/net/xt_qtaguid/stats; then
 awk '$2=="wlan0" && $3=="0x0" {rx[$4]+=$6;tx[$4]+=$8}
 END{for(i in rx)printf "uid %s %.0f %.0f\n",i,rx[i],tx[i]}' /proc/net/xt_qtaguid/stats
fi
dumpsys connmetrics | grep 'WIFI, dns avg=' | tail -1
true
"""


def delta(current, previous):
    if previous is None or len(current) != len(previous):
        return None
    values = [x-y for x, y in zip(current, previous)]
    return values if min(values) >= 0 else None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("profile", choices=MODELS)
    parser.add_argument("ip", type=ipaddress.IPv4Address)
    parser.add_argument("--seconds", type=int, default=30, choices=range(1, 301), metavar="1..300")
    args = parser.parse_args()
    model, device = MODELS[args.profile]
    guard = (f'[ "$(getprop ro.product.model)" = "{model}" ] && '
             f'[ "$(getprop ro.product.device)" = "{device}" ] && '
             f'ip -4 addr show wlan0 | grep -Fq "inet {args.ip}/" || exit 2; ')

    def read(command):
        result = subprocess.run([ADB, "-s", f"{args.ip}:5555", "shell", guard+command],
                                stdout=subprocess.PIPE, text=True, timeout=15)
        if result.returncode:
            raise SystemExit("No verified ADB connection, model or Wi-Fi address. Stopped.")
        return result.stdout

    packages = {"home": "local.proskurnin.preview", "youtube": "com.google.android.youtube.tv",
                "okko": "tv.okko.androidtv" if args.profile == "sber" else "ru.more.play"}
    ids = dict(re.findall(r"package:([\w.]+) uid:(\d+)", read("pm list packages -U")))
    version = read("dumpsys package local.proskurnin.preview | grep -m1 versionName=").strip()
    if not version or packages["home"] not in ids:
        raise SystemExit("Launcher not found")
    os.umask(0o077)
    folder = Path(__file__).resolve().parents[1] / "reports" / "wake-network" / "private"
    folder.mkdir(parents=True, exist_ok=True)
    path = folder / f"{args.profile}-{time.time_ns()}.jsonl"
    print(path, flush=True)
    previous = {}
    boot = None
    with path.open("x") as log:
        for delay in (0, args.seconds):
            time.sleep(delay)
            raw = read(PROBE)
            first, stamp, ipv6, *_ = raw.splitlines()
            if boot and first != boot:
                raise SystemExit("Boot changed during measurement")
            boot = first
            counters = {k: [int(a), int(b)] for k, a, b in re.findall(
                r"^uid (\d+) (\d+) (\d+)$", raw, re.M)}
            data = {key: counters.get(ids.get(name)) for key, name in packages.items()}
            tcp = re.search(r"^tcp (\d+) (\d+)$", raw, re.M)
            data["tcp_out_retrans"] = list(map(int, tcp.groups())) if tcp else None
            record = dict(version=version, epoch=int(stamp), ipv6_disabled=ipv6,
                          wifi_validated="VALIDATED" in raw.splitlines(),
                          power=re.findall(r"m(?:Wakefulness|LastWakeTime|LastSleepTime)=(?:\d+|[A-Za-z]+)", raw),
                          last_wifi_interval=next((line for line in raw.splitlines()
                                                   if "WIFI, dns avg=" in line), None),
                          counters=data, changes={k: delta(v, previous.get(k)) if v else None
                                                  for k, v in data.items()})
            previous = data
            print(json.dumps(record), file=log, flush=True)
            print(stamp, record["changes"], flush=True)


if __name__ == "__main__":
    main()
