"""Final snapshot freeze guard; never invoke systemctl or access production files."""
import importlib.util
import io
import json
from pathlib import Path
import tempfile
from types import SimpleNamespace
import unittest
from contextlib import redirect_stdout
from unittest.mock import patch

SCRIPT = Path(__file__).resolve().parents[1] / 'dashvector-source-backup.py'


class SourceBackupTests(unittest.TestCase):
    def module(self):
        self.assertTrue(SCRIPT.exists(), 'source backup command with freeze guard is missing')
        spec = importlib.util.spec_from_file_location('source_backup', SCRIPT)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        return module

    def test_active_failed_unknown_or_transitioning_application_cannot_mark_final_snapshot(self):
        module = self.module()
        for state, code in (('active', 0), ('activating', 1), ('failed', 3), ('unknown', 4), ('inactive', 0)):
            with self.subTest(state=state, code=code), \
                 patch.object(module.subprocess, 'run', return_value=SimpleNamespace(stdout=state + '\n', returncode=code)), \
                 self.assertRaises(RuntimeError):
                module.verify_application_stopped()

    def test_confirmed_inactive_application_records_only_project_unit(self):
        module = self.module()
        calls = []

        def run(command, **kwargs):
            calls.append(command)
            if command == ['systemctl', 'is-active', 'aikb']:
                return SimpleNamespace(stdout='inactive\n', returncode=3)
            return SimpleNamespace(returncode=0, stdout='LoadState=loaded\nActiveState=inactive\nSubState=dead\n'
                                   'ExecMainStartTimestampMonotonic=1\nInactiveEnterTimestampMonotonic=2\nInvocationID=\n')
        with patch.object(module.subprocess, 'run', side_effect=run):
            proof = module.verify_application_stopped()
        self.assertEqual([['systemctl', 'is-active', 'aikb'],
                          ['systemctl', 'show', 'aikb', '--no-pager',
                           '--property=LoadState,ActiveState,SubState,ExecMainStartTimestampMonotonic,InactiveEnterTimestampMonotonic,InvocationID']], calls)
        self.assertEqual('inactive', proof['state'])
        self.assertEqual('aikb', proof['unit'])
        self.assertIn('checked_at', proof)

    def test_final_export_refuses_active_service_before_reading_credentials(self):
        module = self.module()
        with patch.object(module.subprocess, 'run', return_value=SimpleNamespace(stdout='active\n', returncode=0)), \
             patch.object(module.Path, 'read_text', side_effect=AssertionError('credentials must not be read')), \
             self.assertRaises(RuntimeError):
            module.main(['--final-snapshot'])

    def export_fixture(self, module, root, final_state='inactive', chunk_stats_after=1, generation_changed=False):
        env_file = root / 'aikb.env'
        env_file.write_text('DASHVECTOR_ENDPOINT=vrs-cn-test.dashvector.cn-shenzhen.aliyuncs.com\n'
                            'DASHVECTOR_API_KEY=test-only\nDB_PASSWORD=test-only\n', encoding='utf-8')
        states = iter(['inactive', final_state])
        generations = iter(['1', '2' if generation_changed else '1'])
        chunk_stats_calls = []

        def paths(value):
            return env_file if value == '/etc/aikb/aikb.env' else root / 'backups'

        def run(command, **kwargs):
            if command == ['systemctl', 'is-active', 'aikb']:
                state = next(states)
                return SimpleNamespace(stdout=state + '\n', returncode=3 if state == 'inactive' else 0)
            if command[:3] == ['systemctl', 'show', 'aikb']:
                generation = next(generations)
                return SimpleNamespace(returncode=0, stdout='LoadState=loaded\nActiveState=inactive\nSubState=dead\n'
                                       'ExecMainStartTimestampMonotonic=' + generation + '\n'
                                       'InactiveEnterTimestampMonotonic=' + generation + '\nInvocationID=\n')
            self.assertEqual('mysql', command[0])
            rows = [{'kind': 'user', 'id': 33},
                    {'kind': 'file', 'id': 7, 'user_id': 33, 'knowledge_id': 1, 'status': 1},
                    {'kind': 'chunk', 'id': 1, 'file_id': 7, 'content': 'chapter'}]
            return SimpleNamespace(returncode=0, stdout='\n'.join(json.dumps(row) for row in rows))

        def urlopen(request, **kwargs):
            suffix = request.full_url.split('/v1/collections/')[1]
            if suffix.endswith('/stats'):
                count = 1
                if suffix.startswith('knowledge_chunk_vector'):
                    chunk_stats_calls.append(1)
                    if len(chunk_stats_calls) > 1:
                        count = chunk_stats_after
                output = {'total_doc_count': count}
            elif suffix.endswith('/query'):
                output = [{'id': '33_1', 'vector': [.1] * 1024,
                           'fields': {'user_id': 33, 'content': 'memory', 'created_at': 1}}]
            elif '/docs?' in suffix:
                output = {'1': {'id': '1', 'vector': [.1] * 1024,
                                'fields': {'file_id': 7, 'content': 'chapter'}}}
            else:
                output = {'name': suffix}
            return io.BytesIO(json.dumps({'code': 0, 'output': output}).encode())
        return patch.object(module, 'Path', side_effect=paths), \
            patch.object(module.subprocess, 'run', side_effect=run), \
            patch.object(module.urllib.request, 'urlopen', side_effect=urlopen)

    def test_final_manifest_records_confirmed_freeze_before_and_after_real_file_export(self):
        module = self.module()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            paths, run, http = self.export_fixture(module, root)
            with paths, run, http, redirect_stdout(io.StringIO()):
                module.main(['--final-snapshot'])
            manifest = json.loads(next((root / 'backups').glob('*/manifest.json')).read_text())
            self.assertEqual('application-stopped', manifest['write_window'])
            self.assertEqual(['inactive', 'inactive'], [row['state'] for row in manifest['freeze_checks']])
            self.assertEqual(3, len(manifest['files']))

    def test_restart_during_export_never_produces_final_manifest(self):
        module = self.module()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            paths, run, http = self.export_fixture(module, root, final_state='active')
            with paths, run, http, redirect_stdout(io.StringIO()), self.assertRaises(RuntimeError):
                module.main(['--final-snapshot'])
            self.assertEqual([], list((root / 'backups').glob('*/manifest.json')))
            self.assertEqual(3, len(list((root / 'backups').glob('*/*.json'))))

    def test_incomplete_chunk_export_retains_only_preparatory_manifest(self):
        module = self.module()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            paths, run, http = self.export_fixture(module, root, chunk_stats_after=2)
            with paths, run, http, redirect_stdout(io.StringIO()), self.assertRaises(RuntimeError):
                module.main(['--final-snapshot'])
            manifest = json.loads(next((root / 'backups').glob('*/manifest.json')).read_text())
            self.assertEqual('live-preparation-only', manifest['write_window'])
            self.assertNotIn('freeze_checks', manifest)

    def test_start_then_stop_during_export_cannot_be_marked_final(self):
        module = self.module()
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            paths, run, http = self.export_fixture(module, root, generation_changed=True)
            with paths, run, http, redirect_stdout(io.StringIO()), self.assertRaises(RuntimeError):
                module.main(['--final-snapshot'])
            self.assertEqual([], list((root / 'backups').glob('*/manifest.json')))


if __name__ == '__main__':
    unittest.main()
