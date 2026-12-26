<#
.SYNOPSIS
    AI Knowledge Base release verification, packaging, and atomic deploy script.

.DESCRIPTION
    Defaults to safe local dry-run mode (-Deploy:$false):
      1. Offline Java unit tests (scripts/test-offline.py)
      2. Python script unit tests (scripts/tests/)
      3. Frontend typecheck & production build (frontend: npm run build)
      4. Maven clean package -DskipTests (preferring mvnw.cmd -o)
      5. JAR secret/leakage inspection (Python zipfile) & SHA256 checksum
    Only performs SSH/SFTP operations when -Deploy is explicitly passed (and -DryRun is not set).
#>
[CmdletBinding()]
param(
    [switch]$Deploy,
    [switch]$DryRun,
    [switch]$SkipFrontend,
    [switch]$SkipTests,
    [string]$JarPath = "target/Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar",
    [string]$RemoteJar = "/opt/aikb/app.jar"
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$IsDeployMode = [bool]$Deploy -and (-not [bool]$DryRun)

function Resolve-MavenCommand {
    $mvnw = Join-Path $RepoRoot "mvnw.cmd"
    if (Test-Path $mvnw) {
        return $mvnw
    }
    $mvnCmd = Get-Command mvn -ErrorAction SilentlyContinue
    if ($mvnCmd) {
        return $mvnCmd.Source
    }
    throw "Neither mvnw.cmd nor mvn was found."
}

function Resolve-PythonCommand {
    $pyCmd = Get-Command python -ErrorAction SilentlyContinue
    if ($pyCmd) {
        return $pyCmd.Source
    }
    throw "python executable not found on PATH."
}

function Invoke-Checked {
    param(
        [string]$Label,
        [scriptblock]$Action
    )
    Write-Host "==> $Label" -ForegroundColor Cyan
    $prevPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        & $Action
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPreference
    }
    if ($code -ne 0) {
        throw "$Label failed with exit code $code"
    }
}

$MvnExe = Resolve-MavenCommand
$PyExe = Resolve-PythonCommand

