import sys, unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'integrations' / 'server'))
from device_status import validate, Store, MAX_BODY  # noqa: E402


class DeviceStatusTest(unittest.TestCase):
    def test_panel_sleep(self):
        health = dict(standby_keep_wifi=True, standby_poweroff_min=10080, sleep_s=300)
        for event in ('standby', 'poweroff', 'poweroff_failed'):
            fields = dict(health)
            if event != 'standby':
                fields['reason'] = 'auto_after_sleep'
            self.assertEqual(validate(dict(event=event,seq=2,health=fields))['health'], fields)
        for event,fields in [('on',health), ('beat',health), ('standby',dict(reason='auto_after_sleep')),
                             ('poweroff',dict(reason='other')), ('standby',dict(sleep_s=-1)),
                             ('standby',dict(standby_poweroff_min=10081))]:
            with self.assertRaises(ValueError):
                validate(dict(event=event,seq=2,health=fields))

    def test_net_bringup(self):
        times = dict(net_ready_ms=12000, net_wifi_start_ms=5000, net_search_ms=4000,
                     net_connect_ms=1000, net_ip_ms=1000, net_validate_ms=1000)
        self.assertEqual(validate(dict(event='on', seq=3, health=times))['health'], times)
        for event, value in [('beat', 1), ('off', 0), ('on', -1), ('on', None), ('on', False)]:
            with self.assertRaises(ValueError):
                validate(dict(event=event, seq=4, health={'net_ready_ms': value}))

    def test_valid_beat(self):
        r = validate({'event': 'beat', 'seq': 7, 'health': {
            'version': '1.52.0', 'code': 97, 'home_service': True, 'wifi_rssi': -55, 'mem_free_mb': 900,
            'api': {'weather': {'ok': True, 'age_s': 40, 'code': '', 'ms': 300}}}})
        self.assertEqual(r['health']['api']['weather']['ms'], 300)
        self.assertEqual(r['event'], 'beat')

    def test_rejects_unknown_and_bad(self):
        for bad in ({'event': 'x', 'seq': 1}, {'event': 'on', 'seq': -1}, {'event': 'on', 'seq': True},
                    {'event': 'on', 'seq': 1, 'health': {'ssid': 'Home'}},
                    {'event': 'on', 'seq': 1, 'health': {'version': 'x' * 25}},
                    {'event': 'on', 'seq': 1, 'health': {'api': {'mail': {'ok': True}}}},
                    {'event': 'on', 'seq': 1, 'health': {'api': {'ai': {'ok': 'yes'}}}},
                    {'event': 'on', 'seq': 1, 'extra': 1}, ['on']):
            with self.assertRaises(ValueError, msg=str(bad)):
                validate(bad)

    def test_null_rssi_skipped(self):
        self.assertNotIn('wifi_rssi', validate({'event': 'on', 'seq': 1, 'health': {'wifi_rssi': None}})['health'])

    def test_store(self):
        s = Store(clock=lambda: 1000)
        s.put('tv-sdx43', validate({'event': 'on', 'seq': 1}))
        snap = s.snapshot()
        self.assertEqual(snap['devices']['tv-sdx43']['received'], 1000)
        self.assertEqual(snap['now'], 1000)
        self.assertGreater(MAX_BODY, 1000)


if __name__ == '__main__':
    unittest.main()
