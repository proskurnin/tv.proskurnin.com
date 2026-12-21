"""Exercise the on-TV timer using local fake Android commands, without ADB."""
import importlib.util
from pathlib import Path
import shlex
import subprocess
import tempfile
import unittest
from unittest.mock import Mock

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location('panel', ROOT / 'scripts/sber-panel-trial.py')
panel = importlib.util.module_from_spec(spec)
spec.loader.exec_module(panel)
xiaomi_spec = importlib.util.spec_from_file_location("xiaomi_panel", ROOT / "scripts/xiaomi-panel-trial.py")
xiaomi = importlib.util.module_from_spec(xiaomi_spec)
xiaomi_spec.loader.exec_module(xiaomi)


class PanelTrialTest(unittest.TestCase):
    def test_observer_recovers_only_from_transient_errors(self):
        sample = Mock(side_effect=[subprocess.CalledProcessError(1, 'adb'),
                                   subprocess.TimeoutExpired('adb', 1), ['0']])
        self.assertEqual(panel.read_sample(sample, lambda _: None), ['0'])
        mismatch = Mock(side_effect=subprocess.CalledProcessError(2, 'guard'))
        with self.assertRaises(subprocess.CalledProcessError):
            panel.read_sample(mismatch, lambda _: None)
        mismatch.assert_called_once()

    def test_profile_and_limits(self):
        guard = panel.guard('10.11.12.13')
        self.assertIn('SaluteTV', guard)
        self.assertIn('m7332_eu', guard)
        for address in ('127.0.0.1', '8.8.8.8', 'invalid'):
            with self.assertRaises(ValueError):
                panel.guard(address)
        for seconds in (0, 301, 86400, '300', 20.0):
            with self.assertRaises(ValueError):
                panel.trial_command(seconds)

    def run_trial(self, seconds=20, setting=1, media=0, active='local.proskurnin.preview',
                  power='Awake', interrupted=False, busy=False, nino=False):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp)
            (path / 'state').write_text(str(setting))
            if busy:
                (path / 'lock').mkdir()
            command = xiaomi.trial_command() if nino else panel.trial_command(seconds)
            body = shlex.split(command)[4].replace('/data/local/tmp/proskurnin-nino-picture', './lock')
            body = body.replace('/data/local/tmp/proskurnin-panel-trial', './lock')
            fake = """
settings() {
    [ "$2" = global ] && [ "$3" = power_picture_off ] || exit 99
    if [ "$1" = get ]; then cat state; else echo "$4" >> actions; echo "$4" > state; fi
}
dumpsys() {
    case "$1" in
        activity) echo "mResumedActivity: ActivityRecord{0 u0 $active/.SberPanelTrialActivity t1}" ;;
        power) echo "mWakefulness=$power" ;;
        media_session) echo "state=PlaybackState {state=$media" ;;
    esac
}
echo 100 > ticks
cut() { cat ticks; }
sleep() {
    echo "$1" >> times
    if [ "$interrupt" = 1 ] && [ "$(cat ticks)" = 100 ]; then echo 101 > ticks; return 1; fi
    echo $(( $(cat ticks) + $1 )) > ticks
}
"""
            if nino:
                fake = fake.replace('.SberPanelTrialActivity', '.MainActivity')
            result = subprocess.run(['/bin/sh', '-c', fake + body], cwd=path,
                                    env={'PATH': '/bin:/usr/bin', 'active': active, 'media': str(media),
                                         'power': power, 'interrupt': str(int(interrupted))},
                                    capture_output=True, timeout=12)
            self.assertEqual((path/'state').read_text().strip(), str(setting))
            self.assertEqual((path/'lock').exists(), busy)
            if result.returncode == 0 or interrupted:
                self.assertEqual((path/'actions').read_text().split(), ['0', '1'])
                if not interrupted:
                    self.assertEqual(sum(map(int, (path/'times').read_text().split())), seconds + 1)  # restore verification
            else:
                self.assertFalse((path/'actions').exists())
            return result.returncode

    def test_nino_separate_adapter(self):
        guard = xiaomi.guard("192.168.18.202")
        for field in ("MiTV-MSSP1", "nino", "5925", "wlan0"):
            self.assertIn(field, guard)
        self.assertNotIn("SaluteTV", guard)
        with self.assertRaises(ValueError):
            xiaomi.guard("127.0.0.1")
        self.assertEqual(self.run_trial(nino=True), 0)
        for case in [dict(setting=0), dict(media=3), dict(active='other.app'),
                     dict(power='Asleep'), dict(busy=True), dict(interrupted=True)]:
            self.assertNotEqual(self.run_trial(nino=True, **case), 0)

    def test_restore(self):
        for seconds in (20, 300):
            self.assertEqual(self.run_trial(seconds), 0)
        self.assertNotEqual(self.run_trial(interrupted=True), 0)

    def test_no_change_if_unsafe(self):
        for case in [dict(setting=0), dict(media=3), dict(active='other.app'),
                     dict(power='Asleep'), dict(busy=True)]:
            self.assertNotEqual(self.run_trial(**case), 0)
