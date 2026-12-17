import sys
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'integrations/server'))
import deploy_api
import presence_route as route


class RouteTests(unittest.TestCase):
    def test_only_presence_changes(self):
        original = 'location /other { proxy_pass http://127.0.0.1:18788; }\n' + route.location('python') + '\n'
        staged = route.render(original, 'handoff')
        self.assertEqual(staged.count(':18791;'), 1)
        self.assertEqual(staged.replace(':18791;', ':18788;'), original)
        self.assertEqual(route.render(staged, 'python'), original)
        route.check_deploy(original)

    def test_ambiguous_or_changed_route(self):
        block = route.location('python')
        for raw in ['', block + '\n' + block, block.replace('4k;', '8k;'),
                    block.replace('18788', '18790'), '# ' + block]:
            with self.assertRaises(ValueError):
                route.render(raw, 'handoff')

    def test_no_writes_before_deploy_guard(self):
        with patch.object(deploy_api, 'remote', return_value=route.location('handoff')) as remote:
            with self.assertRaisesRegex(RuntimeError, 'handoff active'):
                deploy_api.main()
            remote.assert_called_once()
            self.assertIn('then cat', remote.call_args.args[1])
