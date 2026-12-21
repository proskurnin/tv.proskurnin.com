#!/usr/bin/env python3
"""Update Standard during a verified Sber panel session. Defaults to read-only.
The helper and Home must already implement the handoff protocol (1.1 and 1.69).
"""
import argparse
import datetime
import hashlib
import ipaddress
import os
from pathlib import Path
import re
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
SDK = Path(os.getenv('ANDROID_SDK_ROOT', Path.home() / 'Library/Android/sdk'))
BT = SDK / 'build-tools/35.0.0'
HOME = 'local.proskurnin.preview'
PANEL = 'local.proskurnin.panel'
COVER = PANEL + '/.UpdateActivity'
SCREENS = (HOME + '/.SberPanelActivity', HOME + '/.PanelResume')


def guard(address):
    ip = ipaddress.IPv4Address(address)
    if ip not in ipaddress.ip_network('192.168.18.0/24'):
        raise ValueError('Unexpected network')
    return ('[ "$(getprop ro.product.model)" = SaluteTV ] && '
            '[ "$(getprop ro.product.device)" = m7332_eu ] && '
            f'ip -4 addr show wlan0 | grep -Fq "inet {ip}/" || exit 2; ')


def apk_info(path):
    def tool(*args):
        return subprocess.check_output(list(args), text=True, timeout=30)
    cert = tool(BT/'apksigner', 'verify', '--print-certs', path)
    digest, = re.findall(r'^Signer #1 certificate SHA-256 digest: ([a-f0-9]{64})$', cert, re.M)
    badge = tool(BT/'aapt2', 'dump', 'badging', path).splitlines()[0]
    match = re.search(r"package: name='([^']+)' versionCode='([0-9]+)'", badge)
    manifest = tool(BT/'aapt2', 'dump', 'xmltree', '--file', 'AndroidManifest.xml', path)
    if not match or match[1] != HOME or any('="'+name+'"' not in manifest
            for name in ('.SberPanelActivity', '.PanelResume', '.PanelUpdateReceiver')):
        raise ValueError('Expected a compatible Standard APK')
    return int(match[2]), digest


class Device:
    def __init__(self, address):
        self.prefix = guard(address)
        self.adb = [str(SDK/'platform-tools/adb'), '-s', address + ':5555']

    def shell(self, command, payload=None, timeout=10):
        raw = subprocess.check_output(self.adb + ['shell', '-T', self.prefix + command],
                                      input=payload, timeout=timeout)
        return raw.decode().strip()

    def installed(self):
        remote = self.shell('pm path ' + HOME).removeprefix('package:')
        if not re.fullmatch('/data/app/local[.]proskurnin[.]preview-[a-zA-Z0-9=_-]+/base[.]apk', remote):
            raise RuntimeError('Unexpected installation path')
        return remote, self.shell('sha256sum '+remote).split()[0]

    def state(self):
        return self.shell("""settings get global power_picture_off
dumpsys power | grep -m 1 mWakefulness=
dumpsys activity activities | grep mResumedActivity | head -1 | awk '{print $4}'
dumpsys package local.proskurnin.panel | grep -m 1 versionCode= | cut -d= -f2 | cut -d' ' -f1
dumpsys package local.proskurnin.panel | grep -c 'WRITE_SECURE_SETTINGS: granted=true'
cat /proc/sys/kernel/random/boot_id""").splitlines()


def check_state(state, boot, expected):
    if (len(state) != 6 or state[0] != '0' or state[1].strip() != 'mWakefulness=Awake'
            or state[2] not in expected or int(state[3]) < 2 or state[4] != '1'
            or not state[5] or state[5] != boot):
        raise RuntimeError('Required Sber session not active')


def wait_screen(device, boot, screens, seconds):
    limit = time.monotonic() + seconds
    while True:
        state = device.state()
        if len(state) == 6 and state[2] in screens:
            check_state(state, boot, screens)
            return
        if not state or state[0] != '0' or time.monotonic() >= limit:
            raise RuntimeError('Transfer interrupted or timed out')
        time.sleep(.3)


def transfer(device, payload, version, boot):
    # Send all APK bytes before the short window in which the helper owns the panel.
    out = device.shell('pm install-create -r -S '+str(len(payload)))
    match = re.fullmatch(r'Success: created install session \[([0-9]+)\]', out)
    if not match:
        raise RuntimeError('Cannot stage installation')
    sid = match[1]
    committed = False
    try:
        out = device.shell(f'pm install-write -S {len(payload)} {sid} base.apk -', payload, 90)
        if not out.startswith('Success'):
            raise RuntimeError('Staging failed')
        check_state(device.state(), boot, SCREENS)
        result = device.shell('am broadcast --user 0 --receiver-registered-only '
                              f'-a {HOME}.PREPARE_UPDATE -p {HOME} --ei target {version}')
        if not re.search(r'\bresult=122\b', result):
            raise RuntimeError('Home refused transfer. Check timer and panel state.')
        wait_screen(device, boot, (COVER,), 6)
        # No blind retry after a disconnect. The TV watchdog runs independently.
        if device.shell('pm install-commit '+sid, timeout=50) != 'Success':
            raise RuntimeError('Installation failed')
        committed = True
        wait_screen(device, boot, SCREENS, 20)
        if device.installed()[1] != hashlib.sha256(payload).hexdigest():
            raise RuntimeError('Installed APK mismatch')
        # A resumed Activity alone can still be waiting for its first service
        # reply. Check again after the independent 8-second handoff timeout.
        time.sleep(9)
        check_state(device.state(), boot, SCREENS)
        if PANEL + "/.PanelService" not in device.shell("dumpsys activity services " + PANEL):
            raise RuntimeError('Panel service not running after update')
    finally:
        if not committed:
            try:
                device.shell('pm install-abandon '+sid)
            except (subprocess.SubprocessError, OSError):
                pass


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('ip')
    parser.add_argument('apk', type=Path)
    parser.add_argument('--install', action='store_true')
    args = parser.parse_args()
    os.umask(0o077)
    device = Device(args.ip)
    initial = device.state()
    check_state(initial, initial[-1] if initial else None, SCREENS)
    remote, old_hash = device.installed()
    folder = ROOT/'backups'/('panel-'+datetime.datetime.now().strftime('%Y%m%d-%H%M%S-%f'))/'private'
    folder.mkdir(parents=True)
    original = folder/'before.apk'
    (folder/'before.state').write_text('\n'.join(initial))
    subprocess.run(device.adb + ['pull',remote,str(original)], check=True, timeout=60)
    if hashlib.sha256(original.read_bytes()).hexdigest() != old_hash:
        raise RuntimeError('Baseline changed')
    previous, signer = apk_info(original)
    payload = args.apk.read_bytes()
    target, new_signer = apk_info(args.apk)
    if previous < 122 or target <= previous or new_signer != signer or payload != args.apk.read_bytes():
        raise RuntimeError('Expected a newer, identically signed Standard build')
    print(f'Compatible Standard {previous} -> {target}')
    if not args.install:
        return
    if device.installed()[1] != old_hash:
        raise RuntimeError('Installed version changed')
    transfer(device, payload, target, initial[-1])
    print('APK hash and resumed dark session verified')


if __name__ == '__main__':
    main()
