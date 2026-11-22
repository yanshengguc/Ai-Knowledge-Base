#!/usr/bin/env python3
"""Restore audited private snapshots, reusing vectors and checkpointing new embeddings.

Keys are read only from DASHVECTOR_API_KEY / DASHSCOPE_API_KEY. --dry-run is
fully offline and accepts preparatory snapshots. Actual restore requires an
application-stopped snapshot produced during the final write freeze. This tool
does not stop services, delete collections, change production config or prove
semantic recall. Keep snapshot and checkpoint outside the repository.
"""
import argparse
import datetime
import hashlib
import importlib.util
import json
import math
import os
from pathlib import Path
import re
import sys
import tempfile

_spec = importlib.util.spec_from_file_location('dashvector_migrate', Path(__file__).with_name('dashvector-migrate.py'))
migrate = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(migrate)
COLLECTIONS = (migrate.CHUNK_COLLECTION, migrate.MEMORY_COLLECTION)
SOURCE_FILES = ('mysql-source.json', 'knowledge_chunk_vector.json', 'long_term_memory.json')
HOST_PATTERN = r'vrs-[a-z0-9-]+\.dashvector\.cn-shenzhen\.aliyuncs\.com'


def digest(raw):
    return hashlib.sha256(raw).hexdigest()


def read_json(path):
    try:
        return json.loads(path.read_text(encoding='utf-8'))
    except (ValueError, UnicodeError):
        raise ValueError('Invalid private JSON file') from None


def valid_vector(value):
    return (isinstance(value, list) and len(value) == migrate.EMBED_DIM and
            all(type(item) in (int, float) and math.isfinite(item) for item in value))


def count_value(value):
    if type(value) is int and value >= 0:
        return value
    if isinstance(value, str) and re.fullmatch(r'[0-9]+', value):
        return int(value)
    raise ValueError('Missing or invalid independent document count')


def validate_meta(meta, name):
    if (not isinstance(meta, dict) or meta.get('name') != name or
            type(meta.get('dimension')) is not int or meta['dimension'] != 1024 or
            meta.get('dtype') != 'FLOAT' or meta.get('metric') != 'cosine' or
            meta.get('status') != 'SERVING' or meta.get('partitions') != {'default': 'SERVING'} or
            meta.get('fields_schema') != {} or
            not isinstance(meta.get('vectors_schema'), dict) or
            not isinstance(meta['vectors_schema'].get('proxima_vector'), dict) or
            meta['vectors_schema']['proxima_vector'].get('quantize_type') != ''):
        raise ValueError('Collection schema/status/quantization differs from audited source')


