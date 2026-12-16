import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / 'builds/proskurnin-preview-v1/app'


class ReleaseNotesTest(unittest.TestCase):
    def test_history_matches_releases(self):
        manifest = ET.parse(APP / 'AndroidManifest.xml').getroot()
        current = manifest.get('{http://schemas.android.com/apk/res/android}versionName')
        source = (APP / 'src/local/proskurnin/preview/ReleaseNotes.java').read_text()
        rows = re.findall(r'\{"([\d.]+)", "([^"]+)"\}', source)
        versions = [v for v, _ in rows]
        self.assertEqual(current, versions[0])
        self.assertEqual(versions, sorted(set(versions), reverse=True,
                                         key=lambda v: tuple(map(int, v.split('.')))))
        headings = re.findall(r'^## (.+)$', (ROOT / 'CHANGELOG.md').read_text(), re.M)
        published = [match[1] for h in headings
                     if (match := re.search(r'(?:^| — )(1\.\d+(?:\.\d+)?)(?= |/code)', h))]
        self.assertEqual(published, versions)
        for version, text in rows:
            self.assertLessEqual(len(text), 160, version)
            self.assertNotRegex(text, r'https?://|\b(?:\d{1,3}\.){3}\d{1,3}\b|/private/')
