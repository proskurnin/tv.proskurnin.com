import hashlib
from pathlib import Path
import runpy
import subprocess
import unittest
from unittest.mock import patch

script = runpy.run_path(str(Path(__file__).resolve().parents[1] / 'scripts/update-sber-standby.py'))
screens = script['SCREENS']
payload = b'signed-apk-fixture'


class FakeDevice:
    def __init__(self):
        self.commands = []
        self.states = [['0', ' mWakefulness=Awake', activity, '2', '1', 'same-boot']
                       for activity in (screens[0], script['COVER'], screens[1], screens[1])]
        self.result = 122
        self.disconnect = False
        self.digest = hashlib.sha256(payload).hexdigest()

    def state(self):
        return self.states.pop(0)

    def installed(self):
        return 'base.apk', self.digest

    def shell(self, command, data=None, timeout=10):
        self.commands.append(command)
        if command.startswith('pm install-create'):
            return 'Success: created install session [75]'
        if command.startswith('pm install-write'):
            assert data == payload
            return 'Success: streamed'
        if command.startswith('am broadcast'):
            assert command.endswith('--ei target 123')
            return 'Broadcast completed: result=' + str(self.result)
        if command == 'pm install-commit 75' and self.disconnect:
            raise subprocess.TimeoutExpired(command, timeout)
        if command == 'dumpsys activity services ' + script['PANEL']:
            return script['PANEL'] + '/.PanelService'
        if command in ('pm install-commit 75', 'pm install-abandon 75'):
            return 'Success'
        raise AssertionError(command)


class StandbyUpdateTest(unittest.TestCase):
    def setUp(self):
        self.device = FakeDevice()

    def transfer(self):
        with patch('time.sleep'):
            script['transfer'](self.device, payload, 123, 'same-boot')

    def test_stages_before_transfer(self):
        self.transfer()
        self.assertEqual([c.split()[1] for c in self.device.commands],
                         ['install-create', 'install-write', 'broadcast', 'install-commit', 'activity'])
        self.assertFalse(self.device.states)

    def test_guard(self):
        self.assertIn('m7332_eu', script['guard']('192.168.18.201'))
        for bad in ('10.0.0.10', '192.168.18.1;exit', '::1'):
            with self.assertRaises(ValueError):
                script['guard'](bad)

    def test_wrong_session_or_helper(self):
        for index, value in enumerate(['1', 'mWakefulness=Asleep', 'other', '1', '0', 'another-boot']):
            with self.subTest(index=index):
                self.device = FakeDevice()
                self.device.states[0][index] = value
                with self.assertRaises(RuntimeError):
                    self.transfer()
                self.assertEqual(self.device.commands[-1], 'pm install-abandon 75')
                self.assertEqual(len(self.device.commands), 3)

    def test_refused_or_interrupted_before_commit(self):
        for refused in (True, False):
            self.device = FakeDevice()
            if refused:
                self.device.result = 0
            else:
                self.device.states[1][0] = '1'
            with self.assertRaises(RuntimeError):
                self.transfer()
            self.assertNotIn('pm install-commit 75', self.device.commands)
            self.assertEqual(self.device.commands[-1], 'pm install-abandon 75')

    def test_no_commit_retry_on_disconnect(self):
        self.device.disconnect = True
        with self.assertRaises(subprocess.TimeoutExpired):
            self.transfer()
        self.assertEqual(self.device.commands.count('pm install-commit 75'), 1)

    def test_reject_false_success(self):
        for mismatch in (True, False):
            self.device = FakeDevice()
            if mismatch:
                self.device.digest = 'wrong'
            else:
                self.device.states[-1][0] = '1'
            with self.assertRaises(RuntimeError):
                self.transfer()
            self.assertNotIn('pm install-abandon 75', self.device.commands)
