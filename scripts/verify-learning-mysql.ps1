# Isolated Windows MySQL verification. Never uses an installed MySQL service.
# Usage: powershell -File scripts/verify-learning-mysql.ps1 [-DryRun] [-MySqlBin <bin>]
# MySQL 8.0.12+ Windows --no-monitor suppresses the daemon monitor subprocess:
# https://dev.mysql.com/doc/refman/8.0/en/server-options.html#option_mysqld_no-monitor
# --no-defaults still reads .mylogin.cnf; MYSQL_TEST_LOGIN_FILE isolates that too:
# https://dev.mysql.com/doc/refman/8.0/en/option-files.html
param(
    [string]$MySqlBin = 'C:/Program Files/MySQL/MySQL Server 8.0/bin',
    [switch]$DryRun,
    [ValidateSet('Learning', 'FileIndexRetry', 'SchemaBootstrap', 'MemoryDurability')][string]$Suite = 'Learning'
)

function Assert-LearningMysqlUrl {
    param([string]$Url)
    if ($Url -notmatch '^jdbc:mysql://(?:127\.0\.0\.1|localhost|\[::1\]):([0-9]+)/aikb_learning_it_[0-9a-f]{12}(?:\?[^#\r\n]*)?$') {
        throw 'URL must target a unique isolated loopback schema.'
    }
    $portNumber = [int]$Matches[1]
    if ($portNumber -lt 1 -or $portNumber -gt 65535 -or $portNumber -eq 3306) {
        throw 'Port is not an isolated MySQL port.'
    }
}

