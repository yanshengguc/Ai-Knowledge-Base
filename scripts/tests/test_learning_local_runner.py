"""Windows local-launcher guards; never starts the app, MySQL, or WSL."""
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
RUNNER = ROOT / "scripts/start-learning-local.ps1"
POWERSHELL = shutil.which("powershell")


def psquote(value):
    return "'" + str(value).replace("'", "''") + "'"


@unittest.skipUnless(POWERSHELL and os.name == "nt", "Windows PowerShell required")
class LearningLocalRunnerTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="learning local fixture ")
        self.addCleanup(self.tmp.cleanup)
        self.project = Path(self.tmp.name) / "project with spaces"
        for relative in ("target", "frontend/node_modules/vite/bin", "src/main/resources"):
            (self.project / relative).mkdir(parents=True)
        (self.project / "target/Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar").write_text("not executable")
        (self.project / "frontend/node_modules/vite/bin/vite.js").write_text("throw new Error('must never run')")
        (self.project / "src/main/resources/application-local.properties").write_text(
            "secret.property=FIXTURE_SECRET_MUST_NOT_APPEAR\n", encoding="utf-8")

    def invoke(self, *args, env=None):
        return subprocess.run([POWERSHELL, "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                               "-File", str(RUNNER), "-ProjectRoot", str(self.project), *args],
                              capture_output=True, text=True, encoding="utf-8", errors="replace", env=env, timeout=40)

    def powershell(self, body):
        script = "$ErrorActionPreference='Stop'; . " + psquote(RUNNER) + "; " + body
        return subprocess.run([POWERSHELL, "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                               "-Command", script], capture_output=True, text=True, encoding="utf-8",
                              errors="replace", timeout=40)

    def assert_success(self, result):
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_dry_run_does_not_execute_or_write_and_never_reads_secrets(self):
        before = {p.relative_to(self.project): p.read_bytes() for p in self.project.rglob("*") if p.is_file()}
        env = dict(os.environ, DB_PASSWORD="ENV_SECRET_MUST_NOT_APPEAR", DEEPSEEK_API_KEY="ENV_KEY_MUST_NOT_APPEAR")
        result = self.invoke("-DryRun", env=env)
        self.assert_success(result)
        after = {p.relative_to(self.project): p.read_bytes() for p in self.project.rglob("*") if p.is_file()}
        self.assertEqual(before, after)
        self.assertFalse((self.project / "target/local-learning").exists())
        self.assertIn("--dashvector.endpoint=disabled", result.stdout)
        self.assertIn("--learning.records.enabled=true", result.stdout)
        self.assertIn("--learning.criteria.enabled=true", result.stdout)
        self.assertIn("--server.address=127.0.0.1", result.stdout)
        self.assertIn("--host", result.stdout)
        self.assertIn("--strictPort", result.stdout)
        for secret in ("FIXTURE_SECRET_MUST_NOT_APPEAR", "ENV_SECRET_MUST_NOT_APPEAR", "ENV_KEY_MUST_NOT_APPEAR"):
            self.assertNotIn(secret, result.stdout + result.stderr)

    def test_missing_jar_reports_build_and_does_not_create_state(self):
        (self.project / "target/Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar").unlink()
        result = self.invoke("-DryRun")
        self.assertNotEqual(0, result.returncode)
        self.assertIn("mvn -o -DskipTests package", result.stdout)
        self.assertFalse((self.project / "target/local-learning").exists())

    def test_feedback_requires_an_explicit_launch_switch(self):
        closed = self.invoke("-DryRun")
        self.assert_success(closed)
        self.assertIn("--learning.feedback.enabled=false", closed.stdout)
        enabled = self.invoke("-DryRun", "-EnableFeedback")
        self.assert_success(enabled)
        self.assertIn("--learning.feedback.enabled=true", enabled.stdout)
        self.assertFalse((self.project / "target/local-learning").exists())

    def test_saved_feedback_explicit_switch_enables_generation_and_history_together(self):
        closed = self.invoke("-DryRun")
        self.assert_success(closed)
        self.assertIn("--learning.feedback.history.enabled=false", closed.stdout)
        preview = self.invoke("-DryRun", "-EnableFeedback")
        self.assert_success(preview)
        self.assertIn("--learning.feedback.history.enabled=false", preview.stdout)
        saved = self.invoke("-DryRun", "-EnableFeedbackHistory")
        self.assert_success(saved)
        self.assertIn("--learning.feedback.enabled=true", saved.stdout)
        self.assertIn("--learning.feedback.history.enabled=true", saved.stdout)
        self.assertFalse((self.project / "target/local-learning").exists())

    def test_missing_frontend_dependencies_reports_install_without_installing(self):
        shutil.rmtree(self.project / "frontend/node_modules")
        result = self.invoke("-DryRun")
        self.assertNotEqual(0, result.returncode)
        self.assertIn("npm ci", result.stdout)
        self.assertFalse((self.project / "frontend/node_modules").exists())
        self.assertFalse((self.project / "target/local-learning").exists())

    def test_missing_local_configuration_is_not_created(self):
        config = self.project / "src/main/resources/application-local.properties"
        config.unlink()
        result = self.invoke("-DryRun")
        self.assertNotEqual(0, result.returncode)
        self.assertFalse(config.exists())
        self.assertFalse((self.project / "target/local-learning").exists())

    def test_plan_loads_source_configuration_and_keeps_arguments_separate(self):
        body = "New-LearningLocalPlan -ProjectRoot " + psquote(self.project) + " -BackendPort 56382 -FrontendPort 5173 | ConvertTo-Json -Depth 4 -Compress"
        result = self.powershell(body)
        self.assert_success(result)
        plan = json.loads(result.stdout)
        self.assertEqual("-jar", plan["BackendArguments"][0])
        self.assertEqual(str(self.project / "target/Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar"), plan["BackendArguments"][1])
        self.assertIn("--spring.profiles.active=local", plan["BackendArguments"])
        additional = [s for s in plan["BackendArguments"] if s.startswith("--spring.config.additional-location=")]
        self.assertEqual(1, len(additional))
        self.assertTrue(additional[0].endswith("/src/main/resources/"))
        self.assertIn("%20", additional[0])
        self.assertEqual([str(self.project / "frontend/node_modules/vite/bin/vite.js"), "--host", "127.0.0.1",
                          "--port", "5173", "--strictPort"], plan["FrontendArguments"])

    def test_process_identity_rejects_wrong_binary_wrong_project_and_pid(self):
        body = r"""
$known = [pscustomobject]@{ ProcessId=123; ExecutablePath='C:\runtime\java.exe'; CommandLine='java -jar "C:\project\target\app.jar" --spring.profiles.active=local' };
if (-not (Test-LearningLocalProcessIdentity -ProcessInfo $known -ProcessId 123 -Executable 'C:\runtime\java.exe' -RequiredArguments @('-jar', 'C:\project\target\app.jar'))) { throw 'known identity rejected' };
$blocked=0;
foreach($case in @(
 @{ ProcessId=124; Executable='C:\runtime\java.exe'; Arguments=@('-jar','C:\project\target\app.jar') },
 @{ ProcessId=123; Executable='C:\other\java.exe'; Arguments=@('-jar','C:\project\target\app.jar') },
 @{ ProcessId=123; Executable='C:\runtime\java.exe'; Arguments=@('-jar','C:\other\target\app.jar') })) {
 if (-not (Test-LearningLocalProcessIdentity -ProcessInfo $known -ProcessId $case.ProcessId -Executable $case.Executable -RequiredArguments $case.Arguments)) { $blocked++ }
}
Write-Output ('BLOCKED='+$blocked)
"""
        result = self.powershell(body)
        self.assert_success(result)
        self.assertEqual("BLOCKED=3", result.stdout.strip())

    def test_local_launch_overrides_remote_database_and_redis_configuration(self):
        body = "New-LearningLocalPlan -ProjectRoot " + psquote(self.project) + " -BackendPort 56382 -FrontendPort 5173 | ConvertTo-Json -Depth 4 -Compress"
        result = self.powershell(body)
        self.assert_success(result)
        args = json.loads(result.stdout)["BackendArguments"]
        self.assertIn("--spring.datasource.url=jdbc:mysql://127.0.0.1:3306/ai_knowledge_base", args)
        self.assertIn("--spring.data.redis.host=127.0.0.1", args)
        self.assertIn("--spring.data.redis.port=6379", args)

    def test_custom_frontend_proxy_is_scoped_to_child_and_restored_after_success(self):
        body = r"""
$env:VITE_DEV_PROXY_TARGET='existing-value';
function Start-Process { param($FilePath,$ArgumentList,$WorkingDirectory,$WindowStyle,$PassThru,$RedirectStandardOutput,$RedirectStandardError) if($env:VITE_DEV_PROXY_TARGET -ne 'http://127.0.0.1:56390'){throw 'wrong proxy'}; return 'child-created' };
$child=Start-LearningLocalFrontend -Options @{} -BackendUrl 'http://127.0.0.1:56390';
if($child -ne 'child-created' -or $env:VITE_DEV_PROXY_TARGET -ne 'existing-value'){throw 'child scope broken'};
Write-Output 'RESTORED'
"""
        result = self.powershell(body)
        self.assert_success(result)
        self.assertEqual("RESTORED", result.stdout.strip())

    def test_frontend_proxy_is_restored_even_when_process_launch_fails(self):
        body = r"""
Remove-Item Env:VITE_DEV_PROXY_TARGET -ErrorAction SilentlyContinue;
Get-Command Start-LearningLocalFrontend -ErrorAction Stop | Out-Null;
function Start-Process { throw 'fixture launch failed' };
$failed=$false; try{Start-LearningLocalFrontend -Options @{} -BackendUrl 'http://127.0.0.1:56390'}catch{$failed=$true};
if(-not $failed -or (Test-Path Env:VITE_DEV_PROXY_TARGET)){throw 'launch failure leaked proxy'};
Write-Output 'RESTORED'
"""
        result = self.powershell(body)
        self.assert_success(result)
        self.assertEqual("RESTORED", result.stdout.strip())

    def test_windows_binary_json_health_response_is_decoded_before_readiness(self):
        body = r"""
$global:fixtureStatus='UP';
function Invoke-WebRequest { return [pscustomobject]@{StatusCode=200;Content=[Text.Encoding]::UTF8.GetBytes('{"status":"'+$global:fixtureStatus+'"}')} };
if(-not (Test-LearningLocalHttp -Url 'http://127.0.0.1:56382/actuator/health' -Kind Backend)){throw 'binary UP health rejected'};
$global:fixtureStatus='DOWN';
if(Test-LearningLocalHttp -Url 'http://127.0.0.1:56382/actuator/health' -Kind Backend){throw 'DOWN health accepted'};
Write-Output 'UP_ONLY'
"""
        result = self.powershell(body)
        self.assert_success(result)
        self.assertEqual("UP_ONLY", result.stdout.strip())

    def test_real_foreign_listener_is_rejected_and_not_terminated(self):
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as listener:
            listener.bind(("127.0.0.1", 0))
            listener.listen(1)
            body = ("$blocked=$false; try { Get-LearningLocalKnownListener -Port " + str(listener.getsockname()[1])
                    + " -Executable 'C:\\impossible\\java.exe' -RequiredArguments @('-jar','C:\\impossible\\app.jar') } "
                    + "catch { $blocked=$true }; if(-not $blocked) { throw 'foreign listener accepted' }; Write-Output 'BLOCKED'")
            result = self.powershell(body)
            self.assert_success(result)
            self.assertEqual("BLOCKED", result.stdout.strip())
            with socket.create_connection(listener.getsockname(), timeout=2) as probe:
                self.assertEqual(listener.getsockname(), probe.getpeername())

    def test_unsafe_state_directory_reparse_is_rejected_before_writes(self):
        foreign = Path(self.tmp.name) / "foreign"
        foreign.mkdir()
        (foreign / "keep.txt").write_text("preserve")
        junction = self.project / "target/local-learning"
        result = self.powershell("New-Item -ItemType Junction -Path " + psquote(junction) + " -Target " + psquote(foreign) + " | Out-Null; "
                                 + "$blocked=$false; try { Assert-LearningLocalStatePath -ProjectRoot " + psquote(self.project)
                                 + " } catch { $blocked=$true }; if(-not $blocked) { throw 'junction accepted' }; Write-Output 'BLOCKED'")
        self.assert_success(result)
        self.assertEqual("BLOCKED", result.stdout.strip())
        self.assertEqual("preserve", (foreign / "keep.txt").read_text())
        junction.rmdir()

    def test_command_argument_quoting_rejects_line_and_quote_injection(self):
        body = r"""
$quoted=Join-LearningLocalArguments @('-jar','C:\project with spaces\app.jar');
if($quoted -ne '"-jar" "C:\project with spaces\app.jar"') { throw 'arguments were not separately quoted' };
$blocked=0; foreach($arg in @('bad"argument', "bad`nargument", "bad`rargument")) { try { Join-LearningLocalArguments @($arg) | Out-Null } catch { $blocked++ } };
Write-Output ('BLOCKED='+$blocked)
"""
        result = self.powershell(body)
        self.assert_success(result)
        self.assertEqual("BLOCKED=3", result.stdout.strip())

    def test_wsl_keepalive_dispatches_supported_distribution_without_literal_quotes(self):
        result = self.powershell("New-LearningLocalWslArguments -Distribution 'Ubuntu-24.04'")
        self.assert_success(result)
        self.assertEqual("-d Ubuntu-24.04 -u root -- sleep 86400", result.stdout.strip())

    def test_wsl_keepalive_rejects_distribution_names_that_require_shell_parsing(self):
        result = self.powershell(r"""
$blocked=0;
foreach($name in @('', 'Ubuntu with spaces', 'Ubuntu"bad', 'Ubuntu;echo', "Ubuntu`nextra", '-d')) {
    try { New-LearningLocalWslArguments -Distribution $name | Out-Null } catch { $blocked++ }
}
Write-Output ('BLOCKED='+$blocked)
""")
        self.assert_success(result)
        self.assertEqual("BLOCKED=6", result.stdout.strip())


if __name__ == "__main__":
    unittest.main()