def load_plan(directory, approved_users, approved_memory_count):
    manifest = read_json(directory / 'manifest.json')
    if (not isinstance(manifest, dict) or not re.fullmatch(HOST_PATTERN, manifest.get('endpoint', '')) or
            not isinstance(manifest.get('exported_at'), str) or not isinstance(manifest.get('files'), dict)):
        raise ValueError('Invalid source manifest')
    source = {}
    for name in SOURCE_FILES:
        meta = manifest['files'].get(name, {})
        raw = (directory / name).read_bytes()
        if (type(meta.get('bytes')) is not int or meta['bytes'] != len(raw) or
                meta.get('sha256') != digest(raw)):
            raise ValueError('Source size/checksum mismatch; no writes allowed')
        source[name] = read_json(directory / name)
        if source[name].get('exported_at') != manifest['exported_at']:
            raise ValueError('Mixed source snapshot timestamps')
    sql = source['mysql-source.json']
    chunks = migrate.validate_chunks(sql['chunks'])
    users = sql['users']
    files = sql['files']
    if (not isinstance(users, list) or any(type(row.get('id')) is not int or row['id'] <= 0 for row in users) or
            len({row['id'] for row in users}) != len(users)):
        raise ValueError('Invalid or duplicate source user IDs')
    user_ids = {row['id'] for row in users}
    if set(approved_users) != user_ids or len(set(approved_users)) != len(approved_users):
        raise ValueError('Current user inventory differs from approved selection')
    file_map = {row['id']: row for row in files}
    if (len(file_map) != len(files) or any(type(row['id']) is not int or row['id'] <= 0 or
            type(row['user_id']) is not int or row['user_id'] not in user_ids for row in files) or
            any(row['file_id'] not in file_map for row in chunks)):
        raise ValueError('Duplicate/orphan SQL file or chunk relationship')
    for key, actual in (('users', len(users)), ('files', len(files)), ('chunks', len(chunks))):
        if type(manifest['mysql'].get(key)) is not int or manifest['mysql'][key] != actual:
            raise ValueError('SQL inventory differs from manifest')
    docs = {}
    for name in COLLECTIONS:
        backup = source[name + '.json']
        if (backup.get('endpoint') != manifest['endpoint'] or type(backup.get('code')) is not int or
                backup['code'] != 0 or not isinstance(backup.get('docs'), list) or
                type(backup.get('count')) is not int or backup['count'] != len(backup['docs'])):
            raise ValueError('Invalid or incomplete vector export')
        rows = backup['docs']
        if any(not isinstance(row, dict) or not isinstance(row.get('id'), str) or not row['id'] or
               ',' in row['id'] or row['id'] != row['id'].strip() or not isinstance(row.get('fields'), dict) or
               not valid_vector(row.get('vector')) for row in rows):
            raise ValueError('Invalid source document ID/fields/vector')
        if len({row['id'] for row in rows}) != len(rows):
            raise ValueError('Duplicate vector source IDs')
        info = manifest['collections'][name]
        validate_meta(info['meta'], name)
        if (info.get('exported_count') != len(rows) or
                any(count_value(info[phase].get('total_doc_count')) != len(rows)
                    for phase in ('stats_before', 'stats_after'))):
            raise ValueError('Independent stats differ from exported unique IDs')
        docs[name] = {row['id']: row for row in rows}
    memories = migrate.load_memories(directory / 'long_term_memory.json')
    selected = [row for row in memories if row['fields']['user_id'] in user_ids]
    if type(approved_memory_count) is not int or len(selected) != approved_memory_count:
        raise ValueError('Current memory selection differs from approved count')
    expected_ids = {str(row['id']) for row in chunks}
    old_chunks = docs[migrate.CHUNK_COLLECTION]
    if set(old_chunks) - expected_ids:
        raise ValueError('Source vector inventory contains unknown SQL IDs')
    planned = []
    reused = 0
    for row in chunks:
        identifier = str(row['id'])
        fields = {'file_id': row['file_id'], 'content': row['content']}
        old = old_chunks.get(identifier)
        vector = None
        if old is not None and fields_match(old, {'fields': fields}):
            vector = old['vector']
            reused += 1
        planned.append({'id': identifier, 'fields': fields, 'vector': vector})
    return {'source_endpoint': manifest['endpoint'], 'fingerprint': digest((directory / 'manifest.json').read_bytes()),
            'write_window': manifest.get('write_window'), 'chunks': planned,
            'memories': [{'id': row['id'], 'fields': {key: row['fields'][key] for key in ('user_id', 'content', 'created_at')},
                          'vector': row['vector']} for row in selected],
            'summary': {'chunks': len(chunks), 'chunk_vectors_reused': reused, 'chunks_to_embed': len(chunks) - reused,
                        'memories_restored': len(selected), 'memories_preserved_only': len(memories) - len(selected)}}


def fields_match(actual, expected):
    fields = actual.get('fields')
    return (isinstance(fields, dict) and fields == expected['fields'] and
            all(type(fields[key]) is type(value) for key, value in expected['fields'].items()))


def docs_match(actual, expected):
    return (isinstance(actual, dict) and actual.get('id') == expected['id'] and fields_match(actual, expected) and
            valid_vector(actual.get('vector')) and valid_vector(expected.get('vector')) and
            # REST readback rounds regenerated values to six decimal places.
            all(math.isclose(a, b, rel_tol=1e-6, abs_tol=5.1e-7) for a, b in zip(actual['vector'], expected['vector'])))


def checkpoint_state(path, plan, endpoint):
    state = {'format': 1, 'source_fingerprint': plan['fingerprint'], 'endpoint': endpoint,
             'model': migrate.EMBED_MODEL, 'dimension': 1024, 'embeddings': {}}
    if not path.exists():
        return state
    saved = read_json(path)
    if not isinstance(saved, dict) or any(saved.get(key) != value for key, value in state.items() if key != 'embeddings'):
        raise ValueError('Checkpoint belongs to another snapshot/target/model')
    pending = {row['id']: row for row in plan['chunks'] if row['vector'] is None}
    if not isinstance(saved.get('embeddings'), dict) or set(saved['embeddings']) - set(pending):
        raise ValueError('Invalid checkpoint inventory')
    for identifier, item in saved['embeddings'].items():
        if (not isinstance(item, dict) or not valid_vector(item.get('vector')) or
                item.get('content_sha256') != digest(pending[identifier]['fields']['content'].encode('utf-8'))):
            raise ValueError('Checkpoint embedding differs from source text')
    return saved


