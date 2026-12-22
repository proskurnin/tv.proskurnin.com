#!/usr/bin/env python3
"""Read-only snapshots before/after a physical Power press on a verified nino 5925."""
import argparse
import datetime
import ipaddress
import os
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
ADB = Path.home() / 'Library/Android/sdk/platform-tools/adb'


def guard(address):
    ip = ipaddress.IPv4Address(address)
    if ip not in ipaddress.ip_network('192.168.18.0/24'):
        raise ValueError('Expected a verified LAN address')
    return ('[ "$(getprop ro.product.model)" = MiTV-MSSP1 ] && '
            '[ "$(getprop ro.product.device)" = nino ] && '
            '[ "$(getprop ro.build.version.incremental)" = 5925 ] && '
            f'ip -4 addr show wlan0 | grep -Fq "inet {ip}/" || exit 2; ')


# Filter on the TV itself. Never forward raw key events or log messages.
EVENTS = r"""
/ ProskurninHomeKeys *: POWER pass-through action=0 repeat=0$/ { print $1, "launcher-down" }
/ ProskurninHomeKeys *: POWER pass-through action=1 repeat=0$/ { print $1, "launcher-up" }
/ WindowManager *: KEYCODE_POWER down$/ { print $1, "policy-down" }
/ WindowManager *: KEYCODE_POWER down--else$/ { print $1, "policy-up" }
/ WindowManager *: intercept powerKey to turn screen on$/ { print $1, "policy-picture-on" }
/ NinoPower *: Power sleep confirmed$/ { print $1, "power-confirmed" }
/ PowerManagerService *: Going to sleep due to screen timeout/ { print $1, "timeout-sleep" }
/ PowerManagerService *: Waking up from sleep/ { print $1, "system-wake" }
/ PowerManagerService *: Going to sleep due to power button/ { print $1, "system-sleep" }
/ ProskurninPresence *: (standby|off|on) sent$/ { print $1, "report-" $(NF-1) }
"""

# These are panel backlight events. The red indicator needs a human observation.
PANEL_EVENTS = r"""
$1 ~ /^[0-9]+[.][0-9]+$/ {
    if (/pm_cust: do post_autosleep work/) print $1, "resume-request"
    if (/pm_cust: end post_autosleep work/) print $1, "resume-end"
    if (/BLBeforePwmOn.*hGpioBacklight to level on/) print $1, "backlight-on"
    if (/_SetPanelBacklightStatus.*Enable = 0$/) print $1, "backlight-off"
    if (/_SetPanelBacklightStatus.*Enable = 1$/) print $1, "backlight-restore"
}
"""

STATUS = """date +%s
cat /proc/sys/kernel/random/boot_id
settings get global power_picture_off
dumpsys power | grep -E 'mWakefulness=|mLastSleepTime=|mLastWakeTime='
dumpsys window policy | grep -Eo 'm(Short|Long)PressOnPowerBehavior=[A-Za-z_0-9]+'
dumpsys package local.proskurnin.preview | grep 'versionName=' | head -1
dumpsys activity activities | awk '/mResumedActivity/ && seen==0 {seen=1; print "foreground=" ($0 ~ / local[.]proskurnin[.]preview\\/[.]NinoPanelActivity / ? "panel" : ($0 ~ / local[.]proskurnin[.]preview\\/[.]MainActivity / ? "home" : "other"))} END {if (seen==0) print "foreground=none"}'
dumpsys activity services local.proskurnin.ninopanel | grep -c 'ServiceRecord.*PanelService' | sed 's/^/panel_service_records=/'
dumpsys activity services local.proskurnin.preview | grep -c 'ServiceRecord.*HomeKeyService' || true
"""


def snapshot(shell):
    state = shell(STATUS).strip().splitlines()
    if len(state) < 6 or not re.fullmatch('[0-9a-f-]{36}', state[1]) or state[2] not in ('0', '1'):
        raise ValueError('Incomplete power snapshot')
    events = shell("logcat -b main -b system -d -v epoch -s ProskurninHomeKeys:I WindowManager:V "
                   "PowerManagerService:I NinoPower:I ProskurninPresence:I | awk '" + EVENTS + "' | tail -40")
    rows = [f'device_epoch={state[0]}', f'boot={state[1]}', f'picture={state[2]}',
            *state[3:-1], f'home_service_records={state[-1]}']
    rows.append(events.strip() or 'No retained Power markers. Result inconclusive.')
    panel = shell("logcat -b kernel -d -v epoch 2>/dev/null | awk '" + PANEL_EVENTS + "' | tail -50")
    rows.append(panel.strip() or 'No retained panel markers.')
    return '\n'.join(rows) + '\n'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--ip', required=True, help='Confirm via Baz before each check')
    parser.add_argument('--local-port', type=int, help='Existing loopback tunnel to this TV')
    parser.add_argument('--adb-port', type=int, default=5037)
    args = parser.parse_args()
    prefix = guard(args.ip)
    target = f'127.0.0.1:{args.local_port}' if args.local_port else args.ip + ':5555'

    def shell(cmd):
        return subprocess.check_output([ADB, '-P', str(args.adb_port), '-s', target, 'shell',
                                        prefix + cmd], text=True, timeout=20)

    os.umask(0o077)
    result = snapshot(shell)
    folder = ROOT / 'reports/xiaomi-power/private'
    folder.mkdir(parents=True, exist_ok=True)
    path = folder / datetime.datetime.now().strftime('%Y%m%d-%H%M%S-%f.log')
    with path.open('x') as fp:
        fp.write(result)
    print(result.replace(result.splitlines()[1], 'boot saved locally'), end='')


if __name__ == '__main__':
    main()