Push-Location $RepoRoot
try {
    $modeText = if ($IsDeployMode) { "DEPLOY" } else { "DRY-RUN (no SSH/network)" }
    Write-Host "=== AKB Release Pipeline [$modeText] ===" -ForegroundColor Yellow

    if (-not $SkipTests) {
        Invoke-Checked "Backend offline unit tests (test-offline.py)" {
            & $PyExe -B -X utf8 scripts/test-offline.py --maven $MvnExe
        }
        Invoke-Checked "Python script unit tests (scripts/tests)" {
            & $PyExe -B -X utf8 -m unittest discover -s scripts/tests -v
        }
    } else {
        Write-Host "==> Skipping backend & Python tests (-SkipTests)" -ForegroundColor DarkYellow
    }

    if (-not $SkipFrontend) {
        Invoke-Checked "Frontend build (npm run build)" {
            Push-Location (Join-Path $RepoRoot "frontend")
            try {
                & npm run build
            } finally {
                Pop-Location
            }
        }
    } else {
        Write-Host "==> Skipping frontend build (-SkipFrontend)" -ForegroundColor DarkYellow
    }

    Invoke-Checked "Maven clean package (-o -B -DskipTests)" {
        & $MvnExe -o -B clean package -DskipTests
    }

    $ResolvedJar = if ([System.IO.Path]::IsPathRooted($JarPath)) {
        $JarPath
    } else {
        Join-Path $RepoRoot $JarPath
    }
    if (-not (Test-Path $ResolvedJar)) {
        throw "Built JAR not found at: $ResolvedJar"
    }

    Invoke-Checked "JAR zero-leak & hygiene inspection (zipfile)" {
        $pyCheck = @'
import sys, zipfile

jar_path = sys.argv[1]
forbidden_names = {
    "application-local.properties",
    "application-local.properties.example",
}
required_entries = {
    "BOOT-INF/classes/application.properties",
    "BOOT-INF/classes/application-prod.properties",
}

leaks = []
testng_hits = []
entries = set()

with zipfile.ZipFile(jar_path, "r") as zf:
    for info in zf.infolist():
        name = info.filename
        entries.add(name)
        base = name.rsplit("/", 1)[-1]
        if base in forbidden_names or name.startswith("BOOT-INF/classes/application-local.properties"):
            leaks.append(name)
        if name.startswith("BOOT-INF/lib/") and "testng" in base.lower():
            testng_hits.append(name)

missing = sorted(required_entries - entries)
if leaks:
    print(f"ERROR: Forbidden local config entries found in JAR: {leaks}", file=sys.stderr)
    sys.exit(1)
if testng_hits:
    print(f"ERROR: Unexpected testng JAR found in BOOT-INF/lib: {testng_hits}", file=sys.stderr)
    sys.exit(1)
if missing:
    print(f"ERROR: Required config entries missing from JAR: {missing}", file=sys.stderr)
    sys.exit(1)

print(f"JAR inspection passed: {len(entries)} entries, 0 leaks, 0 testng JARs.")
'@
        $pyCheck | & $PyExe -B -X utf8 - $ResolvedJar
    }

    $jarInfo = Get-Item $ResolvedJar
    $sha256 = (Get-FileHash -Path $ResolvedJar -Algorithm SHA256).Hash.ToLowerInvariant()

    Write-Host ""
    Write-Host "=== Release Manifest ===" -ForegroundColor Green
    Write-Host ("  Mode     : {0}" -f $modeText)
    Write-Host ("  JAR Path : {0}" -f $ResolvedJar)
    Write-Host ("  Size     : {0:N0} bytes" -f $jarInfo.Length)
    Write-Host ("  SHA256   : {0}" -f $sha256)
    Write-Host ("  Tests    : {0}" -f $(if ($SkipTests) { "SKIPPED (-SkipTests)" } else { "PASSED" }))
    Write-Host ("  Frontend : {0}" -f $(if ($SkipFrontend) { "SKIPPED (-SkipFrontend)" } else { "BUILT" }))

    if (-not $IsDeployMode) {
        Write-Host "Dry-run complete. Re-run with -Deploy to push to remote host." -ForegroundColor Cyan
        exit 0
    }

    # Explicit -Deploy mode: validate required credentials from environment only
    if ([string]::IsNullOrWhiteSpace($env:DEPLOY_HOST) -or [string]::IsNullOrWhiteSpace($env:DEPLOY_PASSWORD)) {
        Write-Error "DEPLOY_HOST and DEPLOY_PASSWORD environment variables must be set when using -Deploy."
        exit 1
    }

    $RemoteNewJar = "$RemoteJar.new"
    $Timestamp = Get-Date -Format "yyyyMMddHHmmss"
    $RemoteBakJar = "$RemoteJar.bak.$Timestamp"

    Invoke-Checked "Upload new JAR to $RemoteNewJar" {
        & $PyExe -B -X utf8 scripts/deploy.py put $ResolvedJar $RemoteNewJar
    }

    $deployCmd = "set -euo pipefail; if [ -f '$RemoteJar' ]; then cp -p '$RemoteJar' '$RemoteBakJar'; fi; mv -f '$RemoteNewJar' '$RemoteJar'; systemctl restart aikb"
    $rolledBack = $false

    try {
        Invoke-Checked "Backup old JAR, atomic swap, and restart aikb" {
            & $PyExe -B -X utf8 scripts/deploy.py cmd $deployCmd
        }

        Write-Host "==> Polling remote /actuator/health..." -ForegroundColor Cyan
        $healthy = $false
        $healthCheckCmd = "python3 -c ""import json, urllib.request; d=json.loads(urllib.request.urlopen('http://127.0.0.1:8080/actuator/health', timeout=5).read().decode()); assert d.get('status')=='UP'"""
        for ($attempt = 1; $attempt -le 20; $attempt++) {
            $prevPref = $ErrorActionPreference
            $ErrorActionPreference = "Continue"
            try {
                & $PyExe -B -X utf8 scripts/deploy.py cmd $healthCheckCmd *> $null
                $healthExit = $LASTEXITCODE
            } finally {
                $ErrorActionPreference = $prevPref
            }
            if ($healthExit -eq 0) {
                $healthy = $true
                break
            }
            Start-Sleep -Seconds 3
        }

        if (-not $healthy) {
            throw "Remote /actuator/health did not report UP within 60s."
        }
        Write-Host "Remote /actuator/health is UP. Deployment succeeded." -ForegroundColor Green
    } catch {
        Write-Warning "Deployment failed ($($_.Exception.Message)). Attempting automatic rollback..."
        $rollbackCmd = "set -euo pipefail; if [ -f '$RemoteBakJar' ]; then mv -f '$RemoteBakJar' '$RemoteJar'; systemctl restart aikb; echo 'Rolled back to $RemoteBakJar'; else echo 'No backup JAR found at $RemoteBakJar' >&2; exit 1; fi"
        & $PyExe -B -X utf8 scripts/deploy.py cmd $rollbackCmd
        $rolledBack = ($LASTEXITCODE -eq 0)
        if ($rolledBack) {
            Write-Warning "Rollback completed and aikb restarted."
        } else {
            Write-Error "Automatic rollback FAILED. Manual intervention required on remote host."
        }
        exit 1
    }
} catch {
    Write-Error $_
    exit 1
} finally {
    Pop-Location
}