def save_checkpoint(path, state):
    # Unique 0600 temp file + atomic replacement keeps a previous complete batch intact.
    path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(mode='w', encoding='utf-8', dir=path.parent,
                                     prefix=path.name + '.', suffix='.tmp', delete=False) as handle:
        temporary = Path(handle.name)
        try:
            os.chmod(temporary, 0o600)
            json.dump(state, handle, allow_nan=False)
            handle.flush()
            os.fsync(handle.fileno())
        except BaseException:
            handle.close()
            temporary.unlink(missing_ok=True)
            raise
    try:
        os.replace(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)


def api_get(endpoint, key, suffix='', params=None):
    data = migrate.response_json(migrate.requests.get('https://' + endpoint + '/v1/collections' + suffix,
                                headers=migrate.dv_headers(key), params=params, timeout=60), 'target-read')
    migrate.require_dv_success(data, 'target-read')
    if 'output' not in data:
        # DashVector omits output when none of the requested document IDs exists.
        # read_target still compares independent stats with every recovered ID.
        if suffix.endswith('/docs') and isinstance(params, dict) and params.get('ids'):
            return {}
        raise RuntimeError('Target metadata response is missing output')
    return data['output']


def read_target(endpoint, key, name, expected):
    total = count_value(api_get(endpoint, key, '/' + name + '/stats').get('total_doc_count'))
    found = {}
    for offset in range(0, len(expected), migrate.UPSERT_SUB_BATCH):
        identifiers = [row['id'] for row in expected[offset:offset + migrate.UPSERT_SUB_BATCH]]
        result = api_get(endpoint, key, '/' + name + '/docs', {'ids': ','.join(identifiers)})
        if not isinstance(result, dict) or set(result) - set(identifiers):
            raise RuntimeError('Unexpected target get-docs response')
        for identifier, doc in result.items():
            if doc is not None:
                if not isinstance(doc, dict) or doc.get('id') != identifier:
                    raise RuntimeError('Invalid target document readback')
                found[identifier] = doc
    if total != len(found):
        raise RuntimeError('Target has extra IDs or changed during readback; no automatic deletion')
    return found


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--snapshot-dir', type=Path, required=True)
    parser.add_argument('--endpoint', required=True, help='Confirmed new Shenzhen DashVector hostname, no protocol')
    parser.add_argument('--approved-user-ids', required=True, help='Exact comma-separated current account IDs approved for restore')
    parser.add_argument('--approved-memory-count', required=True, type=int)
    parser.add_argument('--expected-manifest-sha256', help='Manifest SHA256 recorded through trusted SSH export output')
    parser.add_argument('--checkpoint', type=Path, required=True, help='Private checkpoint outside Git; reuse on retry')
    parser.add_argument('--dry-run', action='store_true', help='Offline snapshot audit and reuse plan only')
    args = parser.parse_args(argv)
    if not re.fullmatch(HOST_PATTERN, args.endpoint):
        raise ValueError('Target must be the confirmed Shenzhen DashVector hostname')
    if not re.fullmatch(r'[1-9][0-9]*(?:,[1-9][0-9]*)*', args.approved_user_ids):
        raise ValueError('Invalid approved account ID list')
    if args.expected_manifest_sha256 is None and not args.dry_run:
        raise ValueError('Actual restore needs the manifest hash independently recorded from trusted SSH export')
    if args.expected_manifest_sha256 is not None and (
            not re.fullmatch(r'[0-9a-f]{64}', args.expected_manifest_sha256) or
            digest((args.snapshot_dir / 'manifest.json').read_bytes()) != args.expected_manifest_sha256):
        raise ValueError('Manifest differs from the independently recorded export hash')
    plan = load_plan(args.snapshot_dir, [int(item) for item in args.approved_user_ids.split(',')], args.approved_memory_count)
    if args.endpoint == plan['source_endpoint']:
        raise ValueError('Target must differ from the source endpoint')
    print(json.dumps(plan['summary']))
    if args.dry_run:
        print('[dry-run] Offline only; no provider calls, writes, or checkpoint changes')
        return plan['summary']
    if plan['write_window'] != 'application-stopped':
        raise ValueError('Actual restore requires the final application-stopped snapshot')
    manifest = read_json(args.snapshot_dir / 'manifest.json')
    checks = manifest.get('freeze_checks')
    if (not isinstance(checks, list) or len(checks) != 2 or
            any(not isinstance(check, dict) or check.get('unit') != 'aikb' or
                check.get('state') != 'inactive' or not isinstance(check.get('checked_at'), str) for check in checks)):
        raise ValueError('Final snapshot needs both exporter freeze checks')
    try:
        before, after = [datetime.datetime.fromisoformat(check['checked_at'].replace('Z', '+00:00')) for check in checks]
        started = datetime.datetime.fromisoformat(manifest['exported_at'].replace('Z', '+00:00'))
        valid_window = before.tzinfo is not None and after.tzinfo is not None and before <= started <= after
    except (ValueError, TypeError):
        valid_window = False
    if not valid_window:
        raise ValueError('Invalid final snapshot freeze window')
    if args.checkpoint.resolve().is_relative_to(Path(__file__).resolve().parents[1]):
        raise ValueError('Private checkpoint must be outside the repository')
    if args.checkpoint.resolve() in {args.snapshot_dir.resolve() / name for name in (*SOURCE_FILES, 'manifest.json')}:
        raise ValueError('Checkpoint cannot overwrite source snapshot files')
    state = checkpoint_state(args.checkpoint, plan, args.endpoint)
    api_key = os.getenv('DASHVECTOR_API_KEY')
    if not api_key:
        raise ValueError('DASHVECTOR_API_KEY is required')
    remaining = [row for row in plan['chunks'] if row['vector'] is None and row['id'] not in state['embeddings']]
    if remaining and not os.getenv('DASHSCOPE_API_KEY'):
        raise ValueError('DASHSCOPE_API_KEY is required for changed/missing chunks')
    # Read both collections before any embedding or write, including on retry.
    names = api_get(args.endpoint, api_key)
    if not isinstance(names, list) or any(not isinstance(name, str) for name in names):
        raise RuntimeError('Invalid target collection list')
    expected = {migrate.CHUNK_COLLECTION: plan['chunks'], migrate.MEMORY_COLLECTION: plan['memories']}
    existing = {}
    for name in COLLECTIONS:
        if name in names:
            validate_meta(api_get(args.endpoint, api_key, '/' + name), name)
            existing[name] = read_target(args.endpoint, api_key, name, expected[name])
        else:
            existing[name] = {}
    for name in COLLECTIONS:
        migrate.dv_create_collection(args.endpoint, api_key, name, 1024)
        validate_meta(api_get(args.endpoint, api_key, '/' + name), name)
    for offset in range(0, len(remaining), migrate.MAX_EMBED_BATCH):
        batch = remaining[offset:offset + migrate.MAX_EMBED_BATCH]
        vectors = migrate.embed_texts(os.environ['DASHSCOPE_API_KEY'], [row['fields']['content'] for row in batch])
        for row, vector in zip(batch, vectors):
            state['embeddings'][row['id']] = {'content_sha256': digest(row['fields']['content'].encode('utf-8')), 'vector': vector}
        save_checkpoint(args.checkpoint, state)
        print('[embedding] Cached %d regenerated vectors before upsert' % len(state['embeddings']))
    for row in plan['chunks']:
        if row['vector'] is None:
            row['vector'] = state['embeddings'][row['id']]['vector']
    for name in COLLECTIONS:
        writes = [row for row in expected[name] if not docs_match(existing[name].get(row['id']), row)]
        migrate.write_docs(args.endpoint, api_key, name, writes, False, 'snapshot')
    for name in COLLECTIONS:
        migrate.verify_collection(args.endpoint, api_key, name, expected[name])
        retrieved = read_target(args.endpoint, api_key, name, expected[name])
        if len(retrieved) != len(expected[name]) or any(not docs_match(retrieved.get(row['id']), row) for row in expected[name]):
            raise RuntimeError('Target vectors/fields differ from snapshot restoration plan')
    print('[restore] Counts, IDs, fields and vectors verified; recall/isolation/cutover still require acceptance')
    return plan['summary']


if __name__ == '__main__':
    try:
        main()
    except Exception as error:
        # Never expose user text, keys, paths embedded in provider errors or response bodies.
        detail = str(error) if type(error) in (ValueError, RuntimeError) else type(error).__name__
        print('[failure] %s; do not switch production config' % detail, file=sys.stderr)
        sys.exit(1)
