# Local learning mode, Windows PowerShell 5+. Does not build or migrate any database.
# powershell -NoProfile -ExecutionPolicy Bypass -File scripts/start-learning-local.ps1 [-DryRun] [-EnableFeedbackHistory]
# Requires an existing MySQL on 127.0.0.1:3306, a configured local profile,
# a current packaged jar, frontend node_modules, and Redis (existing WSL Ubuntu supported).
# DashVector and MCP are disabled for this mode; existing chapter snapshots use MySQL + LLM.
param(
    [string]$ProjectRoot = (Split-Path -Parent $PSScriptRoot),
    [ValidateRange(1024, 65535)][int]$BackendPort = 56382,
    [ValidateRange(1024, 65535)][int]$FrontendPort = 5173,
    [string]$WslDistribution = 'Ubuntu-24.04',
    [switch]$EnableFeedback,
    [switch]$EnableFeedbackHistory,
    [switch]$DryRun
)

function Resolve-LearningLocalExecutable {
    param([string]$Name)
    $command = @(Get-Command $Name -CommandType Application -ErrorAction Stop)[0]
    if (-not (Test-Path -LiteralPath $command.Source -PathType Leaf)) { throw 'Runtime executable unavailable.' }
    return $command.Source
}

function Join-LearningLocalArguments {
    param([string[]]$Arguments)
    $quoted = foreach ($argument in $Arguments) {
        if ($null -eq $argument -or $argument -match '["\r\n]') { throw 'Unsafe command argument.' }
        # Arguments below never end in a backslash; Windows CRT otherwise treats it as escaping the quote.
        if ($argument.EndsWith('\')) { throw 'Unsafe trailing command escape.' }
        '"' + $argument + '"'
    }
    return ($quoted -join ' ')
}

function New-LearningLocalWslArguments {
    param([string]$Distribution)
    # wsl.exe's dispatcher retains quotes here: quoted flags become a Linux command,
    # and a quoted distro name is looked up including the literal quotes.
    if ($Distribution -notmatch '^[A-Za-z0-9][A-Za-z0-9_.-]*$') {
        throw 'This WSL launcher requires a simple distribution name; start Redis manually for other names.'
    }
    return ('-d ' + $Distribution + ' -u root -- sleep 86400')
}

function New-LearningLocalPlan {
    param([string]$ProjectRoot, [int]$BackendPort, [int]$FrontendPort, [switch]$EnableFeedback, [switch]$EnableFeedbackHistory)
    $projectPath = [IO.Path]::GetFullPath($ProjectRoot).TrimEnd('\', '/')
    $jar = Join-Path $projectPath 'target/Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar'
    $vite = Join-Path $projectPath 'frontend/node_modules/vite/bin/vite.js'
    $sourceConfig = ([Uri]((Join-Path $projectPath 'src/main/resources') + '/')).AbsoluteUri
    $feedbackFlag = if ($EnableFeedback -or $EnableFeedbackHistory) { 'true' } else { 'false' }
    $historyFlag = if ($EnableFeedbackHistory) { 'true' } else { 'false' }
    return [pscustomobject]@{
        ProjectRoot = $projectPath
        Jar = $jar
        Vite = $vite
        BackendUrl = "http://127.0.0.1:$BackendPort"
        FrontendUrl = "http://127.0.0.1:$FrontendPort"
        BackendArguments = @('-jar', $jar, '--spring.profiles.active=local',
            ('--spring.config.additional-location=' + $sourceConfig), '--server.address=127.0.0.1',
            "--server.port=$BackendPort", '--learning.records.enabled=true', '--learning.criteria.enabled=true',
            "--learning.feedback.enabled=$feedbackFlag",
            "--learning.feedback.history.enabled=$historyFlag",
            '--spring.datasource.url=jdbc:mysql://127.0.0.1:3306/ai_knowledge_base',
            '--spring.data.redis.host=127.0.0.1', '--spring.data.redis.port=6379',
            '--dashvector.endpoint=disabled', '--dashvector.api-key=disabled', '--spring.ai.mcp.server.enabled=false')
        FrontendArguments = @($vite, '--host', '127.0.0.1', '--port', "$FrontendPort", '--strictPort')
    }
}

function Test-LearningLocalTcp {
    param([int]$Port)
    $client = [Net.Sockets.TcpClient]::new()
    try {
        $connection = $client.ConnectAsync('127.0.0.1', $Port)
        return ($connection.Wait(500) -and $client.Connected)
    } catch { return $false } finally { $client.Dispose() }
}

function Test-LearningLocalProcessIdentity {
    param($ProcessInfo, [int]$ProcessId, [string]$Executable, [string[]]$RequiredArguments)
    if ($null -eq $ProcessInfo -or $ProcessInfo.ProcessId -ne $ProcessId -or
        [string]::IsNullOrWhiteSpace($ProcessInfo.ExecutablePath) -or
        [string]::IsNullOrWhiteSpace($ProcessInfo.CommandLine)) { return $false }
    if (-not [string]::Equals([IO.Path]::GetFullPath($ProcessInfo.ExecutablePath),
            [IO.Path]::GetFullPath($Executable), [StringComparison]::OrdinalIgnoreCase)) { return $false }
    $commandLine = $ProcessInfo.CommandLine.Replace('/', '\')
    foreach ($argument in $RequiredArguments) {
        $pattern = '(^|[\s"])' + [regex]::Escape($argument.Replace('/', '\')) + '($|[\s"])'
        if ($commandLine -notmatch $pattern) { return $false }
    }
    return $true
}

function Get-LearningLocalKnownListener {
    param([int]$Port, [string]$Executable, [string[]]$RequiredArguments)
    $listeners = @(Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue)
    if ($listeners.Count -eq 0) { return $null }
    $knownProcessId = $null
    foreach ($listener in $listeners) {
        if ($listener.LocalAddress -notin @('127.0.0.1', '::1') -or
            ($null -ne $knownProcessId -and $knownProcessId -ne $listener.OwningProcess)) {
            throw 'Occupied port is not one verified loopback process.'
        }
        $processInfo = Get-CimInstance Win32_Process -Filter ('ProcessId=' + $listener.OwningProcess) -ErrorAction Stop
        if (-not (Test-LearningLocalProcessIdentity -ProcessInfo $processInfo -ProcessId $listener.OwningProcess -Executable $Executable -RequiredArguments $RequiredArguments)) {
            throw 'Occupied port belongs to an unrecognized service; it was left running.'
        }
        $knownProcessId = [int]$listener.OwningProcess
    }
    return (Get-Process -Id $knownProcessId -ErrorAction Stop)
}

function Assert-LearningLocalStatePath {
    param([string]$ProjectRoot)
    $projectPath = [IO.Path]::GetFullPath($ProjectRoot).TrimEnd('\', '/')
    $stateRoot = Join-Path $projectPath 'target/local-learning'
    foreach ($path in @($projectPath, (Join-Path $projectPath 'target'), $stateRoot, (Join-Path $stateRoot 'state.json'))) {
        if (Test-Path -LiteralPath $path) {
            $item = Get-Item -LiteralPath $path -Force -ErrorAction Stop
            if (($item.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0) { throw 'State path uses an unsafe redirect.' }
        }
    }
    return $stateRoot
}

function Test-LearningLocalHttp {
    param([string]$Url, [ValidateSet('Backend', 'Frontend')][string]$Kind)
    try {
        $response = Invoke-WebRequest -Uri $Url -UseBasicParsing -TimeoutSec 3 -MaximumRedirection 0 -ErrorAction Stop
        if ($response.StatusCode -ne 200) { return $false }
        $content = if ($response.Content -is [byte[]]) { [Text.Encoding]::UTF8.GetString($response.Content) } else { [string]$response.Content }
        if ($Kind -eq 'Backend') { return (($content | ConvertFrom-Json).status -eq 'UP') }
        return ($content -match '<div\s+id="app"' -and $content -match '/src/main\.ts' -and
            $content -match '<title>[^<]*Distilled')
    } catch { return $false }
}

function Save-LearningLocalState {
    param([string]$StateRoot, [hashtable]$State)
    $State | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $StateRoot 'state.json') -Encoding UTF8
}

function Get-LearningLocalProcessState {
    param($Process, [string]$Executable)
    return @{ ProcessId = $Process.Id; Executable = $Executable; StartTimeUtc = $Process.StartTime.ToUniversalTime().ToString('o') }
}

function Start-LearningLocalFrontend {
    param([hashtable]$Options, [string]$BackendUrl)
    $previousProxy = [Environment]::GetEnvironmentVariable('VITE_DEV_PROXY_TARGET', 'Process')
    try {
        [Environment]::SetEnvironmentVariable('VITE_DEV_PROXY_TARGET', $BackendUrl, 'Process')
        return (Start-Process @Options)
    } finally {
        [Environment]::SetEnvironmentVariable('VITE_DEV_PROXY_TARGET', $previousProxy, 'Process')
    }
}

function Wait-LearningLocalReady {
    param([int]$Port, [string]$Executable, [string[]]$RequiredArguments, [string]$Url,
        [ValidateSet('Backend', 'Frontend')][string]$Kind, [int]$ProcessId, [int]$TimeoutSeconds)
    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    while ([DateTime]::UtcNow -lt $deadline) {
        if ($null -eq (Get-Process -Id $ProcessId -ErrorAction SilentlyContinue)) { throw 'Started service exited before readiness.' }
        $listener = Get-LearningLocalKnownListener -Port $Port -Executable $Executable -RequiredArguments $RequiredArguments
        if ($null -ne $listener -and $listener.Id -ne $ProcessId) { throw 'Another process occupied the intended port.' }
        if ($null -ne $listener -and (Test-LearningLocalHttp -Url $Url -Kind $Kind)) { return }
        Start-Sleep -Milliseconds 500
    }
    throw 'Service readiness timed out; existing processes were left running.'
}

function Invoke-LearningLocalStart {
    param([string]$ProjectRoot, [int]$BackendPort, [int]$FrontendPort, [string]$WslDistribution, [switch]$DryRun, [switch]$EnableFeedback, [switch]$EnableFeedbackHistory)
    $ErrorActionPreference = 'Stop'
    $stage = 'prerequisites'
    $runLogs = $null
    try {
        if ($BackendPort -eq $FrontendPort -or $BackendPort -in @(3306, 6379) -or $FrontendPort -in @(3306, 6379)) {
            throw 'Application ports must be separate from MySQL and Redis.'
        }
        $plan = New-LearningLocalPlan -ProjectRoot $ProjectRoot -BackendPort $BackendPort -FrontendPort $FrontendPort -EnableFeedback:$EnableFeedback -EnableFeedbackHistory:$EnableFeedbackHistory
        if (-not (Test-Path -LiteralPath $plan.Jar -PathType Leaf)) {
            Write-Host 'Package the current backend first, from the project directory: mvn -o -DskipTests package'
            throw 'Backend jar missing.'
        }
        if (-not (Test-Path -LiteralPath $plan.Vite -PathType Leaf)) {
            Write-Host 'Install frontend dependencies first, from frontend: npm ci'
            throw 'Frontend dependencies missing.'
        }
        if (-not (Test-Path -LiteralPath (Join-Path $plan.ProjectRoot 'src/main/resources/application-local.properties') -PathType Leaf)) {
            Write-Host 'Configure the ignored application-local.properties from its example first; this script never creates or displays it.'
            throw 'Local configuration missing.'
        }
        $java = Resolve-LearningLocalExecutable 'java.exe'
        $node = Resolve-LearningLocalExecutable 'node.exe'
        $backendArguments = Join-LearningLocalArguments $plan.BackendArguments
        $frontendArguments = Join-LearningLocalArguments $plan.FrontendArguments
        Write-Host 'Local learning mode: packaged backend + source local configuration; DashVector and MCP disabled.'
        Write-Host ('Backend: ' + $plan.BackendUrl)
        Write-Host ('Frontend: ' + $plan.FrontendUrl)
        if ($DryRun) {
            Write-Host ('DryRun backend: "' + $java + '" ' + $backendArguments)
            Write-Host ('DryRun frontend (working directory frontend): "' + $node + '" ' + $frontendArguments)
            Write-Host ('DryRun Redis: if 6379 is unavailable, require existing WSL distribution "' + $WslDistribution + '"; hold root sleep 86400 in a hidden process.')
            Write-Host 'DryRun only; no processes, directories, configuration, or database changes.'
            return 0
        }
        $stage = 'existing listener identity'
        $backend = Get-LearningLocalKnownListener -Port $BackendPort -Executable $java -RequiredArguments $plan.BackendArguments
        $frontend = Get-LearningLocalKnownListener -Port $FrontendPort -Executable $node -RequiredArguments @($plan.Vite)
        if ($null -ne $frontend -and -not (Test-LearningLocalHttp -Url $plan.FrontendUrl -Kind Frontend)) {
            throw 'Existing project frontend did not match the page marker; it was left running.'
        }
        $stage = 'MySQL availability'
        if (-not (Test-LearningLocalTcp 3306)) {
            Write-Host 'Start your existing local MySQL manually, then retry. This script does not start or stop MySQL.'
            throw 'Local MySQL is not listening.'
        }
        $stateRoot = Assert-LearningLocalStatePath $plan.ProjectRoot
        $state = @{ BackendUrl = $plan.BackendUrl; FrontendUrl = $plan.FrontendUrl }
        $stage = 'Redis availability'
        $wsl = $null
        if (-not (Test-LearningLocalTcp 6379)) {
            $wsl = Resolve-LearningLocalExecutable 'wsl.exe'
            $installedDistributions = @(& $wsl '--list' '--quiet' 2>$null | ForEach-Object { $_.Replace([string][char]0, '').Trim() })
            if ($LASTEXITCODE -ne 0 -or $WslDistribution -notin $installedDistributions) {
                Write-Host 'Redis is unavailable. Start Redis manually or use an already installed WSL Ubuntu-24.04 distribution.'
                throw 'No permitted installed WSL distribution for Redis.'
            }
        }
        New-Item -ItemType Directory -Path $stateRoot -Force > $null
        $runLogs = Join-Path $stateRoot ([Guid]::NewGuid().ToString('N'))
        New-Item -ItemType Directory -Path $runLogs > $null
        if ($null -ne $wsl) {
            $keeperArguments = New-LearningLocalWslArguments -Distribution $WslDistribution
            $keeperOptions = @{ FilePath=$wsl; ArgumentList=$keeperArguments; WindowStyle='Hidden'; PassThru=$true;
                RedirectStandardOutput=(Join-Path $runLogs 'wsl.out.log'); RedirectStandardError=(Join-Path $runLogs 'wsl.err.log') }
            $keeper = Start-Process @keeperOptions
            $state.WslKeeper = Get-LearningLocalProcessState -Process $keeper -Executable $wsl
            Save-LearningLocalState -StateRoot $stateRoot -State $state
            $redisDeadline = [DateTime]::UtcNow.AddSeconds(20)
            while (-not (Test-LearningLocalTcp 6379) -and [DateTime]::UtcNow -lt $redisDeadline) {
                if ($keeper.HasExited) { throw 'WSL keepalive exited; Redis was not started.' }
                Start-Sleep -Milliseconds 500
            }
            if (-not (Test-LearningLocalTcp 6379)) {
                Write-Host 'WSL is awake but Redis is not listening; start Redis inside that distribution and retry.'
                throw 'Redis readiness timed out.'
            }
        }
        $stage = 'backend startup'
        if ($null -ne $backend -and -not (Test-LearningLocalHttp -Url ($plan.BackendUrl + '/actuator/health') -Kind Backend)) {
            throw 'Existing project backend is not healthy; it was left running.'
        }
        if ($null -eq $backend) {
            $backendOptions = @{ FilePath=$java; ArgumentList=$backendArguments; WorkingDirectory=$plan.ProjectRoot;
                WindowStyle='Hidden'; PassThru=$true; RedirectStandardOutput=(Join-Path $runLogs 'backend.out.log');
                RedirectStandardError=(Join-Path $runLogs 'backend.err.log') }
            $backend = Start-Process @backendOptions
            $state.Backend = Get-LearningLocalProcessState -Process $backend -Executable $java
            Save-LearningLocalState -StateRoot $stateRoot -State $state
            Wait-LearningLocalReady -Port $BackendPort -Executable $java -RequiredArguments @('-jar', $plan.Jar) -Url ($plan.BackendUrl + '/actuator/health') -Kind Backend -ProcessId $backend.Id -TimeoutSeconds 50
        } else { Write-Host 'Reusing verified project backend.' }
        $state.Backend = Get-LearningLocalProcessState -Process $backend -Executable $java
        Save-LearningLocalState -StateRoot $stateRoot -State $state
        $stage = 'frontend startup'
        if ($null -eq $frontend) {
            $frontendOptions = @{ FilePath=$node; ArgumentList=$frontendArguments; WorkingDirectory=(Join-Path $plan.ProjectRoot 'frontend');
                WindowStyle='Hidden'; PassThru=$true; RedirectStandardOutput=(Join-Path $runLogs 'frontend.out.log');
                RedirectStandardError=(Join-Path $runLogs 'frontend.err.log') }
            $frontend = Start-LearningLocalFrontend -Options $frontendOptions -BackendUrl $plan.BackendUrl
            $state.Frontend = Get-LearningLocalProcessState -Process $frontend -Executable $node
            Save-LearningLocalState -StateRoot $stateRoot -State $state
            Wait-LearningLocalReady -Port $FrontendPort -Executable $node -RequiredArguments @($plan.Vite) -Url $plan.FrontendUrl -Kind Frontend -ProcessId $frontend.Id -TimeoutSeconds 30
        } else { Write-Host 'Reusing verified project frontend.' }
        $state.Frontend = Get-LearningLocalProcessState -Process $frontend -Executable $node
        Save-LearningLocalState -StateRoot $stateRoot -State $state
        Write-Host 'Local services verified. Processes remain running after this command returns.'
        Write-Host 'Learning records, fixed criteria and saved feedback require their standalone migrations; sign in and check availability before generation.'
        Write-Host ('Private logs and PID state: ' + $stateRoot)
        return 0
    } catch {
        # Do not print exception messages or process command lines: runtime failures can contain secrets.
        Write-Host ('Local startup did not complete during: ' + $stage + '. No existing process was stopped.')
        if ($null -ne $runLogs) { Write-Host ('Private startup logs: ' + $runLogs) }
        return 1
    }
}

if ($MyInvocation.InvocationName -ne '.') {
    exit (Invoke-LearningLocalStart -ProjectRoot $ProjectRoot -BackendPort $BackendPort -FrontendPort $FrontendPort -WslDistribution $WslDistribution -DryRun:$DryRun -EnableFeedback:$EnableFeedback -EnableFeedbackHistory:$EnableFeedbackHistory)
}
