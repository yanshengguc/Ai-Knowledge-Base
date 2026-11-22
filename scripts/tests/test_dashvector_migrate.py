"""Offline migration regressions: replace HTTP/MySQL boundaries, never call services."""
import importlib.util
import io
import json
from pathlib import Path
import tempfile
import subprocess
import sys
from types import SimpleNamespace
import unittest
from unittest.mock import patch
from contextlib import redirect_stdout, redirect_stderr

SCRIPT = Path(__file__).resolve().parents[1] / "dashvector-migrate.py"
SPEC = importlib.util.spec_from_file_location("dashvector_migrate", SCRIPT)
migrate = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(migrate)


def response(payload, status=200):
    class Response:
        status_code = status

        def json(self):
            if isinstance(payload, Exception):
                raise payload
            return payload
    return Response()


def vector(value=0.1):
    return [value] * 1024


def chunk(identifier=1):
    return {"id": identifier, "file_id": 7, "content": "chapter text"}


def memory(identifier="2_1"):
    return {"id": identifier, "fields": {"user_id": 2, "content": "memory text", "created_at": 1}}


class MigrationTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.backup = Path(self.tmp.name) / "memories.json"
        self.backup.write_text(json.dumps({"docs": [memory()]}), encoding="utf-8")
        self.args = SimpleNamespace(endpoint="new.example.com", api_key="test-key",
                                    dashscope_key="embedding-key", embed_batch=10,
                                    memory_backup=str(self.backup), dry_run=False)
        self.output = io.StringIO()
        self.quiet = redirect_stdout(self.output)
        self.quiet.__enter__()
        self.addCleanup(self.quiet.__exit__, None, None, None)
        quiet_error = redirect_stderr(io.StringIO())
        quiet_error.__enter__()
        self.addCleanup(quiet_error.__exit__, None, None, None)
        self.addCleanup(patch.stopall)
        # Unexpected HTTP access must fail even when a test has no HTTP fixture.
        patch.object(migrate.requests, "post", side_effect=AssertionError("unexpected HTTP POST")).start()
        patch.object(migrate.requests, "get", side_effect=AssertionError("unexpected HTTP GET")).start()

    def test_dry_run_checks_sources_without_embedding_or_vector_requests(self):
        self.args.dry_run = True
        migrate.restore_chunks(self.args, [chunk()])
        migrate.restore_memories(self.args)
        self.assertIn("dry-run", self.output.getvalue())

    def test_embedding_missing_result_fails_instead_of_silent_zip_loss(self):
        with patch.object(migrate.requests, "post", return_value=response({
                "output": {"embeddings": [{"text_index": 0, "embedding": vector()}]}})):
            with self.assertRaises(RuntimeError):
                migrate.embed_texts("test-key", ["one", "two"])

    def test_embedding_duplicate_indices_fail(self):
        with patch.object(migrate.requests, "post", return_value=response({
                "output": {"embeddings": [{"text_index": 0, "embedding": vector()},
                                           {"text_index": 0, "embedding": vector()}]}})):
            with self.assertRaises(RuntimeError):
                migrate.embed_texts("test-key", ["one", "two"])

    def test_embedding_short_vector_fails(self):
        with patch.object(migrate.requests, "post", return_value=response({
                "output": {"embeddings": [{"text_index": 0, "embedding": [0.1]}]}})):
            with self.assertRaises(RuntimeError):
                migrate.embed_texts("test-key", ["one"])

    def test_upsert_missing_per_item_acknowledgement_fails(self):
        with patch.object(migrate.requests, "post", return_value=response({"code": 0})):
            with self.assertRaises(RuntimeError):
                migrate.dv_upsert_batch("new.example.com", "test-key", "test", [{"id": "1"}])

    def test_invalid_memory_backup_fails_before_any_collection_write(self):
        for bad in ({}, {"docs": {}}, {"docs": [memory(), memory()]},
                    {"docs": [{"id": "2_1", "fields": {"user_id": "2", "content": "text"}}]}):
            with self.subTest(backup=bad):
                self.backup.write_text(json.dumps(bad), encoding="utf-8")
                mutations = []
                with patch.object(migrate, "dv_create_collection", side_effect=lambda *a: mutations.append(a) or True), \
                     patch.object(migrate, "fetch_chunks", return_value=[chunk()]), \
                     patch.object(migrate, "restore_chunks"), \
                     patch.object(migrate, "restore_memories"), \
                     patch.object(migrate, "dv_stats", return_value={}), \
                     patch("sys.argv", self.cli()):
                    try:
                        migrate.main()
                    except (ValueError, RuntimeError, SystemExit):
                        pass
                self.assertEqual([], mutations, "bad sources must fail before collection creation")

    def cli(self, *extra):
        return [str(SCRIPT), "--endpoint", "new.example.com", "--api-key", "test-key",
                "--dashscope-key", "embedding-key", "--mysql-host", "localhost",
                "--mysql-user", "reader", "--mysql-password", "test-password",
                "--memory-backup", str(self.backup), *extra]

    def test_dry_run_rejects_invalid_batch_before_mysql(self):
        for batch in ("0", "-1", "11"):
            with self.subTest(batch=batch), patch("sys.argv", self.cli("--dry-run", "--embed-batch", batch)), \
                 patch.object(migrate, "fetch_chunks", side_effect=AssertionError("unexpected MySQL read")):
                with self.assertRaises(SystemExit) as exit_result:
                    migrate.main()
                self.assertNotEqual(0, exit_result.exception.code)

    def test_dry_run_rejects_duplicate_chunk_ids(self):
        self.args.dry_run = True
        with self.assertRaises(ValueError):
            migrate.restore_chunks(self.args, [chunk(), chunk()])

    def test_dry_run_distinguishes_empty_backup_from_missing_docs(self):
        self.args.dry_run = True
        self.backup.write_text('{"docs": []}', encoding="utf-8")
        migrate.restore_memories(self.args)
        self.backup.write_text('{}', encoding="utf-8")
        with self.assertRaises(ValueError):
            migrate.restore_memories(self.args)

    def test_embedding_rejects_nonfinite_bool_and_bad_indices(self):
        for value in (float("nan"), float("inf"), True, "0.1"):
            with self.subTest(value=value), patch.object(migrate.requests, "post", return_value=response({
                    "output": {"embeddings": [{"text_index": 0, "embedding": vector(value)}]}})):
                with self.assertRaises(RuntimeError):
                    migrate.embed_texts("test-key", ["one"])
        for index in (None, -1, 1, True, "0"):
            with self.subTest(index=index), patch.object(migrate.requests, "post", return_value=response({
                    "output": {"embeddings": [{"text_index": index, "embedding": vector()}]}})):
                with self.assertRaises(RuntimeError):
                    migrate.embed_texts("test-key", ["one"])

    def test_embedding_out_of_order_maps_to_input_order(self):
        with patch.object(migrate.requests, "post", return_value=response({
                "request_id": "request-1", "usage": {"total_tokens": 2},
                "output": {"embeddings": [{"text_index": 1, "embedding": vector(0.2)},
                                           {"text_index": 0, "embedding": vector(0.1)}]}})):
            self.assertEqual([vector(0.1), vector(0.2)], migrate.embed_texts("test-key", ["one", "two"]))

    def test_http_error_and_non_json_are_rejected_without_body_leak(self):
        for bad in (response({"output": {"embeddings": []}}, 503), response(ValueError("secret text")),
                    response([]), response({"code": "error", "message": "secret text"})):
            with self.subTest(response=bad), patch.object(migrate.requests, "post", return_value=bad):
                with self.assertRaises(RuntimeError) as error:
                    migrate.embed_texts("test-key", ["one"])
                self.assertNotIn("secret text", str(error.exception))

    def test_upsert_per_item_failure_missing_duplicate_or_unknown_id_fails(self):
        for output in ([{"id": "1", "code": 5}], [], {},
                       [{"id": "2", "code": 0}], [{"id": "1", "code": False}]):
            with self.subTest(output=output), patch.object(migrate.requests, "post", return_value=response({"code": 0, "output": output})):
                with self.assertRaises(RuntimeError):
                    migrate.dv_upsert_batch("new.example.com", "test-key", "test", [{"id": "1"}])

    def collection_meta(self, **override):
        return {"code": 0, "request_id": "request-1", "message": "",
                "output": {"name": "test", "dimension": 1024, "metric": "cosine", "dtype": "FLOAT",
                           "fields_schema": {}, "status": "SERVING", "partitions": {"default": "SERVING"}, **override}}

    def test_existing_collection_conflicting_schema_fails_without_create(self):
        for override in ({"dimension": 1536}, {"metric": "euclidean"}, {"dtype": "INT"}, {"status": "ERROR"}):
            with self.subTest(override=override), patch.object(migrate.requests, "get", side_effect=[
                    response({"code": 0, "output": ["test"]}), response(self.collection_meta(**override))]):
                with self.assertRaises(RuntimeError):
                    migrate.dv_create_collection("new.example.com", "test-key", "test", 1024)

    def test_existing_collection_is_checked_before_idempotent_skip(self):
        with patch.object(migrate.requests, "get", side_effect=[response({"code": 0, "output": ["test"]}),
                                                              response(self.collection_meta())]):
            self.assertTrue(migrate.dv_create_collection("new.example.com", "test-key", "test", 1024))

    def test_collection_creation_waits_for_serving(self):
        with patch.object(migrate.requests, "get", side_effect=[response({"code": 0, "output": []}),
                     response(self.collection_meta(status="INITIALIZED")), response(self.collection_meta())]), \
             patch.object(migrate.requests, "post", return_value=response({"code": 0, "message": ""})), \
             patch("time.sleep"):
            self.assertTrue(migrate.dv_create_collection("new.example.com", "test-key", "test", 1024))
            self.assertIn("SERVING", self.output.getvalue())

    def test_collection_never_ready_fails_after_bounded_poll(self):
        responses = [response({"code": 0, "output": []})] + [response(self.collection_meta(status="INITIALIZED"))] * 100
        with patch.object(migrate.requests, "get", side_effect=responses), \
             patch.object(migrate.requests, "post", return_value=response({"code": 0})), patch("time.sleep"):
            with self.assertRaises(RuntimeError):
                migrate.dv_create_collection("new.example.com", "test-key", "test", 1024)

    def test_restore_batches_keep_every_source_id_and_fields(self):
        self.args.embed_batch = 2
        writes = []
        def fake_http(url, **kwargs):
            if url == migrate.DASHSCOPE_EMBED_URL:
                texts = kwargs["json"]["input"]["texts"]
                return response({"request_id": "request-1", "usage": {"total_tokens": len(texts)},
                                 "output": {"embeddings": [{"text_index": i, "embedding": vector()} for i in reversed(range(len(texts)))]}})
            self.assertTrue(url.endswith("/docs/upsert"))
            writes.extend(kwargs["json"]["docs"])
            return response({"code": 0, "request_id": "request-1", "message": "Success",
                             "output": [{"doc_op": "insert", "id": d["id"], "code": 0, "message": ""} for d in kwargs["json"]["docs"]]})
        with patch.object(migrate.requests, "post", side_effect=fake_http):
            migrate.restore_chunks(self.args, [chunk(i) for i in range(1, 6)])
        self.assertEqual(["1", "2", "3", "4", "5"], [doc["id"] for doc in writes])
        self.assertEqual({"file_id": 7, "content": "chapter text"}, writes[-1]["fields"])

    def test_final_count_and_source_ids_are_required(self):
        docs = [{"id": "1", "fields": {"content": "one"}}]
        for output in ({"total_doc_count": "0"}, {"total_doc_count": "2"}, {}, {"total_doc_count": True}):
            with self.subTest(output=output), patch.object(migrate.requests, "get", return_value=response({"code": 0, "output": output})):
                with self.assertRaises(RuntimeError):
                    migrate.verify_collection("new.example.com", "test-key", "test", docs)

    def test_final_get_missing_id_and_changed_fields_are_rejected(self):
        docs = [{"id": "1", "fields": {"content": "one"}}]
        for output in ({}, {"1": None}, {"1": {"id": "2", "fields": {"content": "one"}}},
                       {"1": {"id": "1", "fields": {"content": "other"}}}):
            with self.subTest(output=output), patch.object(migrate.requests, "get", side_effect=[
                    response({"code": 0, "output": {"total_doc_count": "1"}}), response({"code": 0, "output": output})]):
                with self.assertRaises(RuntimeError):
                    migrate.verify_collection("new.example.com", "test-key", "test", docs)

    def test_final_verification_accepts_count_ids_and_fields(self):
        docs = [{"id": "1", "fields": {"content": "one"}}]
        with patch.object(migrate.requests, "get", side_effect=[response({"code": 0, "output": {"total_doc_count": "1"}}),
             response({"code": 0, "output": {"1": {"id": "1", "vector": vector(), "fields": {"content": "one"}, "score": 0.0}}})]):
            migrate.verify_collection("new.example.com", "test-key", "test", docs)
        self.assertIn("核对", self.output.getvalue())

    def test_full_dry_run_only_reads_mysql_once_and_needs_no_provider_keys(self):
        cli = self.cli("--dry-run")
        cli = cli[:3] + cli[7:]  # Omit both provider keys; the dry run never needs them.
        with patch.object(migrate, "fetch_chunks", return_value=[chunk()]) as mysql, \
             patch("sys.argv", cli), patch.dict("os.environ", {"DASHVECTOR_API_KEY": "", "DASHSCOPE_API_KEY": ""}):
            migrate.main()
        self.assertEqual(1, mysql.call_count)
        self.assertIn("chunk=1", self.output.getvalue())
        self.assertIn("memory=1", self.output.getvalue())

    def test_cli_bad_backup_exits_nonzero_without_printing_source_or_key(self):
        self.backup.write_text('{"docs": [{"content": "DO_NOT_PRINT_BODY"}]}', encoding="utf-8")
        result = subprocess.run([sys.executable, "-X", "utf8", *self.cli()], capture_output=True, text=True, encoding="utf-8")
        self.assertEqual(1, result.returncode)
        self.assertNotIn("DO_NOT_PRINT_BODY", result.stdout + result.stderr)
        self.assertNotIn("embedding-key", result.stdout + result.stderr)
        self.assertIn("恢复未完成", result.stderr)

    def test_main_rejects_endpoint_url_before_mysql(self):
        for endpoint in ("https://new.example.com", "user:pass@new.example.com", "new.example.com/path", "new.example.com:443"):
            cli = self.cli("--dry-run")
            cli[2] = endpoint
            with self.subTest(endpoint=endpoint), patch("sys.argv", cli), \
                 patch.object(migrate, "fetch_chunks", side_effect=AssertionError("unexpected MySQL")):
                with self.assertRaises(SystemExit) as error:
                    migrate.main()
                self.assertNotEqual(0, error.exception.code)

    def test_full_restore_and_verification_uses_every_source_id(self):
        stored = {}
        def fake_get(url, **kwargs):
            if url.endswith("/v1/collections"):
                return response({"code": 0, "output": list(stored)})
            if url.endswith("/stats"):
                collection = url.split("/")[-2]
                return response({"code": 0, "output": {"total_doc_count": str(len(stored[collection])),
                                                       "index_completeness": 1.0,
                                                       "partitions": {"default": {"total_doc_count": str(len(stored[collection]))}}}})
            if url.endswith("/docs"):
                collection = url.split("/")[-2]
                return response({"code": 0, "output": {identifier: stored[collection][identifier]
                                 for identifier in kwargs["params"]["ids"].split(",")}})
            collection = url.split("/")[-1]
            return response(self.collection_meta(name=collection))
        def fake_post(url, **kwargs):
            if url == migrate.DASHSCOPE_EMBED_URL:
                return response({"output": {"embeddings": [{"text_index": index, "embedding": vector()}
                         for index in range(len(kwargs["json"]["input"]["texts"]))]}, "usage": {"total_tokens": 1}})
            if url.endswith("/v1/collections"):
                stored[kwargs["json"]["name"]] = {}
                return response({"code": 0})
            collection = url.split("/")[-3]
            for doc in kwargs["json"]["docs"]:
                stored[collection][doc["id"]] = doc
            return response({"code": 0, "output": [{"doc_op": "insert", "id": doc["id"], "code": 0, "message": ""}
                                                       for doc in kwargs["json"]["docs"]]})
        with patch.object(migrate.requests, "get", side_effect=fake_get), \
             patch.object(migrate.requests, "post", side_effect=fake_post), \
             patch.object(migrate, "fetch_chunks", return_value=[chunk(1), chunk(2)]), patch("sys.argv", self.cli()):
            migrate.main()
        self.assertEqual({"1", "2"}, set(stored["knowledge_chunk_vector"]))
        self.assertEqual({"2_1"}, set(stored["long_term_memory"]))
        self.assertEqual({"user_id": 2, "content": "memory text", "created_at": 1}, stored["long_term_memory"]["2_1"]["fields"])
        self.assertIn("恢复与源数据核对完成", self.output.getvalue())

    def test_main_count_mismatch_does_not_print_complete(self):
        with patch.object(migrate, "fetch_chunks", return_value=[chunk()]), \
             patch.object(migrate, "dv_create_collection", return_value=True), \
             patch.object(migrate, "restore_chunks", return_value=[{"id": "1", "fields": {"file_id": 7, "content": "chapter text"}}]), \
             patch.object(migrate, "restore_memories", return_value=[{"id": "2_1", "fields": memory()["fields"]}]), \
             patch.object(migrate.requests, "get", return_value=response({"code": 0, "output": {"total_doc_count": "0"}})), \
             patch("sys.argv", self.cli()):
            with self.assertRaises(RuntimeError):
                migrate.main()
        self.assertNotIn("恢复与源数据核对完成", self.output.getvalue())


if __name__ == "__main__":
    unittest.main()
