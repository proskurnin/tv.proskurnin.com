#!/usr/bin/env python3
"""Read-only, bounded Sber probe. Only the physical power buttons leave the TV."""
import argparse
import ipaddress
import re
import subprocess
from pathlib import Path

ADB = Path.home() / "Library/Android/sdk/platform-tools/adb"
SOURCES = {"4B10": ("bluetooth", "0074"),
           "MStar Smart TV IR Receiver": ("infrared", "0074"),
           "MStar Smart TV Keypad": ("case", "0046")}


def guard(address):
    ip = ipaddress.IPv4Address(address)
    if ip not in ipaddress.ip_network("192.168.18.0/24"):
        raise ValueError("Unexpected network")
    return ('[ "$(getprop ro.product.model)" = SaluteTV ] && '
            '[ "$(getprop ro.product.device)" = m7332_eu ] && '
            f'ip -4 addr show wlan0 | grep -Fq "inet {ip}/" || exit 2; ')


def probe(seconds):
    if type(seconds) is not int or not 1 <= seconds <= 120:
        raise ValueError("Invalid duration")
    # Resolve nodes by name on each run; Android can renumber them on reconnect.
    script = 'for dev in /sys/class/input/event*/device/name; do\n'
    script += 'node=${dev%/device/name}; file=/dev/input/${node##*/}\n'
    script += 'case "$(cat "$dev")" in\n'
    for name, (source, key) in SOURCES.items():
        script += f'''"{name}") source={source}; key={key} ;;\n'''
    script += '''*) continue ;; esac
[ -r "$file" ] || continue
echo "watch $source"
'''
    # No unfiltered event stream is sent to ADB or written to disk.
    script += f'timeout {seconds} getevent -qt "$file" 2>/dev/null | '
    script += r'''awk -v label="$source" -v key="$key" '
NF>=4 && $(NF-2)=="0001" && $(NF-1)==key && ($NF=="00000001" || $NF=="00000000") {
    direction = ($NF=="00000001" ? "down" : "up")
    sub(/^\[ */, "", $0)
    sub(/\].*/, "", $0)
    if ($0 ~ /^[0-9]+[.][0-9]+$/) { print label, $0, direction; fflush() }
}' &
done
wait
'''
    return script


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("address")
    parser.add_argument("--seconds", type=int, default=60)
    args = parser.parse_args()
    command = guard(args.address) + probe(args.seconds)
    with subprocess.Popen([ADB, "-s", args.address + ":5555", "shell", command],
                          stdout=subprocess.PIPE, text=True) as process:
        for line in process.stdout:
            if re.fullmatch(r"watch (bluetooth|infrared|case)|(bluetooth|infrared|case) [0-9]+\.[0-9]+ (down|up)", line.strip()):
                print(line.strip(), flush=True)
        raise SystemExit(process.wait())


if __name__ == "__main__":
    main()
