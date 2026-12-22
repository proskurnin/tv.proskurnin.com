import contextlib
import io
import json
from pathlib import Path
import runpy
import unittest

observer = runpy.run_path(str(Path(__file__).parents[1] / "scripts/observe-panel-standby.py"))


class ObserverTest(unittest.TestCase):
    def test_minimal_output(self):
        tv = dict(event="standby", received=10, seq=4, health=dict(model="SaluteTV",
                  sleep_s=123, standby_poweroff_min=0, api="private"))
        snapshot = dict(devices={"private":tv, "other":{"health":{"model":"another"}}})
        result = observer["extract"](snapshot)
        self.assertEqual(result["sleep_s"], 123)
        self.assertEqual(result["timer"], 0)
        self.assertNotIn("private", json.dumps(result))
        snapshot["devices"]["second"] = tv
        with self.assertRaises(ValueError):
            observer["extract"](snapshot)

    def test_xiaomi_timer(self):
        tv = dict(event="standby", received=10, seq=4, health=dict(model="MiTV-MSSP1",
                  standby_keep_wifi=True, standby_poweroff_min=4320))
        snapshot = dict(devices={"private":tv, "other":{"health":{"model":"SaluteTV"}}})
        result = observer["extract"](snapshot, "MiTV-MSSP1")
        self.assertTrue(result["keep_wifi"])
        self.assertEqual(result["timer"], 4320)
        self.assertNotIn("private", json.dumps(result))

    def test_repeated_status_is_not_a_heartbeat(self):
        row = dict(event="standby", seq=2, received=11)
        with contextlib.redirect_stdout(io.StringIO()) as output:
            observer["summarize"]([dict(row, at=i) for i in [11,311,701]])
        lines = output.getvalue().splitlines()
        self.assertEqual(len(lines), 2)
        self.assertEqual(json.loads(lines[-1])["observer_gaps"], [[311,701]])

    def test_session_gaps_are_separate_from_observer_gaps(self):
        def event(at, seq, status, seconds):
            return dict(at=at, received=at, event=status, seq=seq, sleep_s=seconds, timer=0)
        first = event(50, 3, 'standby', 0)
        next_report = event(1850, 4, 'standby', 1800)
        rows = [first, dict(first, at=350), next_report, dict(next_report, at=6300),
                event(6320, 5, 'on', None), dict(at=6400, complete=True)]
        with contextlib.redirect_stdout(io.StringIO()) as output:
            observer['summarize'](rows)
        summary = json.loads(output.getvalue().splitlines()[-1])
        self.assertTrue(summary['complete'])
        session, = summary['sessions']
        self.assertEqual(session['reports'], 2)
        self.assertEqual(session['max_interval'], 1800)
        self.assertEqual(session['end_event'], 'on')
        self.assertTrue(session['gap_over_70min'])
