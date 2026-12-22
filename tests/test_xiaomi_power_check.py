from pathlib import Path
import runpy
import subprocess
import unittest

probe = runpy.run_path(str(Path(__file__).resolve().parents[1] / 'scripts/xiaomi-power-check.py'))


class XiaomiPowerCheck(unittest.TestCase):
    def test_guard(self):
        guard = probe['guard']
        with self.assertRaises(ValueError):
            guard('127.0.0.1')
        for value in ['MiTV-MSSP1', 'nino', '5925', 'inet 192.168.18.42/', 'exit 2']:
            self.assertIn(value, guard('192.168.18.42'))

    def test_only_fixed_markers(self):
        data = """10.1  40  43 I ProskurninHomeKeys: HOME DOWN
10.2  40  43 I ProskurninHomeKeys: POWER pass-through action=0 repeat=0
10.3  40  43 I ProskurninHomeKeys: POWER pass-through action=0 repeat=1
10.4  40  43 I ProskurninHomeKeys: POWER pass-through action=1 repeat=0
10.5  40  43 E WindowManager: KEYCODE_POWER down--else
10.6  40  43 E WindowManager: any other key or field
10.7  40  43 I ProskurninPresence: standby sent
10.8  40  43 I PowerManagerService: Going to sleep due to power button (uid 1)
10.9  40  43 I PowerManagerService: Going to sleep due to screen timeout (uid 1)
11.0  40  43 I PowerManagerService: Waking up from sleep (uid 1)"""
        output = subprocess.check_output(['awk', probe['EVENTS']], input=data, text=True)
        self.assertEqual(output.splitlines(), ['10.2 launcher-down', '10.4 launcher-up',
                         '10.5 policy-up', '10.7 report-standby', '10.8 system-sleep',
                         '10.9 timeout-sleep', '11.0 system-wake'])

    def test_backlight_is_not_an_indicator_reading(self):
        data = """12.031 I pm_cust: do post_autosleep work
12.040 W DEVICE_PANEL [BLBeforePwmOn]set hGpioBacklight to level on.
12.050 W DEVICE_PANEL _MI_DISPOUT_SetPanelBacklightStatus[3368] Enable = 0
12.134 I pm_cust: end post_autosleep work
12.234 I unrelated LED text
13.100 W DEVICE_PANEL _MI_DISPOUT_SetPanelBacklightStatus[3368] Enable = 1"""
        result = subprocess.check_output(['awk', probe['PANEL_EVENTS']], input=data, text=True)
        self.assertEqual(result.splitlines(), ['12.031 resume-request', '12.040 backlight-on',
                         '12.050 backlight-off', '12.134 resume-end', '13.100 backlight-restore'])

    def test_no_evidence(self):
        with self.assertRaises(ValueError):
            probe['snapshot'](lambda _: '')
        state = '100\n' + 'a'*36 + '\n1\nmWakefulness=Awake\nversionName=1.74\n1'
        self.assertIn('inconclusive', probe['snapshot'](lambda cmd: state if 'dumpsys' in cmd else ''))
