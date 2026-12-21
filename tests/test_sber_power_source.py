import runpy
import subprocess
import unittest
from pathlib import Path

probe = runpy.run_path(str(Path(__file__).resolve().parents[1] / 'scripts/sber-power-source.py'))


class PowerSourceTest(unittest.TestCase):
    def test_guard(self):
        self.assertIn('m7332_eu', probe['guard']('192.168.18.201'))
        with self.assertRaises(ValueError):
            probe['guard']('127.0.0.1')
        for bad in (0, 121, '5', True):
            with self.assertRaises(ValueError):
                probe['probe'](bad)

    def test_filter(self):
        command = probe['probe'](15)
        subprocess.run(['sh', '-n', '-c', command], check=True)
        program = command.split('key="$key" \'', 1)[1].split("' &", 1)[0]
        events = """[    345.012300] 0001 0074 00000001
[    345.023400] 0001 001e 00000001
[    345.034500] 0001 0074 00000002
[    345.045600] 0004 0074 00000001
[    345.054300] 0001 0046 00000001
[    345.067800] 0001 0074 00000000
"""
        for key, expected in [('0074', ['345.012300 down', '345.067800 up']),
                              ('0046', ['345.054300 down'])]:
            result = subprocess.run(['awk', '-v', 'label=test', '-v', 'key='+key, program],
                                    text=True, input=events, capture_output=True, check=True)
            self.assertEqual(result.stdout.splitlines(), ['test '+s for s in expected])
