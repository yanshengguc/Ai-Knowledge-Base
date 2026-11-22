"""Offline runner regressions use fake Maven/Java, never compile or start this app."""
import importlib.util
from contextlib import redirect_stdout, redirect_stderr
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
RUNNER = ROOT / "scripts" / "test-offline.py"
GIT_BASH = Path("C:/Program Files/Git/bin/bash.exe")


class OfflineRunnerTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.sentinel = Path(self.tmp.name) / "maven-args.json"
        self.fake = Path(self.tmp.name) / "fake_maven.py"
        self.fake.write_text(
            "import json,pathlib,sys\n"
            f"pathlib.Path({str(self.sentinel)!r}).write_text(json.dumps(sys.argv[1:]))\n"
            "print('BUILD SUCCESS')\n"
            "sys.exit(7)\n", encoding="utf-8")
        self.out = io.StringIO()
        self.err = io.StringIO()

    def run_runner(self, *args, prefix=None, project_root=None, allowlist=None):
        spec = importlib.util.spec_from_file_location("offline_runner", RUNNER)
        runner = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(runner)
        if allowlist is not None:
            runner.OFFLINE_TESTS = allowlist
        with redirect_stdout(self.out), redirect_stderr(self.err):
            return runner.main(list(args), command_prefix=prefix or [sys.executable, str(self.fake)],
                               project_root=project_root)

    def make_test_source(self, contents):
        project = Path(self.tmp.name) / "project"
        source = project / "src/test/java/ReviewedTest.java"
        source.parent.mkdir(parents=True, exist_ok=True)
        source.write_text(contents, encoding="utf-8")
        return project

    def test_maven_failure_is_nonzero_even_with_success_text(self):
        self.assertEqual(7, self.run_runner("--test", "JwtUtilTest"))
        self.assertTrue(self.sentinel.exists())
        self.assertNotIn("PASS", self.out.getvalue())

    def test_only_reviewed_selection_is_given_to_maven(self):
        self.run_runner("--test", "JwtUtilTest,SimpleTextSplitterTest")
        args = json.loads(self.sentinel.read_text())
        selected = next(arg for arg in args if arg.startswith("-Dtest="))
        self.assertEqual("-Dtest=JwtUtilTest,SimpleTextSplitterTest", selected)
        self.assertIn("-DexcludedGroups=integration,e2e,maintenance", args)

    def test_dry_run_does_not_start_maven(self):
        self.assertEqual(0, self.run_runner("--dry-run", "--test", "JwtUtilTest"))
        self.assertFalse(self.sentinel.exists())
        self.assertIn("JwtUtilTest", self.out.getvalue())

    def test_list_does_not_start_maven_and_omits_live_tests(self):
        self.assertEqual(0, self.run_runner("--list"))
        self.assertFalse(self.sentinel.exists())
        self.assertIn("JwtUtilTest", self.out.getvalue())
        self.assertNotIn("GenerationServiceImplTest", self.out.getvalue())
        self.assertNotIn("PasswordMigrationTest", self.out.getvalue())

    def test_unknown_wildcard_and_live_selections_are_rejected_before_spawn(self):
        for selection in ("", "UnknownTest", "*Test", "GenerationServiceImplTest", "PasswordMigrationTest", "JwtUtilTest#method"):
            with self.subTest(selection=selection):
                self.assertEqual(2, self.run_runner("--test", selection))
                self.assertFalse(self.sentinel.exists())

    def test_filter_override_is_rejected_before_spawn(self):
        self.assertEqual(2, self.run_runner("-DexcludedGroups="))
        self.assertFalse(self.sentinel.exists())

    def test_empty_allowlist_never_falls_back_to_default_discovery(self):
        self.assertEqual(2, self.run_runner(allowlist=()))
        self.assertFalse(self.sentinel.exists())

    def test_changed_reviewed_test_requiring_external_context_is_rejected(self):
        for annotation in ('@SpringBootTest', '@Tag("e2e")', '@Tag("integration")', '@Tag("maintenance")'):
            with self.subTest(annotation=annotation):
                project = self.make_test_source(annotation + '\nclass ReviewedTest {}\n')
                self.assertEqual(1, self.run_runner(project_root=project, allowlist=("ReviewedTest",)))
                self.assertFalse(self.sentinel.exists())

    def test_annotation_mentioned_in_documentation_is_not_an_external_test(self):
        project = self.make_test_source('/** No @Tag("integration") on this standalone test. */\nclass ReviewedTest {}\n')
        self.assertEqual(0, self.run_runner("--dry-run", project_root=project, allowlist=("ReviewedTest",)))
        self.assertFalse(self.sentinel.exists())

    def test_missing_reviewed_source_is_rejected_before_spawn(self):
        self.assertEqual(1, self.run_runner(project_root=Path(self.tmp.name), allowlist=("ReviewedTest",)))
        self.assertFalse(self.sentinel.exists())

    def test_missing_maven_returns_nonzero(self):
        self.assertEqual(1, self.run_runner("--test", "JwtUtilTest", prefix=[str(Path(self.tmp.name) / "absent.exe")]))

    def test_maven_success_is_reported_as_command_success(self):
        self.fake.write_text("import sys\nprint('fake Maven finished')\nsys.exit(0)\n", encoding="utf-8")
        self.assertEqual(0, self.run_runner("--test", "JwtUtilTest"))

    @unittest.skipUnless(GIT_BASH.is_file(), "Git Bash unavailable")
    def test_bash_wrappers_propagate_maven_failure_without_completed_message(self):
        # Copy original script into an isolated root; fake Java shadows the only Maven launcher.
        project = Path(self.tmp.name) / "project"
        scripts = project / "scripts"
        scripts.mkdir(parents=True)
        fakebin = Path(self.tmp.name) / "bin"
        fakebin.mkdir()
        java = fakebin / "java"
        for name in ("test.sh", "test-e2e.sh"):
            for output in ("BUILD SUCCESS", "unmatched Maven diagnostic"):
                with self.subTest(script=name, output=output):
                    java.write_text("#!/usr/bin/env bash\nprintf '" + output + "\\n'\nexit 7\n", encoding="utf-8", newline="\n")
                    java.chmod(0o755)
                    copied = scripts / name
                    copied.write_text((ROOT / "scripts" / name).read_text(encoding="utf-8"), encoding="utf-8", newline="\n")
                    env = dict(os.environ, PATH=str(fakebin) + os.pathsep + os.environ["PATH"])
                    result = subprocess.run([str(GIT_BASH), str(copied)], env=env,
                                            capture_output=True, text=True, encoding="utf-8", errors="replace")
                    self.assertEqual(7, result.returncode, result.stdout + result.stderr)
                    self.assertNotIn("完成", result.stdout)

    @unittest.skipUnless(GIT_BASH.is_file(), "Git Bash unavailable")
    def test_bash_wrappers_keep_maintenance_excluded_and_e2e_uses_tags(self):
        project = Path(self.tmp.name) / "project"
        scripts = project / "scripts"
        scripts.mkdir(parents=True)
        fakebin = Path(self.tmp.name) / "bin"
        fakebin.mkdir()
        java = fakebin / "java"
        java.write_text('#!/usr/bin/env bash\nprintf "%s\\n" "$@" > "$FAKE_MAVEN_ARGS"\nprintf "BUILD SUCCESS\\n"\nexit 0\n', encoding="utf-8", newline="\n")
        java.chmod(0o755)
        for name, exclusions in (("test.sh", "integration,e2e,maintenance"), ("test-e2e.sh", "integration,maintenance")):
            with self.subTest(script=name):
                copied = scripts / name
                copied.write_text((ROOT / "scripts" / name).read_text(encoding="utf-8"), encoding="utf-8", newline="\n")
                env = dict(os.environ, PATH=str(fakebin) + os.pathsep + os.environ["PATH"],
                           FAKE_MAVEN_ARGS=str(self.sentinel).replace("\\", "/"))
                result = subprocess.run([str(GIT_BASH), str(copied)], env=env, capture_output=True,
                                        text=True, encoding="utf-8", errors="replace")
                self.assertEqual(0, result.returncode, result.stdout + result.stderr)
                args = self.sentinel.read_text().splitlines()
                self.assertIn("-DexcludedGroups=" + exclusions, args)
                if name == "test-e2e.sh":
                    self.assertIn("-Dgroups=e2e", args)
                    self.assertFalse(any(arg.startswith("-Dtest=") for arg in args))


if __name__ == "__main__":
    unittest.main()
