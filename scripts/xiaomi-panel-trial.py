#!/usr/bin/env python3
"""Opt-in, supervised 20 second picture test for nino 5925 only. No power keys."""
import argparse
import datetime
import ipaddress
import os
from pathlib import Path
import shlex
import subprocess
import time

ADB = Path.home() / 'Library/Android/sdk/platform-tools/adb'
ROOT = Path(__file__).resolve().parents[1]
PANEL = 'power_picture_off'
SETTINGS_SHA = 'edd377e0ed48b7e78e5608f3c75788db96f7f1150161bf8a523856c1fd3ddb14'
HOME = 'local.proskurnin.preview/.MainActivity'


def guard(address):
    ip = ipaddress.IPv4Address(address)
    if ip not in ipaddress.ip_network('192.168.18.0/24'):
        raise ValueError('Not on the home network')
    return ('[ "$(getprop ro.product.model)" = MiTV-MSSP1 ] && '
            '[ "$(getprop ro.product.device)" = nino ] && '
            '[ "$(getprop ro.build.version.incremental)" = 5925 ] && '
            f'ip -4 addr show wlan0 | grep -Fq "inet {ip}/" || exit 2; ')


def trial_command():
    # Keep a local recovery process independent of Wi-Fi. A change of foreground
    # activity or the built-in settings observer turning the panel on ends the test.
    script = f"""
set -e
lock=/data/local/tmp/proskurnin-nino-picture
mkdir "$lock" || exit 4
armed=0
restore() {{
    if [ "$armed" = 1 ]; then
        for i in 1 2 3; do
            [ "$(settings get global {PANEL})" = 1 ] && break
            settings put global {PANEL} 1 || true
            sleep 1
        done
    fi
    rmdir "$lock"
}}
trap restore EXIT
trap 'exit 1' INT TERM
active() {{
    dumpsys activity activities | grep mResumedActivity | head -1 | grep -Fq ' {HOME} '
}}
[ "$(settings get global {PANEL})" = 1 ] || exit 5
dumpsys power | grep -q 'mWakefulness=Awake' || exit 6
active || exit 7
if dumpsys media_session | grep -q 'state=PlaybackState {{state=3'; then exit 8; fi
armed=1
settings put global {PANEL} 0
end=$(( $(cut -d. -f1 /proc/uptime) + 20 ))
while [ "$(cut -d. -f1 /proc/uptime)" -lt "$end" ]; do
    sleep 1
    [ "$(settings get global {PANEL})" = 0 ] && active || break
done
"""
    return ('/system/bin/nohup /system/bin/setsid /system/bin/sh -c ' +
            shlex.quote(script) + ' </dev/null >/dev/null 2>&1 &')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("ip")
    parser.add_argument("--run", action="store_true", help="Owner present, supervised trial")
    args = parser.parse_args()
    prefix = guard(args.ip)
    os.umask(0o077)
    log = ROOT / 'reports/xiaomi-panel/private'
    log.mkdir(parents=True, exist_ok=True)
    path = log / (datetime.datetime.now().strftime('%Y%m%d-%H%M%S-%f') + '.log')

    def shell(cmd):
        return subprocess.check_output([ADB, '-s', args.ip + ':5555', 'shell', prefix + cmd],
                                       text=True, timeout=12).strip()

    def sample():
        result = shell(f"""settings get global {PANEL}
ip -4 addr show wlan0 | head -1 | cut -d: -f1
dumpsys power | grep mWakefulness= | head -1
if dumpsys activity activities | grep mResumedActivity | head -1 | grep -Fq ' {HOME} '; then echo home; else echo other; fi
dumpsys media_session | grep -c 'state=PlaybackState {{state=3' || true""")
        row = result.splitlines()
        if len(row) != 5:
            raise RuntimeError('Missing device status')
        line = datetime.datetime.now().isoformat(timespec='seconds') + ' ' + ' '.join(result.split())
        with path.open('a') as out:
            print(line, file=out)
        print(line, flush=True)
        return row

    before = sample()
    if not args.run:
        return
    if before[0] != '1' or before[2].strip() != 'mWakefulness=Awake' or before[3:] != ['home', '0']:
        raise SystemExit('Requires picture on, Home in foreground and no playback')
    if shell('pm path com.android.tv.settings | sed "s/^package://" | xargs sha256sum | cut -d" " -f1') != SETTINGS_SHA:
        raise SystemExit('Settings changed')
    if not shell('dumpsys content | grep -F "settings/global/power_picture_off:" || true'):
        raise SystemExit('Missing picture observer')
    shell('test -x /system/bin/nohup && test -x /system/bin/setsid')
    shell(trial_command())
    time.sleep(3)
    try:
        dark = sample()[0] == '0'
    finally:
        time.sleep(20)
        if sample()[0] != '1':
            raise SystemExit('Verify the panel immediately. No repeat trial.')
    if not dark:
        raise SystemExit('Picture off not observed. Do not infer hardware support.')


if __name__ == '__main__':
    main()
