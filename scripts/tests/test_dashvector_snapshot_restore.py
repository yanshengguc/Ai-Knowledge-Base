"""Snapshot restoration regressions; only HTTP boundaries are replaced."""
import copy
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from unittest.mock import patch

SCRIPT = Path(__file__).resolve().parents[1] / 'dashvector-snapshot-restore.py'
SOURCE = 'vrs-cn-old.dashvector.cn-shenzhen.aliyuncs.com'
TARGET = 'vrs-cn-new.dashvector.cn-shenzhen.aliyuncs.com'


def vec(number):
    return [number] * 1024


class Reply:
    status_code = 200

    def __init__(self, output):
        self.output = output

    def json(self):
        return {'code': 0, 'output': self.output}


class EmptyDocsReply:
    status_code = 200

    def json(self):
        # Observed REST response when none of the requested IDs exists.
        return {'code': 0, 'message': 'Success', 'request_id': 'fixture'}


class SnapshotRestoreTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.directory = Path(self.tmp.name)
        self.checkpoint = self.directory / 'checkpoint.json'
        self.manifest = {'endpoint': SOURCE, 'exported_at': '2026-10-11T06:29:09Z',
                         'write_window': 'application-stopped', 'files': {},
                         'mysql': {'users': 2, 'files': 1, 'chunks': 2}, 'collections': {}}
        self.manifest['freeze_checks'] = [
            {'unit': 'aikb', 'state': 'inactive', 'checked_at': '2026-10-11T06:29:08Z'},
            {'unit': 'aikb', 'state': 'inactive', 'checked_at': '2026-10-11T06:29:10Z'}]
        self.chunks = [{'id': 1, 'file_id': 7, 'content': 'chapter one'},
                       {'id': 2, 'file_id': 7, 'content': 'corrected chapter two'}]
        self.chunk_vectors = [{'id': '1', 'vector': vec(.1),
                               'fields': {'file_id': 7, 'content': 'chapter one'}},
                              {'id': '2', 'vector': vec(.2),
                               'fields': {'file_id': 7, 'content': 'outdated text'}}]
        self.memories = [{'id': '33_1', 'vector': vec(.3),
                          'fields': {'user_id': 33, 'content': 'active memory', 'created_at': 1}},
                         {'id': '99_1', 'vector': vec(.4),
                          'fields': {'user_id': 99, 'content': 'orphan memory', 'created_at': 1}}]
        for name in ('knowledge_chunk_vector', 'long_term_memory'):
            self.manifest['collections'][name] = {
                'meta': {'name': name, 'dimension': 1024, 'dtype': 'FLOAT', 'metric': 'cosine',
                         'status': 'SERVING', 'partitions': {'default': 'SERVING'}, 'fields_schema': {},
                         'vectors_schema': {'proxima_vector': {'quantize_type': ''}}},
                'stats_before': {'total_doc_count': 2}, 'stats_after': {'total_doc_count': 2},
                'exported_count': 2}
        self.save_sources()
        self.provider_calls = []
        self.stored = {'knowledge_chunk_vector': {}, 'long_term_memory': {}}
        self.fail_upsert_once = False
        self.embedding_requests = []
        self.addCleanup(patch.stopall)

    def save_sources(self):
        snapshot = {'exported_at': self.manifest['exported_at'], 'users': [{'id': 33}, {'id': 34}],
                    'files': [{'id': 7, 'user_id': 33, 'knowledge_id': 1, 'status': 1}], 'chunks': self.chunks}
        sources = {'mysql-source.json': snapshot,
                   'knowledge_chunk_vector.json': {'endpoint': SOURCE, 'code': 0, 'count': len(self.chunk_vectors),
                                                   'exported_at': self.manifest['exported_at'], 'docs': self.chunk_vectors},
                   'long_term_memory.json': {'endpoint': SOURCE, 'code': 0, 'count': len(self.memories),
                                            'exported_at': self.manifest['exported_at'], 'docs': self.memories}}
        for name, value in sources.items():
            raw = json.dumps(value, allow_nan=False).encode('utf-8')
            (self.directory / name).write_bytes(raw)
            self.manifest['files'][name] = {'bytes': len(raw), 'sha256': hashlib.sha256(raw).hexdigest()}
        self.save_manifest()
        self.trusted_manifest_hash = hashlib.sha256((self.directory / 'manifest.json').read_bytes()).hexdigest()

    def save_manifest(self):
        (self.directory / 'manifest.json').write_text(json.dumps(self.manifest), encoding='utf-8')

    def module(self):
        self.assertTrue(SCRIPT.exists(), 'snapshot restore command is missing')
        spec = importlib.util.spec_from_file_location('snapshot_restore', SCRIPT)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        patch.object(module.migrate.requests, 'get', side_effect=AssertionError('unexpected HTTP GET')).start()
        patch.object(module.migrate.requests, 'post', side_effect=AssertionError('unexpected HTTP POST')).start()
        return module

    def args(self, dry=False, target=TARGET):
        result = ['--snapshot-dir', str(self.directory), '--endpoint', target,
                  '--approved-user-ids', '33,34', '--approved-memory-count', '1',
                  '--expected-manifest-sha256', self.trusted_manifest_hash,
                  '--checkpoint', str(self.checkpoint)]
        return result + (['--dry-run'] if dry else [])

    def invoke(self, module, args=None):
        with patch.dict(module.os.environ, {'DASHVECTOR_API_KEY': 'test-key', 'DASHSCOPE_API_KEY': 'test-embed'}), \
             redirect_stdout(io.StringIO()):
            return module.main(self.args() if args is None else args)

    def fake_http(self, module):
        def get(url, **kwargs):
            self.provider_calls.append(('GET', url))
            self.assertTrue(url.startswith('https://' + TARGET + '/v1/collections'))
            suffix = url.split('/v1/collections', 1)[1]
            if not suffix:
                return Reply(list(self.stored))
            name = suffix.split('/')[1]
            if suffix.endswith('/stats'):
                return Reply({'total_doc_count': len(self.stored[name])})
            if suffix.endswith('/docs'):
                ids = kwargs['params']['ids'].split(',')
                return Reply({identifier: self.stored[name].get(identifier) for identifier in ids})
            return Reply(copy.deepcopy(self.manifest['collections'][name]['meta']))

        def post(url, **kwargs):
            self.provider_calls.append(('POST', url))
            if url == module.migrate.DASHSCOPE_EMBED_URL:
                texts = kwargs['json']['input']['texts']
                self.embedding_requests.extend(texts)
                return Reply({'embeddings': [{'text_index': i, 'embedding': vec(.9)} for i in range(len(texts))]})
            self.assertTrue(url.startswith('https://' + TARGET + '/v1/collections/'))
            self.assertTrue(url.endswith('/docs/upsert'))
            name = url.split('/v1/collections/')[1].split('/')[0]
            docs = kwargs['json']['docs']
            for doc in docs:
                self.stored[name][doc['id']] = copy.deepcopy(doc)
            if self.fail_upsert_once:
                self.fail_upsert_once = False
                raise module.migrate.requests.Timeout('unknown write result')
            return Reply([{'id': doc['id'], 'code': 0} for doc in docs])
        patch.object(module.migrate.requests, 'get', side_effect=get).start()
        patch.object(module.migrate.requests, 'post', side_effect=post).start()

    def test_offline_plan_reuses_vectors_and_excludes_orphan_memory(self):
        module = self.module()
        summary = self.invoke(module, self.args(dry=True))
        self.assertEqual({'chunks': 2, 'chunk_vectors_reused': 1, 'chunks_to_embed': 1,
                          'memories_restored': 1, 'memories_preserved_only': 1}, summary)
        self.assertFalse(self.checkpoint.exists())

    def test_old_or_non_provider_endpoint_is_rejected_before_any_request(self):
        module = self.module()
        for endpoint in (SOURCE, 'example.com', TARGET + '/other', TARGET.upper()):
            with self.subTest(endpoint=endpoint), self.assertRaises(ValueError):
                self.invoke(module, self.args(target=endpoint))

    def test_live_preparation_cannot_be_used_for_actual_restore(self):
        module = self.module()
        self.manifest['write_window'] = 'live-preparation-only'
        self.save_manifest()
        with self.assertRaises(ValueError):
            self.invoke(module)

    def test_tampered_snapshot_is_rejected_before_any_request(self):
        module = self.module()
        with (self.directory / 'mysql-source.json').open('ab') as handle:
            handle.write(b' ')
        with self.assertRaises(ValueError):
            self.invoke(module)

    def test_relabeling_live_snapshot_without_freeze_checks_cannot_allow_restore(self):
        module = self.module()
        self.fake_http(module)
        del self.manifest['freeze_checks']
        self.save_manifest()
        with self.assertRaises(ValueError):
            self.invoke(module)
        self.assertEqual([], self.provider_calls)

    def test_edited_final_marker_cannot_bypass_independently_recorded_manifest_hash(self):
        module = self.module()
        self.fake_http(module)
        self.manifest['freeze_checks'][0]['checked_at'] = '2026-10-11T06:29:07Z'
        self.save_manifest()
        with self.assertRaises(ValueError):
            self.invoke(module)
        self.assertEqual([], self.provider_calls)

    def test_checkpoint_cannot_write_private_vectors_inside_git_workspace(self):
        module = self.module()
        self.fake_http(module)
        args = self.args()
        unsafe = SCRIPT.parent / ('test-checkpoint-' + self.directory.name + '.json')
        self.addCleanup(unsafe.unlink, missing_ok=True)
        args[args.index('--checkpoint') + 1] = str(unsafe)
        with self.assertRaises(ValueError):
            self.invoke(module, args)
        self.assertEqual([], self.provider_calls)

    def test_independent_stats_must_match_exported_unique_ids(self):
        module = self.module()
        self.manifest['collections']['long_term_memory']['stats_before']['total_doc_count'] = 3
        self.save_manifest()
        with self.assertRaises(ValueError):
            self.invoke(module)

    def test_changed_account_or_memory_selection_requires_new_approval(self):
        module = self.module()
        for option, value in (('--approved-user-ids', '33'), ('--approved-memory-count', '2')):
            args = self.args()
            args[args.index(option) + 1] = value
            with self.subTest(option=option), self.assertRaises(ValueError):
                self.invoke(module, args)

    def test_invalid_source_vector_cannot_be_silently_replayed(self):
        module = self.module()
        self.chunk_vectors[0]['vector'] = [True] * 1024
        self.save_sources()
        with self.assertRaises(ValueError):
            self.invoke(module)

    def test_restore_embeds_only_changed_text_and_preserves_ids_and_vectors(self):
        module = self.module()
        self.fake_http(module)
        self.invoke(module)
        self.assertEqual(['corrected chapter two'], self.embedding_requests)
        self.assertEqual({'1', '2'}, set(self.stored['knowledge_chunk_vector']))
        self.assertEqual(vec(.1), self.stored['knowledge_chunk_vector']['1']['vector'])
        self.assertEqual(vec(.9), self.stored['knowledge_chunk_vector']['2']['vector'])
        self.assertEqual('corrected chapter two', self.stored['knowledge_chunk_vector']['2']['fields']['content'])
        self.assertEqual({'33_1'}, set(self.stored['long_term_memory']))
        self.assertEqual(vec(.3), self.stored['long_term_memory']['33_1']['vector'])

    def test_unknown_write_result_resumes_from_readback_without_reembedding(self):
        module = self.module()
        self.fake_http(module)
        self.fail_upsert_once = True
        with self.assertRaises(module.migrate.requests.Timeout):
            self.invoke(module)
        self.assertTrue(self.checkpoint.exists())
        self.provider_calls.clear()
        self.invoke(module)
        self.assertEqual(['corrected chapter two'], self.embedding_requests)
        self.assertEqual('GET', self.provider_calls[0][0])
        self.assertEqual(2, len(self.stored['knowledge_chunk_vector']))
        self.assertEqual(1, len(self.stored['long_term_memory']))

    def test_resume_checkpoint_cannot_be_reused_for_changed_source(self):
        module = self.module()
        self.fake_http(module)
        self.invoke(module)
        self.chunks[1]['content'] = 'changed again'
        self.save_sources()
        self.provider_calls.clear()
        with self.assertRaises(ValueError):
            self.invoke(module)
        self.assertEqual([], self.provider_calls)
        self.assertEqual(['corrected chapter two'], self.embedding_requests)

    def test_extra_target_ids_block_before_embedding_or_writes(self):
        module = self.module()
        self.fake_http(module)
        self.stored['long_term_memory']['unexpected'] = copy.deepcopy(self.memories[1])
        with self.assertRaises(RuntimeError):
            self.invoke(module)
        self.assertEqual([], self.embedding_requests)
        self.assertFalse(any(method == 'POST' for method, _ in self.provider_calls))

    def test_mismatched_target_vector_is_repaired_instead_of_skipped(self):
        module = self.module()
        self.fake_http(module)
        self.stored['knowledge_chunk_vector']['1'] = copy.deepcopy(self.chunk_vectors[0])
        self.stored['knowledge_chunk_vector']['1']['vector'] = vec(.8)
        self.invoke(module)
        self.assertEqual(vec(.1), self.stored['knowledge_chunk_vector']['1']['vector'])

    def test_successful_empty_docs_response_does_not_block_new_target_restore(self):
        module = self.module()
        self.fake_http(module)
        original = module.migrate.requests.get.side_effect

        def get(url, **kwargs):
            reply = original(url, **kwargs)
            if url.endswith('/docs') and all(value is None for value in reply.output.values()):
                return EmptyDocsReply()
            return reply

        patch.object(module.migrate.requests, 'get', side_effect=get).start()
        self.invoke(module)
        self.assertEqual({'1', '2'}, set(self.stored['knowledge_chunk_vector']))
        self.assertEqual({'33_1'}, set(self.stored['long_term_memory']))
        self.assertEqual(['corrected chapter two'], self.embedding_requests)

    def test_empty_docs_response_cannot_hide_extra_target_ids(self):
        module = self.module()
        self.fake_http(module)
        self.stored['knowledge_chunk_vector']['unexpected'] = copy.deepcopy(self.chunk_vectors[0])
        original = module.migrate.requests.get.side_effect

        def get(url, **kwargs):
            return EmptyDocsReply() if url.endswith('/docs') else original(url, **kwargs)

        patch.object(module.migrate.requests, 'get', side_effect=get).start()
        with self.assertRaisesRegex(RuntimeError, 'extra IDs'):
            self.invoke(module)
        self.assertEqual([], self.embedding_requests)
        self.assertFalse(any(method == 'POST' for method, _ in self.provider_calls))

    def test_missing_output_for_collection_metadata_is_rejected(self):
        module = self.module()
        patch.object(module.migrate.requests, 'get', return_value=EmptyDocsReply()).start()
        with self.assertRaisesRegex(RuntimeError, 'output'):
            module.api_get(TARGET, 'test-key', '/knowledge_chunk_vector/stats')

    def test_vector_readback_accepts_observed_six_decimal_serialization(self):
        module = self.module()
        expected = copy.deepcopy(self.chunk_vectors[0])
        expected['vector'] = [0.123456789, -0.123456789, 0.01000049] + [0.0] * 1021
        actual = copy.deepcopy(expected)
        actual['vector'] = [round(value, 6) for value in expected['vector']]
        self.assertTrue(module.docs_match(actual, expected))

    def test_vector_serialization_tolerance_still_rejects_larger_drift(self):
        module = self.module()
        expected = copy.deepcopy(self.chunk_vectors[0])
        expected['vector'] = [0.01] * 1024
        actual = copy.deepcopy(expected)
        actual['vector'][0] += 0.000001
        self.assertFalse(module.docs_match(actual, expected))


if __name__ == '__main__':
    unittest.main()
