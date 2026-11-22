"""Read-only production export. Private content goes to exclusive backup files."""
import argparse
import datetime
import hashlib
import json
import math
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
import urllib.parse
import urllib.request


def verify_application_stopped():
    result = subprocess.run(['systemctl', 'is-active', 'aikb'], capture_output=True, text=True, timeout=15)
    if result.returncode != 3 or result.stdout.strip() != 'inactive':
        raise RuntimeError('Final snapshot requires the aikb application to be confirmed inactive')
    details = subprocess.run(['systemctl', 'show', 'aikb', '--no-pager',
        '--property=LoadState,ActiveState,SubState,ExecMainStartTimestampMonotonic,InactiveEnterTimestampMonotonic,InvocationID'],
        capture_output=True, text=True, timeout=15)
    properties = dict(line.split('=', 1) for line in details.stdout.splitlines() if '=' in line)
    if (details.returncode != 0 or properties.get('LoadState') != 'loaded' or
            properties.get('ActiveState') != 'inactive' or properties.get('SubState') != 'dead' or
            any(not re.fullmatch(r'[0-9]+', properties.get(key, ''))
                for key in ('ExecMainStartTimestampMonotonic', 'InactiveEnterTimestampMonotonic')) or
            'InvocationID' not in properties):
        raise RuntimeError('Cannot verify the aikb service generation while inactive')
    generation = {key: properties[key] for key in
                  ('ExecMainStartTimestampMonotonic', 'InactiveEnterTimestampMonotonic', 'InvocationID')}
    return {'unit': 'aikb', 'state': 'inactive',
            'generation': generation,
            'checked_at': datetime.datetime.now(datetime.timezone.utc).isoformat()}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--final-snapshot', action='store_true',
                        help='Verify aikb is inactive before/after export; does not stop it')
    args = parser.parse_args(argv)
    freeze_before = verify_application_stopped() if args.final_snapshot else None
    os.umask(0o077)
    stamp = datetime.datetime.now(datetime.timezone.utc).strftime('%Y%m%dT%H%M%SZ')
    directory = Path('/opt/aikb/backups') / ('dashvector-' + stamp)
    directory.mkdir(parents=True, exist_ok=False)
    values = {}
    for line in Path('/etc/aikb/aikb.env').read_text().splitlines():
        if not line.strip() or line.lstrip().startswith('#'):
            continue
        key, sep, value = line.partition('=')
        if sep:
            parts = shlex.split(value, comments=False)
            values[key.strip()] = parts[0] if len(parts) == 1 else value.strip()
    endpoint = values['DASHVECTOR_ENDPOINT']
    if not re.fullmatch(r'[a-zA-Z0-9.-]+\.dashvector\.cn-shenzhen\.aliyuncs\.com', endpoint):
        raise RuntimeError('Source hostname did not match expected provider region')
    headers = {'dashvector-auth-token': values['DASHVECTOR_API_KEY'], 'Content-Type': 'application/json'}
    manifest = {'exported_at': datetime.datetime.now(datetime.timezone.utc).isoformat(),
                'endpoint': endpoint, 'write_window': 'live-preparation-only', 'files': {}, 'collections': {}}

    def save(name, data):
        path = directory / name
        raw = json.dumps(data, ensure_ascii=False, allow_nan=False).encode('utf-8')
        with path.open('xb') as handle:
            handle.write(raw)
        manifest['files'][name] = {'bytes': len(raw), 'sha256': hashlib.sha256(raw).hexdigest()}

    def api(collection, suffix='', body=None, params=None):
        url = 'https://' + endpoint + '/v1/collections/' + collection + suffix
        if params:
            url += '?' + urllib.parse.urlencode(params)
        request = urllib.request.Request(url, data=None if body is None else json.dumps(body).encode(), headers=headers)
        with urllib.request.urlopen(request, timeout=30) as response:
            data = json.load(response)
        if not isinstance(data, dict) or type(data.get('code')) is not int or data['code'] != 0:
            raise RuntimeError('Source vector API did not acknowledge success')
        return data['output']

    def vectors_valid(docs):
        return all(isinstance(doc.get('vector'), list) and len(doc['vector']) == 1024 and
                   all(type(v) in (int, float) and math.isfinite(v) for v in doc['vector']) for doc in docs)

    for collection in ('long_term_memory', 'knowledge_chunk_vector'):
        meta = api(collection)
        stats = api(collection, '/stats')
        manifest['collections'][collection] = {'meta': meta, 'stats_before': stats}
    count = int(manifest['collections']['long_term_memory']['stats_before']['total_doc_count'])
    if count > 1024:
        raise RuntimeError('Memory export needs verified pagination; no incomplete export accepted')
    memories = api('long_term_memory', '/query', {'topk': 1024, 'filter': 'user_id > 0', 'include_vector': True}) if count else []
    save('long_term_memory.json', {'exported_at': manifest['exported_at'], 'source_collection': 'long_term_memory',
                                 'endpoint': endpoint, 'code': 0, 'count': len(memories), 'source_stats_count': count, 'docs': memories})
    after = api('long_term_memory', '/stats')
    ids = [row['id'] for row in memories]
    if len(ids) != len(set(ids)) or len(ids) != count or int(after['total_doc_count']) != count or not vectors_valid(memories):
        save('manifest.json', manifest)
        raise RuntimeError('Memory export failed count/unique-ID/vector checks; partial private file retained')
    manifest['collections']['long_term_memory'].update({'stats_after': after, 'exported_count': len(memories), 'vectors_valid': True})
    print(json.dumps({'phase': 'memory_saved', 'remote_directory': str(directory), 'count': len(memories)}), flush=True)

    sql = '''SET SESSION TRANSACTION ISOLATION LEVEL REPEATABLE READ;
START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY;
SELECT JSON_OBJECT('kind','user','id',id) FROM `user` ORDER BY id;
SELECT JSON_OBJECT('kind','file','id',id,'user_id',user_id,'knowledge_id',knowledge_id,'status',status) FROM knowledge_file ORDER BY id;
SELECT JSON_OBJECT('kind','chunk','id',id,'file_id',file_id,'content',content) FROM knowledge_chunk ORDER BY id;
COMMIT;'''
    environment = os.environ.copy()
    environment['MYSQL_PWD'] = values['DB_PASSWORD']
    result = subprocess.run(['mysql', '--host=127.0.0.1', '--port=3306', '--user=' + values.get('DB_USERNAME', 'root'),
                             '--default-character-set=utf8mb4', '--batch', '--raw', '--skip-column-names', 'ai_knowledge_base'],
                            input=sql, text=True, capture_output=True, env=environment, timeout=45)
    if result.returncode:
        raise RuntimeError('Read-only SQL snapshot failed (no provider output printed)')
    rows = [json.loads(line) for line in result.stdout.splitlines() if line.strip()]
    users = [row for row in rows if row.get('kind') == 'user']
    files = [row for row in rows if row.get('kind') == 'file']
    chunks = [row for row in rows if row.get('kind') == 'chunk']
    for row in users + files + chunks:
        row.pop('kind', None)
    save('mysql-source.json', {'exported_at': manifest['exported_at'], 'users': users, 'files': files, 'chunks': chunks})
    user_ids = {row['id'] for row in users}
    orphan_owners = sorted({row['fields']['user_id'] for row in memories} - user_ids)
    manifest['mysql'] = {'users': len(users), 'files': len(files), 'chunks': len(chunks)}
    manifest['memory_owners'] = {'current_user_ids': sorted(user_ids), 'orphan_user_ids': orphan_owners,
                                'orphan_count': sum(row['fields']['user_id'] not in user_ids for row in memories)}
    vectors, missing = [], []
    for offset in range(0, len(chunks), 50):
        batch = chunks[offset:offset + 50]
        output = api('knowledge_chunk_vector', '/docs', params={'ids': ','.join(str(row['id']) for row in batch)})
        for row in batch:
            doc = output.get(str(row['id']))
            if isinstance(doc, dict):
                vectors.append(doc)
            else:
                missing.append(row['id'])
    save('knowledge_chunk_vector.json', {'exported_at': manifest['exported_at'], 'endpoint': endpoint,
                                         'code': 0, 'count': len(vectors), 'docs': vectors})
    expected = {str(row['id']): row for row in chunks}
    mismatch = [doc['id'] for doc in vectors if doc.get('fields', {}).get('file_id') != expected[doc['id']]['file_id'] or
                doc.get('fields', {}).get('content') != expected[doc['id']]['content']]
    manifest['collections']['knowledge_chunk_vector'].update({'stats_after': api('knowledge_chunk_vector', '/stats'),
        'exported_count': len(vectors), 'missing_mysql_ids': missing, 'mismatch_mysql_ids': mismatch, 'vectors_valid': vectors_valid(vectors)})
    # Completeness and freeze checks must pass before marking any snapshot final.
    chunk_info = manifest['collections']['knowledge_chunk_vector']
    if (missing or len({doc['id'] for doc in vectors}) != len(vectors) or
            not vectors_valid(vectors) or
            any(int(chunk_info[phase]['total_doc_count']) != len(vectors)
                for phase in ('stats_before', 'stats_after'))):
        save('manifest.json', manifest)
        raise RuntimeError('Chunk export incomplete; partial private backup retained')
    if args.final_snapshot:
        freeze_after = verify_application_stopped()
        if freeze_before['generation'] != freeze_after['generation']:
            raise RuntimeError('The aikb service restarted during export; snapshot is not final')
        manifest['freeze_checks'] = [freeze_before, freeze_after]
        manifest['write_window'] = 'application-stopped'
    manifest['finished_at'] = datetime.datetime.now(datetime.timezone.utc).isoformat()
    save('manifest.json', manifest)
    print(json.dumps({'phase': 'backup_saved', 'remote_directory': str(directory), 'mysql': manifest['mysql'],
                      'manifest_sha256': hashlib.sha256((directory / 'manifest.json').read_bytes()).hexdigest(),
                      'memory_count': len(memories), 'orphan_memory_count': manifest['memory_owners']['orphan_count'],
                      'chunk_vectors': len(vectors), 'missing_chunk_vectors': len(missing), 'mismatched_chunk_vectors': len(mismatch)}), flush=True)


if __name__ == '__main__':
    try:
        main()
    except Exception as error:
        print(json.dumps({'backup_failure': type(error).__name__}), flush=True)
        sys.exit(1)