function Assert-LearningMysqlDatadir {
    param([string]$Actual, [string]$Expected)
    $actualPath = [IO.Path]::GetFullPath($Actual.Replace('/', '\')).TrimEnd('\')
    $expectedPath = [IO.Path]::GetFullPath($Expected).TrimEnd('\')
    if (-not [string]::Equals($actualPath, $expectedPath, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'The connected server has a different data directory.'
    }
}

function Assert-LearningMysqlListener {
    param([int]$Port, [int]$ProcessId)
    if ($Port -eq 3306 -or $Port -lt 1 -or $Port -gt 65535 -or $ProcessId -le 0) {
        throw 'Invalid isolated listener identity.'
    }
    $listeners = @(Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction Stop)
    if ($listeners.Count -eq 0) { throw 'No MySQL listener.' }
    foreach ($listener in $listeners) {
        if ($listener.OwningProcess -ne $ProcessId -or $listener.LocalAddress -notin @('127.0.0.1', '::1')) {
            throw 'Listener is not owned by this isolated loopback process.'
        }
    }
}

function Remove-LearningMysqlWorkspace {
    param([string]$WorkspaceRoot)
    if (-not (Test-Path -LiteralPath $WorkspaceRoot)) { return }
    $taskPath = [IO.Path]::GetFullPath((Resolve-Path -LiteralPath $WorkspaceRoot).Path).TrimEnd('\')
    $tempPath = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
    if ((Split-Path -Leaf $taskPath) -notmatch '^aikb-learning-mysql-[0-9a-f]{32}$' -or
        -not [string]::Equals((Split-Path -Parent $taskPath), $tempPath, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Cleanup rejected: path is not this kind of unique system-temp workspace.'
    }
    $items = @((Get-Item -LiteralPath $taskPath -Force)) + @(Get-ChildItem -LiteralPath $taskPath -Force -Recurse)
    foreach ($item in $items) {
        $itemPath = [IO.Path]::GetFullPath($item.FullName)
        if (($item.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0 -or
            ($itemPath -ne $taskPath -and -not $itemPath.StartsWith($taskPath + '\', [StringComparison]::OrdinalIgnoreCase))) {
            throw 'Cleanup rejected: workspace contains an unsafe path.'
        }
    }
    Remove-Item -LiteralPath $taskPath -Recurse -Force -ErrorAction Stop
}

function Read-LearningMysqlSummary {
    param([string]$LogPath)
    $summary = $null
    foreach ($line in (Get-Content -LiteralPath $LogPath -ErrorAction Stop)) {
        $line = [regex]::Replace($line, ([char]27 + '\[[0-9;]*m'), '')
        if ($line -match '^\[(?:INFO|ERROR)\]\s+Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)\s*$') {
            $summary = @{ Tests = [int]$Matches[1]; Failures = [int]$Matches[2]; Errors = [int]$Matches[3]; Skipped = [int]$Matches[4] }
        }
    }
    if ($null -eq $summary) { throw 'No Maven test summary was produced.' }
    return $summary
}

function Invoke-LearningMysqlSql {
    param([string]$Mysql, [int]$Port, [string]$Sql, [string]$OutputPath)
    # SQL (including the generated password) goes through stdin, never process arguments or public output.
    if (-not (Test-Path -LiteralPath $Mysql -PathType Leaf)) { throw 'Isolated MySQL client is unavailable.' }
    $ErrorActionPreference = 'Continue'
    $global:LASTEXITCODE = $null
    $Sql | & $Mysql '--no-defaults' '--protocol=TCP' '--host=127.0.0.1' "--port=$Port" '--user=root' '--skip-password' '--connect-timeout=2' '--batch' '--raw' '--skip-column-names' 1> $OutputPath 2> ($OutputPath + '.err')
    $clientExitCode = $global:LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($null -eq $clientExitCode -or $clientExitCode -ne 0) { throw 'Isolated MySQL setup/query failed.' }
}

function Resolve-LearningMysqlMaven {
    # Get-Command mvn can return both mvn.cmd and the Unix mvn script on Windows.
    $command = Get-Command mvn.cmd -CommandType Application -ErrorAction Stop | Select-Object -First 1
    if ($null -eq $command -or -not (Test-Path -LiteralPath $command.Source -PathType Leaf)) {
        throw 'Windows Maven launcher is unavailable.'
    }
    return $command.Source
}

function Invoke-LearningMysqlVerification {
    param([string]$MySqlBin = 'C:/Program Files/MySQL/MySQL Server 8.0/bin', [switch]$DryRun, [ValidateSet('Learning', 'FileIndexRetry', 'SchemaBootstrap', 'MemoryDurability')][string]$Suite = 'Learning')
    $ErrorActionPreference = 'Stop'
    $stage = 'preflight'
    $resultCode = 1
    $workspace = $null
    $server = $null
    $serverStartTime = $null
    $savedEnvironment = @{}
    $environmentNames = @('AIKB_LEARNING_MYSQL_URL', 'AIKB_LEARNING_MYSQL_USER', 'AIKB_LEARNING_MYSQL_PASSWORD', 'MYSQL_PWD', 'MYSQL_TEST_LOGIN_FILE')
    foreach ($name in $environmentNames) { $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
    try {
        $binaries = @{}
        foreach ($name in @('mysqld', 'mysql', 'mysqladmin')) {
            $binary = Join-Path $MySqlBin ($name + '.exe')
            if (-not (Test-Path -LiteralPath $binary -PathType Leaf)) { throw 'Required MySQL binary is unavailable.' }
            $binaries[$name] = (Resolve-Path -LiteralPath $binary).Path
        }
        $maven = Resolve-LearningMysqlMaven
        $projectRoot = Split-Path -Parent $PSScriptRoot
        # Fixed reviewed suites only; never accept caller-supplied Maven flags/test patterns.
        $selection = if ($Suite -eq 'MemoryDurability') {
            @('-Dtest=DurableMemoryMySqlIntegrationTest', '-Daikb.memory.mysql.integration=true')
        } elseif ($Suite -eq 'SchemaBootstrap') {
            @('-Dtest=SchemaBootstrapMySqlIntegrationTest', '-Daikb.schema.bootstrap.mysql.integration=true')
        } elseif ($Suite -eq 'FileIndexRetry') {
            @('-Dtest=FileIndexRetryMySqlIntegrationTest', '-Daikb.file.retry.mysql.integration=true')
        } else {
            @('-Dtest=LearningRecordMySqlIntegrationTest', '-Daikb.learning.mysql.integration=true')
        }
        $mavenArguments = @('-o', $selection[0], '-Dgroups=integration', '-DexcludedGroups=e2e,maintenance', $selection[1], 'test')
        if ($DryRun) {
            Write-Host 'DryRun: no directory, MySQL process or database will be created.'
            Write-Host ('Maven selection: ' + ($mavenArguments -join ' '))
            return 0
        }
        $stage = 'initialization'
        $runId = [Guid]::NewGuid().ToString('N')
        $workspace = Join-Path ([IO.Path]::GetTempPath()) ('aikb-learning-mysql-' + $runId)
        if (Test-Path -LiteralPath $workspace) { throw 'Unique workspace already exists.' }
        New-Item -ItemType Directory -Path $workspace > $null
        $dataDirectory = Join-Path $workspace 'data'
        $baseDirectory = Split-Path -Parent (Split-Path -Parent $binaries['mysqld'])
        [Environment]::SetEnvironmentVariable('MYSQL_PWD', $null, 'Process')
        [Environment]::SetEnvironmentVariable('MYSQL_TEST_LOGIN_FILE', (Join-Path $workspace 'absent-login-file'), 'Process')
        $initArguments = @('--no-defaults', '--no-monitor', '--initialize-insecure', ('--basedir="' + $baseDirectory + '"'), ('--datadir="' + $dataDirectory + '"'), ('--log-error="' + (Join-Path $workspace 'init.log') + '"'))
        $initialization = Start-Process -FilePath $binaries['mysqld'] -ArgumentList $initArguments -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $workspace 'init.out') -RedirectStandardError (Join-Path $workspace 'init.err')
        # Retain the native handle before waiting. PS5 can otherwise report HasExited=true but ExitCode=null.
        $initializationHandle = $initialization.Handle
        if (-not $initialization.WaitForExit(60000)) {
            Stop-Process -Id $initialization.Id -Force -ErrorAction SilentlyContinue
            throw 'Initialization timeout.'
        }
        if (-not $initialization.HasExited) { throw 'Initialization status could not be verified.' }
        if ($initialization.ExitCode -ne 0) {
            throw ('Initialization failed: exit=' + [string]$initialization.ExitCode + '; exitIsNull=' + ($null -eq $initialization.ExitCode) + '; hasExited=' + $initialization.HasExited)
        }
        $stage = 'isolated server startup'
        $reservation = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
        $reservation.Start()
        $port = $reservation.LocalEndpoint.Port
        $reservation.Stop()
        if ($port -eq 3306) { throw 'Default MySQL port was selected.' }
        $pidFile = Join-Path $workspace 'mysql.pid'
        $serverArguments = @('--no-defaults', '--no-monitor', '--bind-address=127.0.0.1', "--port=$port", '--mysqlx=OFF', ('--basedir="' + $baseDirectory + '"'), ('--datadir="' + $dataDirectory + '"'), ('--pid-file="' + $pidFile + '"'), ('--log-error="' + (Join-Path $workspace 'server.log') + '"'))
        $server = Start-Process -FilePath $binaries['mysqld'] -ArgumentList $serverArguments -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $workspace 'server.out') -RedirectStandardError (Join-Path $workspace 'server.err')
        $serverStartTime = $server.StartTime
        $ready = $false
        $deadline = [DateTime]::UtcNow.AddSeconds(45)
        while ([DateTime]::UtcNow -lt $deadline) {
            if ($server.HasExited) { throw 'Isolated server exited before readiness.' }
            $probe = [Net.Sockets.TcpClient]::new()
            try {
                $connect = $probe.ConnectAsync('127.0.0.1', $port)
                if ($connect.Wait(150) -and $probe.Connected) { $ready = $true; break }
            } catch { } finally { $probe.Dispose() }
            Start-Sleep -Milliseconds 200
        }
        if (-not $ready) { throw 'Isolated server readiness timeout.' }
        $stage = 'instance identity verification'
        Assert-LearningMysqlListener -Port $port -ProcessId $server.Id
        if ([int](Get-Content -LiteralPath $pidFile -Raw).Trim() -ne $server.Id) { throw 'Daemon PID differs from the created process.' }
        $queryOutput = Join-Path $workspace 'query.out'
        Invoke-LearningMysqlSql -Mysql $binaries['mysql'] -Port $port -Sql 'SELECT @@datadir;' -OutputPath $queryOutput
        Assert-LearningMysqlDatadir -Actual (Get-Content -LiteralPath $queryOutput -Raw).Trim() -Expected $dataDirectory
        $stage = 'unique schema and least privilege account'
        $schema = 'aikb_learning_it_' + $runId.Substring(0, 12)
        $user = 'aikb_it_' + $runId.Substring(0, 12)
        $randomBytes = New-Object byte[] 24
        $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
        try { $rng.GetBytes($randomBytes) } finally { $rng.Dispose() }
        $password = [Convert]::ToBase64String($randomBytes)
        # Never IF NOT EXISTS: an accidental reuse must fail rather than touching old data.
        $databaseCollation = if ($Suite -eq 'SchemaBootstrap') { 'utf8mb4_unicode_ci' } else { 'utf8mb4_0900_ai_ci' }
        $setupSql = 'CREATE DATABASE `{0}` CHARACTER SET utf8mb4 COLLATE {3}; CREATE USER ''{1}''@''127.0.0.1'' IDENTIFIED BY ''{2}''; GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,ALTER,DROP,INDEX,REFERENCES ON `{0}`.* TO ''{1}''@''127.0.0.1'';' -f $schema, $user, $password, $databaseCollation
        Invoke-LearningMysqlSql -Mysql $binaries['mysql'] -Port $port -Sql $setupSql -OutputPath (Join-Path $workspace 'setup.out')
        $url = "jdbc:mysql://127.0.0.1:$port/${schema}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
        Assert-LearningMysqlUrl $url
        [Environment]::SetEnvironmentVariable('AIKB_LEARNING_MYSQL_URL', $url, 'Process')
        [Environment]::SetEnvironmentVariable('AIKB_LEARNING_MYSQL_USER', $user, 'Process')
        [Environment]::SetEnvironmentVariable('AIKB_LEARNING_MYSQL_PASSWORD', $password, 'Process')
        $stage = 'Maven isolated integration test'
        $mavenLog = Join-Path $workspace 'maven.log'
        Push-Location -LiteralPath $projectRoot
        try {
            # Windows PowerShell converts native stderr into error records; retain the actual Maven exit code.
            $ErrorActionPreference = 'Continue'
            & $maven @mavenArguments *> $mavenLog
            $resultCode = $LASTEXITCODE
        } finally { $ErrorActionPreference = 'Stop'; Pop-Location }
        $summary = Read-LearningMysqlSummary $mavenLog
        Write-Host ('Tests run: {0}, Failures: {1}, Errors: {2}, Skipped: {3}' -f $summary.Tests, $summary.Failures, $summary.Errors, $summary.Skipped)
        if ($resultCode -eq 0 -and ($summary.Tests -lt 1 -or $summary.Failures -ne 0 -or $summary.Errors -ne 0 -or $summary.Skipped -ne 0)) { $resultCode = 1 }
    } catch {
        # Never print raw exceptions/SQL/Maven assertions: they may contain temporary credentials or answers.
        if ($null -ne $workspace -and (Test-Path -LiteralPath $workspace)) {
            $privateFailure = @($_.Exception.GetType().FullName, $_.Exception.Message, $_.ScriptStackTrace) -join [Environment]::NewLine
            if (-not [string]::IsNullOrEmpty($password)) { $privateFailure = $privateFailure.Replace($password, '[redacted]') }
            $privateFailure | Set-Content -LiteralPath (Join-Path $workspace 'failure.log') -Encoding UTF8
        }
        if ($resultCode -eq 0) { $resultCode = 1 }
        Write-Host ('Isolated MySQL verification failed during: ' + $stage)
    } finally {
        foreach ($name in $environmentNames) { [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process') }
        if ($null -ne $server) {
            try {
                $currentServer = Get-Process -Id $server.Id -ErrorAction SilentlyContinue
                if ($null -ne $currentServer -and $currentServer.StartTime -eq $serverStartTime -and $currentServer.Path -eq $binaries['mysqld']) {
                    Stop-Process -Id $server.Id -Force -ErrorAction Stop
                    $currentServer.WaitForExit(10000) > $null
                }
            } catch { $resultCode = 1; Write-Host 'Cleanup failed to stop the created MySQL process.' }
        }
        if ($null -ne $workspace) {
            try {
                $diagnosticsDirectory = Join-Path (Join-Path $projectRoot 'target/learning-mysql-verification') $runId
                New-Item -ItemType Directory -Path $diagnosticsDirectory -Force > $null
                # Private ignored logs only. setup/query outputs can contain credentials and are never retained.
                foreach ($logName in @('maven.log', 'init.err', 'init.log', 'failure.log', 'server.log')) {
                    $sourceLog = Join-Path $workspace $logName
                    if (Test-Path -LiteralPath $sourceLog -PathType Leaf) {
                        Copy-Item -LiteralPath $sourceLog -Destination (Join-Path $diagnosticsDirectory $logName) -Force
                    }
                }
                Write-Host ('Private diagnostics: ' + $diagnosticsDirectory)
            } catch { $resultCode = 1; Write-Host 'Private diagnostics retention failed.' }
            try { Remove-LearningMysqlWorkspace $workspace } catch { $resultCode = 1; Write-Host 'Cleanup rejected or could not remove the isolated workspace.' }
        }
    }
    if ($resultCode -eq 0) { Write-Host 'Isolated MySQL verification completed; temporary server and data removed.' }
    return $resultCode
}

if ($MyInvocation.InvocationName -ne '.') {
    exit (Invoke-LearningMysqlVerification -MySqlBin $MySqlBin -DryRun:$DryRun -Suite $Suite)
}
