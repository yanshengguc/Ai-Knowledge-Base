"""Windows isolation guards; no real MySQL is started by these tests."""
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import tempfile
import unittest
import uuid
import re

ROOT = Path(__file__).resolve().parents[2]
RUNNER = ROOT / "scripts/verify-learning-mysql.ps1"
POWERSHELL = shutil.which("powershell")
DIAGNOSTICS_ROOT = ROOT / "target/learning-mysql-verification"


def psquote(value):
    return "'" + str(value).replace("'", "''") + "'"


@unittest.skipUnless(POWERSHELL and os.name == "nt", "Windows PowerShell required")
class LearningMysqlRunnerTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)

    def powershell(self, body, env=None):
        script = "$ErrorActionPreference='Stop'; . " + psquote(RUNNER) + "; " + body
        return subprocess.run([POWERSHELL, "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", script],
                              capture_output=True, text=True, encoding="utf-8", errors="replace", env=env, timeout=50)

    def invoke(self, *args):
        return subprocess.run([POWERSHELL, "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File", str(RUNNER), *args],
                              capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=50)

    def workspaces(self):
        return set(Path(tempfile.gettempdir()).glob("aikb-learning-mysql-*"))

    def fake_mysql_bin(self):
        fakebin = Path(self.tmp.name) / "fakebin"
        fakebin.mkdir()
        for name in ("mysqld.exe", "mysql.exe", "mysqladmin.exe"):
            shutil.copyfile(Path(os.environ["SystemRoot"]) / "System32/where.exe", fakebin / name)
        return fakebin

    def clean_own_diagnostics(self, output):
        retained = re.search(r'^Private diagnostics: (.+)$', output, re.M)
        self.assertIsNotNone(retained, output)
        diagnostic_path = Path(retained.group(1).strip()).resolve()
        self.assertEqual(DIAGNOSTICS_ROOT.resolve(), diagnostic_path.parent)
        self.assertRegex(diagnostic_path.name, r'^[0-9a-f]{32}$')
        self.addCleanup(lambda: shutil.rmtree(diagnostic_path, ignore_errors=True))
        return diagnostic_path

    def test_dry_run_creates_no_workspace_and_starts_no_mysql(self):
        before = self.workspaces()
        # Starting these fake binaries would fail, so a successful DryRun proves no initialization.
        result = self.invoke("-MySqlBin", str(self.fake_mysql_bin()), "-DryRun")
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(before, self.workspaces())
        self.assertIn("LearningRecordMySqlIntegrationTest", result.stdout)
        self.assertNotIn("PASSWORD=", result.stdout + result.stderr)

    def test_file_index_retry_suite_is_fixed_and_dry_run_has_no_side_effects(self):
        before = self.workspaces()
        result = self.invoke("-MySqlBin", str(self.fake_mysql_bin()), "-DryRun", "-Suite", "FileIndexRetry")
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(before, self.workspaces())
        self.assertIn("-Dtest=FileIndexRetryMySqlIntegrationTest", result.stdout)
        self.assertIn("-Daikb.file.retry.mysql.integration=true", result.stdout)
        self.assertNotIn("-Dtest=LearningRecordMySqlIntegrationTest", result.stdout)

    def test_schema_bootstrap_suite_is_fixed_and_dry_run_has_no_side_effects(self):
        before = self.workspaces()
        result = self.invoke("-MySqlBin", str(self.fake_mysql_bin()), "-DryRun", "-Suite", "SchemaBootstrap")
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(before, self.workspaces())
        self.assertIn("-Dtest=SchemaBootstrapMySqlIntegrationTest", result.stdout)
        self.assertIn("-Daikb.schema.bootstrap.mysql.integration=true", result.stdout)
        self.assertNotIn("-Dtest=LearningRecordMySqlIntegrationTest", result.stdout)
        self.assertNotIn("-Dtest=FileIndexRetryMySqlIntegrationTest", result.stdout)

    def test_memory_durability_suite_is_fixed_and_dry_run_has_no_side_effects(self):
        before = self.workspaces()
        result = self.invoke("-MySqlBin", str(self.fake_mysql_bin()), "-DryRun", "-Suite", "MemoryDurability")
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(before, self.workspaces())
        self.assertIn("-Dtest=DurableMemoryMySqlIntegrationTest", result.stdout)
        self.assertIn("-Daikb.memory.mysql.integration=true", result.stdout)
        self.assertNotIn("-Dtest=SchemaBootstrapMySqlIntegrationTest", result.stdout)

    def test_suite_rejects_arbitrary_test_or_maven_flag_before_initialization(self):
        before = self.workspaces()
        for suite in ("OtherTest", "FileIndexRetry,-Dtest=Anything", "SchemaBootstrap,-Dtest=Anything", "MemoryDurability,-Dtest=Anything", "-DskipTests"):
            result = self.invoke("-MySqlBin", str(self.fake_mysql_bin()) if not (Path(self.tmp.name) / "fakebin").exists() else str(Path(self.tmp.name) / "fakebin"), "-DryRun", "-Suite", suite)
            self.assertNotEqual(0, result.returncode)
        self.assertEqual(before, self.workspaces())

    def test_missing_binary_fails_before_creating_workspace(self):
        before = self.workspaces()
        missing = Path(self.tmp.name) / "does-not-exist"
        result = self.invoke("-MySqlBin", str(missing), "-DryRun")
        self.assertNotEqual(0, result.returncode)
        self.assertEqual(before, self.workspaces())
        self.assertFalse(missing.exists())

    def test_url_guard_accepts_isolated_schema_and_rejects_other_targets(self):
        body = """
Assert-LearningMysqlUrl 'jdbc:mysql://127.0.0.1:45123/aikb_learning_it_012345abcdef?useSSL=false';
$blocked=0;
foreach($url in @('jdbc:mysql://127.0.0.1:3306/aikb_learning_it_012345abcdef',
 'jdbc:mysql://example.com:45123/aikb_learning_it_012345abcdef',
 'jdbc:mysql://127.0.0.1:45123/existing',
 'jdbc:mysql://127.0.0.1:70000/aikb_learning_it_012345abcdef',
 'jdbc:mysql://127.0.0.1:45123/aikb_learning_it_012345abcdef_extra')) {
 try { Assert-LearningMysqlUrl $url } catch { $blocked++ }
}
Write-Output ('BLOCKED='+$blocked)
"""
        result = self.powershell(body)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual("BLOCKED=5", result.stdout.strip())

    def test_datadir_guard_rejects_different_instance(self):
        expected = Path(self.tmp.name) / "data"
        expected.mkdir()
        wrong = Path(self.tmp.name) / "other-data"
        wrong.mkdir()
        body = ("Assert-LearningMysqlDatadir -Actual " + psquote(str(expected).replace("\\", "/") + "/")
                + " -Expected " + psquote(expected)
                + "; $blocked=$false; try { Assert-LearningMysqlDatadir -Actual " + psquote(wrong) + " -Expected " + psquote(expected)
                + " } catch { $blocked=$true }; if(-not $blocked) { throw 'accepted foreign data directory' }; Write-Output 'BLOCKED'")
        result = self.powershell(body)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual("BLOCKED", result.stdout.strip())

    def test_cleanup_deletes_only_its_unique_temp_workspace(self):
        workspace = Path(tempfile.gettempdir()) / ("aikb-learning-mysql-" + uuid.uuid4().hex)
        workspace.mkdir()
        (workspace / "data").mkdir()
        (workspace / "data/fixture.txt").write_text("fixture")
        self.addCleanup(lambda: shutil.rmtree(workspace, ignore_errors=True))
        foreign = Path(self.tmp.name) / "foreign"
        foreign.mkdir()
        (foreign / "keep.txt").write_text("preserve")
        result = self.powershell("$blocked=$false; try { Remove-LearningMysqlWorkspace " + psquote(foreign)
                                 + " } catch { $blocked=$true }; if(-not $blocked) { throw 'accepted foreign directory' }; "
                                 + "Remove-LearningMysqlWorkspace " + psquote(workspace))
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertFalse(workspace.exists())
        self.assertTrue((foreign / "keep.txt").exists())

    def test_listener_guard_checks_real_socket_ownership(self):
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as listener:
            listener.bind(("127.0.0.1", 0))
            listener.listen(1)
            port = listener.getsockname()[1]
            self.assertNotEqual(3306, port)
            result = self.powershell(f"Assert-LearningMysqlListener -Port {port} -ProcessId {os.getpid()}; "
                                     + f"$blocked=$false; try {{ Assert-LearningMysqlListener -Port {port} -ProcessId 0 }} "
                                     + "catch { $blocked=$true }; if(-not $blocked) { throw 'accepted wrong PID' }; Write-Output 'BLOCKED'")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual("BLOCKED", result.stdout.strip())

    def test_summary_does_not_expose_raw_errors_or_answers(self):
        log = Path(self.tmp.name) / "maven.log"
        log.write_text("synthetic answer must remain private\npassword=temporary-secret\n"
                       "[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0\n", encoding="utf-8")
        result = self.powershell("Read-LearningMysqlSummary " + psquote(log) + " | ConvertTo-Json -Compress")
        self.assertEqual(0, result.returncode, result.stderr)
        summary = json.loads(result.stdout)
        self.assertEqual({"Tests": 7, "Failures": 0, "Errors": 0, "Skipped": 0}, summary)

    def test_summary_accepts_maven_ansi_color_without_exposing_raw_lines(self):
        log = Path(self.tmp.name) / "maven-colored.log"
        log.write_text("\x1b[34m[INFO]\x1b[0m Tests run: 13, Failures: 0, Errors: 0, Skipped: 0\n", encoding="utf-8")
        result = self.powershell("Read-LearningMysqlSummary " + psquote(log) + " | ConvertTo-Json -Compress")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(13, json.loads(result.stdout)["Tests"])

    def test_initialization_failure_restores_environment_and_removes_workspace(self):
        # where.exe rejects mysqld options; this exercises a real child failure without any DB.
        fakebin = self.fake_mysql_bin()
        before = self.workspaces()
        env = dict(os.environ, AIKB_LEARNING_MYSQL_URL="original-url", AIKB_LEARNING_MYSQL_USER="original-user",
                   AIKB_LEARNING_MYSQL_PASSWORD="original-secret", MYSQL_PWD="original-client-secret",
                   MYSQL_TEST_LOGIN_FILE="original-login-path")
        body = ("$code=Invoke-LearningMysqlVerification -MySqlBin " + psquote(fakebin)
                + "; if($code -eq 0) { throw 'initialization failure ignored' }; "
                + "if($env:AIKB_LEARNING_MYSQL_URL -ne 'original-url' -or $env:AIKB_LEARNING_MYSQL_USER -ne 'original-user' "
                + "-or $env:AIKB_LEARNING_MYSQL_PASSWORD -ne 'original-secret' -or $env:MYSQL_PWD -ne 'original-client-secret' "
                + "-or $env:MYSQL_TEST_LOGIN_FILE -ne 'original-login-path') { throw 'environment not restored' }; Write-Output 'RESTORED'")
        result = self.powershell(body, env=env)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("during: initialization", result.stdout)
        self.assertIn("RESTORED", result.stdout)
        self.assertEqual(before, self.workspaces())
        self.assertNotIn("original-secret", result.stdout + result.stderr)
        self.assertNotIn("original-client-secret", result.stdout + result.stderr)
        diagnostic_path = self.clean_own_diagnostics(result.stdout)
        self.assertTrue((diagnostic_path / "init.err").is_file())
        self.assertFalse((diagnostic_path / "setup.out").exists())
        self.assertFalse((diagnostic_path / "query.out").exists())

    def test_successful_native_initialization_is_not_treated_as_failure(self):
        # A real compiled Windows process succeeds after a delay; its subsequent server start fails.
        # This catches null/stale Process.ExitCode without starting MySQL or Maven.
        fakebin = Path(self.tmp.name) / "positive-native-bin"
        fakebin.mkdir()
        program = r'''using System; using System.Threading;
public static class NativeInitializationFixture {
 public static int Main(string[] args) {
  Thread.Sleep(150);
  if (Array.IndexOf(args, "--initialize-insecure") >= 0) return 0;
  return 9;
 }
}'''
        build = self.powershell("Add-Type -TypeDefinition " + psquote(program)
                                + " -OutputAssembly " + psquote(fakebin / "mysqld.exe") + " -OutputType ConsoleApplication")
        self.assertEqual(0, build.returncode, build.stderr)
        for name in ("mysql.exe", "mysqladmin.exe"):
            shutil.copyfile(fakebin / "mysqld.exe", fakebin / name)
        before = self.workspaces()
        result = self.invoke("-MySqlBin", str(fakebin))
        self.clean_own_diagnostics(result.stdout)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("during: isolated server startup", result.stdout)
        self.assertNotIn("during: initialization", result.stdout)
        self.assertEqual(before, self.workspaces())

    def test_empty_root_password_does_not_trigger_native_stderr_warning(self):
        # Model the native MySQL CLI distinction: --password= emits a warning, --skip-password does not.
        exe = Path(self.tmp.name) / "mysql-client-fixture.exe"
        program = r'''using System;
public static class NativeMysqlClientFixture {
 public static int Main(string[] args) {
  if(Array.IndexOf(args,"--password=")>=0) Console.Error.WriteLine("Using a password on the command line interface can be insecure.");
  Console.WriteLine("fixture-data-directory");
  return 0;
 }
}'''
        build = self.powershell("Add-Type -TypeDefinition " + psquote(program) + " -OutputAssembly "
                                + psquote(exe) + " -OutputType ConsoleApplication")
        self.assertEqual(0, build.returncode, build.stderr)
        output = Path(self.tmp.name) / "query.out"
        result = self.powershell("Invoke-LearningMysqlSql -Mysql " + psquote(exe)
                                 + " -Port 45123 -Sql 'SELECT @@datadir;' -OutputPath " + psquote(output))
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual("fixture-data-directory", output.read_text(encoding="utf-16").strip())

    def test_native_sql_warning_does_not_contaminate_stdout_or_hide_failure(self):
        for exit_code in (0, 7):
            with self.subTest(exit_code=exit_code):
                exe = Path(self.tmp.name) / ("mysql-warning-" + str(exit_code) + ".exe")
                program = ('using System; public static class NativeWarningFixture {public static int Main(string[] args) {'
                           'Console.Error.WriteLine("fixture client warning");Console.WriteLine("fixture-data-directory");return '
                           + str(exit_code) + ';}}')
                build = self.powershell("Add-Type -TypeDefinition " + psquote(program) + " -OutputAssembly "
                                        + psquote(exe) + " -OutputType ConsoleApplication")
                self.assertEqual(0, build.returncode, build.stderr)
                output = Path(self.tmp.name) / ("warning-" + str(exit_code) + ".out")
                result = self.powershell("Invoke-LearningMysqlSql -Mysql " + psquote(exe)
                                         + " -Port 45123 -Sql 'SELECT @@datadir;' -OutputPath " + psquote(output))
                self.assertEqual(exit_code == 0, result.returncode == 0, result.stderr)
                self.assertEqual("fixture-data-directory", output.read_text(encoding="utf-16").strip())
                self.assertIn("fixture client warning", Path(str(output) + ".err").read_text(encoding="utf-16"))

    def test_maven_resolution_launches_only_windows_command_with_multiple_sources(self):
        fakebin = Path(self.tmp.name) / "maven-bin"
        fakebin.mkdir()
        (fakebin / "mvn.cmd").write_text("@echo off\necho fixture-maven\nexit /b 7\n", newline="\r\n")
        (fakebin / "mvn").write_text("#!/bin/sh\necho invalid-unix-launcher\nexit 99\n")
        env = dict(os.environ, PATH=str(fakebin) + os.pathsep + os.environ["PATH"])
        result = self.powershell("$tool=Resolve-LearningMysqlMaven; & $tool; exit $LASTEXITCODE", env=env)
        self.assertEqual(7, result.returncode, result.stderr)
        self.assertEqual("fixture-maven", result.stdout.strip())


if __name__ == "__main__":
    unittest.main()
