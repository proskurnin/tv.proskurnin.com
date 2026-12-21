#!/usr/bin/env python3
"""Sber-only picture-off trial. Defaults to observation, never sends Power or toggles Wi-Fi."""
import argparse
import datetime as dt
import ipaddress
import os
from pathlib import Path
import shlex
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
ADB = Path.home() / 'Library/Android/sdk/platform-tools/adb'
KEY = 'power_picture_off'
HOME = 'local.proskurnin.preview'
TRIAL = HOME + '/.SberPanelTrialActivity'


def guard(address):
    ip = ipaddress.IPv4Address(address)
    if not any(ip in ipaddress.ip_network(block) for block in ('10.0.0.0/8', '172.16.0.0/12', '192.168.0.0/16')):
        raise ValueError('Expected a local Sber IPv4 address')
    return ('[ "$(getprop ro.product.model)" = SaluteTV ] && '
            '[ "$(getprop ro.product.device)" = m7332_eu ] && '
            f'ip -4 addr show wlan0 | grep -Fq "inet {ip}/" || exit 2; ')


def trial_command(seconds):
    if type(seconds) is not int or seconds not in (20, 300):
        raise ValueError('Unsupported duration')
    # The TV, not an SSH/ADB session, owns the return timer. Avoid stale writes
    # from a previous trial by refusing overlapping starts.
    script = f"""
set -e
lock=/data/local/tmp/proskurnin-panel-trial
mkdir "$lock" || exit 4
restore() {{
    if [ "$armed" = 1 ]; then
        for attempt in 1 2 3; do
            [ "$(settings get global {KEY})" = 1 ] && break
            settings put global {KEY} 1 || true
            sleep 1
        done
    fi
    rmdir "$lock"
}}
armed=0
trap restore EXIT
trap 'exit 1' INT TERM
[ "$(settings get global {KEY})" = 1 ] || exit 5
dumpsys power | grep -q 'mWakefulness=Awake' || exit 6
active() {{
    dumpsys activity activities | grep mResumedActivity | head -1 | grep -Fq ' {TRIAL} '
}}
active || exit 7
if dumpsys media_session | grep -q 'state=PlaybackState {{state=3'; then exit 8; fi
armed=1
settings put global {KEY} 0
end=$(( $(cut -d. -f1 /proc/uptime) + {seconds} ))
while [ "$(cut -d. -f1 /proc/uptime)" -lt "$end" ]; do
    sleep 2
    active || break
done
"""
    return ('/system/bin/nohup /system/bin/setsid /system/bin/sh -c ' +
            shlex.quote(script) + ' </dev/null >/dev/null 2>&1 &')


def read_sample(sample, wait=time.sleep):
    """Retry only observations. Never replay an application start or panel write."""
    for retry in range(5):
        try:
            return sample()
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
            if retry == 4 or getattr(error, 'returncode', None) == 2:
                raise
            print('ADB observation interrupted. On-TV timer is independent.', flush=True)
            wait(3)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('ip', help='Sber IP verified against its MAC on Baz')
    parser.add_argument('--seconds', choices=(20, 300), default=20, type=int)
    parser.add_argument('--run', action='store_true', help='Temporarily turn off the panel')
    args = parser.parse_args()
    prefix = guard(args.ip)
    adb = [str(ADB), '-s', args.ip + ':5555']
    os.umask(0o077)
    directory = ROOT / 'reports' / 'sber-panel' / 'private'
    directory.mkdir(parents=True, exist_ok=True)
    path = directory / (dt.datetime.now().strftime('%Y%m%d-%H%M%S-%f') + '.log')

    def shell(cmd):
        return subprocess.check_output(adb + ['shell', prefix + cmd], text=True, timeout=10).strip()

    def sample():
        result = shell(f"""settings get global {KEY}
cat /sys/class/net/wlan0/ifindex
dumpsys power | grep mWakefulness= | head -1
dumpsys bluetooth_manager | grep 'state:' | head -1
dumpsys activity activities | grep mResumedActivity | head -1 | awk '{{print $4}}' | cut -d/ -f1
dumpsys media_session | grep -c 'state=PlaybackState {{state=3' || true""")
        row = result.splitlines()
        if len(row) != 6:
            raise RuntimeError('Incomplete device state')
        line = dt.datetime.now().isoformat(timespec='seconds') + ' ' + ' '.join(result.split())
        print(line, flush=True)
        with path.open('a') as f:
            print(line, file=f)
        return row

    baseline = sample()
    if not args.run:
        return
    if (baseline[0] != '1' or baseline[2].strip() != 'mWakefulness=Awake'
            or baseline[-2:] != [HOME, '0']):
        raise SystemExit('Requires awake Sber at Home, picture on, no media playback')
    if not shell('dumpsys content | grep -F "settings/global/power_picture_off:" || true'):
        raise SystemExit('Missing TV settings observer')
    if 'versionCode=118 ' not in shell('dumpsys package ' + HOME + ' | grep versionCode='):
        raise SystemExit('Expected Sber diagnostic build 118')
    shell('am start -W -n ' + TRIAL)
    shell(trial_command(args.seconds))
    start = time.monotonic()
    time.sleep(3)
    if read_sample(sample)[0] != '0':
        raise SystemExit('Picture-off not confirmed. Check the local guard before retrying.')
    while time.monotonic() < start + args.seconds:
        time.sleep(max(0, min(30, start + args.seconds - time.monotonic())))
        if read_sample(sample)[0] != '0':
            break
    time.sleep(3)
    after = read_sample(sample)
    if after[0] == '0':
        shell('settings put global power_picture_off 1')
        after = sample()
    if after[0] != '1' or after[1] != baseline[1]:
        raise SystemExit('Check panel return and WLAN interface manually')
    print('Original setting and interface confirmed. Verify panel visually.')


if __name__ == '__main__':
    main()
