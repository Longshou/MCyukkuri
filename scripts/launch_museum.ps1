# Starts the Yukkuri playground (试玩场), the single in-game test world. Never compiles the mod.
# (The file and the .cmd keep their old "museum" names so the habit and the runtime config stay valid.)
#
#   launcher.cmd            generate the world when it is missing or out of date, then start the game
#   launcher.cmd -Fresh     always generate a brand-new world first (discards the old museum world)
#   launcher.cmd -Resume    keep the installed world even if the generator changed
#   launcher.cmd -Menu      open the Minecraft menu instead of the world
#   launcher.cmd -Profile   record client performance until the game closes
#   launcher.cmd -DebugRecord start with debug recording on (trace/client/logs/JFR in one session folder, 2 GiB cap)
#
# The world is built from scripts/build_museum_full.py into .local/experimental-map/museum (replaced as a whole, never
# repaired in place). The mod itself comes from the prepared CI runtime named in .local/experimental-map/museum-runtime.json
# ("runtime", "java"; optional "python" for the interpreter that has nbtlib). Source and scene inputs must match the
# selected CI commit before world generation. Command probes alone cannot detect older implementations of existing commands.
param([switch]$Menu, [switch]$Fresh, [switch]$Resume, [switch]$Profile, [switch]$DebugRecord)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$taskRoot = Join-Path $projectRoot '.local/experimental-map'
$manifestFile = Join-Path $taskRoot 'museum-runtime.json'
if (-not (Test-Path -LiteralPath $manifestFile)) { throw 'Playground runtime is missing (.local/experimental-map/museum-runtime.json). See AGENTS.md.' }
$runtimeConfig = Get-Content -LiteralPath $manifestFile -Raw | ConvertFrom-Json
$runtimeCommit = [string]$runtimeConfig.commit
if ($runtimeCommit -notmatch '^[0-9a-f]{40}$') { throw 'The playground runtime has no valid CI commit. Update it with scripts/update_museum_runtime.py.' }
& git -C $projectRoot cat-file -e "$runtimeCommit^{commit}" 2>$null
if ($LASTEXITCODE -ne 0) { throw "Cannot verify runtime commit $runtimeCommit. Fetch its Git history before starting the playground." }
# Compare what the Build is made from (its push paths): documents, tools and art sources may differ.
$push = ((Get-Content -LiteralPath (Join-Path $projectRoot '.github/workflows/build.yml') -Raw) -split '(?m)^  pull_request:')[0]
$buildInputs = @([regex]::Matches($push, "(?m)^\s+- '([^']+)'") | ForEach-Object { $_.Groups[1].Value })
if (-not $buildInputs) { throw 'The Build workflow lists no push paths; startup stopped.' }
& git -C $projectRoot diff --quiet $runtimeCommit -- $buildInputs
if ($LASTEXITCODE -eq 1) {
    throw "Playground runtime is out of date (commit $runtimeCommit, CI $($runtimeConfig.run)). Code/resources/scenes differ from this checkout. Close the playground and run scripts/update_museum_runtime.py --run <successful Build run for this checkout>. No world was regenerated and no game was started."
}
if ($LASTEXITCODE -ne 0) { throw 'Could not compare playground inputs with the selected CI commit; startup stopped.' }
$runtimeRoot = Join-Path $projectRoot $runtimeConfig.runtime
$javaExe = Join-Path $projectRoot $runtimeConfig.java
$gameRoot = Join-Path $taskRoot 'museum'
$world = 'MCyukkuri-Museum'
$logRoot = Join-Path $taskRoot 'play-museum'
New-Item -ItemType Directory -Force -Path $logRoot | Out-Null
$processFile = Join-Path $logRoot 'process.json'
if (Test-Path -LiteralPath $processFile) {
    $previous = Get-Content -LiteralPath $processFile -Raw | ConvertFrom-Json
    $existing = Get-Process -Id $previous.pid -ErrorAction SilentlyContinue
    if ($existing -and [string]$existing.StartTime.ToUniversalTime().Ticks -eq [string]$previous.startedTicks) {
        Write-Host "The playground is already running (PID $($existing.Id))."
        exit 0
    }
}
foreach ($name in @('clientRunClasspath.txt','clientRunVmArgs.txt','clientRunProgramArgs.txt','mod/META-INF/neoforge.mods.toml')) {
    if (-not (Test-Path -LiteralPath (Join-Path $runtimeRoot $name))) { throw "Missing runtime file: $name" }
}

function Find-Python {
    $candidates = @()
    if ($runtimeConfig.PSObject.Properties.Name -contains 'python') { $candidates += $runtimeConfig.python }
    $candidates += @('py', 'python')
    foreach ($candidate in $candidates) {
        $command = Get-Command $candidate -ErrorAction SilentlyContinue
        if (-not $command) { continue }
        $output = & $command.Source --version 2>&1
        if ($LASTEXITCODE -eq 0 -and "$output" -match 'Python 3') { return $command.Source }
    }
    throw 'No Python 3 found. Put "python": "<path to python.exe>" into .local/experimental-map/museum-runtime.json.'
}

$generator = Join-Path $projectRoot 'scripts/build_museum_full.py'
$worldFile = Join-Path $gameRoot ('saves/' + $world + '/level.dat')
$build = $Fresh
$python = $null
if (-not (Test-Path -LiteralPath $worldFile)) { $build = $true }
elseif (-not $Fresh -and -not $Resume) {
    $python = Find-Python
    & $python $generator --stale | Out-Null
    if ($LASTEXITCODE -ne 0) { $build = $true; Write-Host 'The playground generator changed: building a fresh world.' }
}
if ($build) {
    if (-not $python) { $python = Find-Python }
    Write-Host 'Generating the playground world (data pack and level metadata only; no compilation)...'
    & $python $generator --install
    if ($LASTEXITCODE -ne 0) { throw 'World generation failed.' }
}
if (-not (Test-Path -LiteralPath $worldFile)) { throw 'Playground save is missing.' }

if (-not $python) { $python = Find-Python }
$viewerList = Join-Path $gameRoot 'mcyukkuri-viewer/playtest.json'
$sceneCatalog = Join-Path (Split-Path -Parent $viewerList) 'scenes.json'
& $python (Join-Path $projectRoot 'scripts/playtest_list.py') --menu-json $viewerList --scenes-json $sceneCatalog
if ($LASTEXITCODE -ne 0) { throw 'Museum menu generation failed.' }

$launchTime = Get-Date
$stamp = $launchTime.ToString('yyyyMMdd-HHmmss-fff')
$debugSessionDir = $null
$stdoutLog = Join-Path $logRoot "$stamp.log"
$stderrLog = Join-Path $logRoot "$stamp.err.log"
$arguments = @(
    ('"@' + (Join-Path $runtimeRoot 'clientRunClasspath.txt') + '"'),
    ('"@' + (Join-Path $runtimeRoot 'clientRunVmArgs.txt') + '"'),
    '-Xmx6G',
    '-Dmcyukkuri.aqdiag=true',
    ('"-Dmcyukkuri.viewer=' + $viewerList + '"'),
    ('"-Dfml.modFolders=mcyukkuri%%' + (Join-Path $runtimeRoot 'mod') + '"')
)
if ($DebugRecord) {
    $debugSessionDir = (& $python (Join-Path $projectRoot 'scripts/debug_session.py') prepare --root $projectRoot --commit $runtimeCommit --run ([string]$runtimeConfig.run) --world $world --stamp $launchTime.ToString('yyyyMMdd-HHmmss') | Select-Object -Last 1).Trim()
    if ($LASTEXITCODE -ne 0 -or -not $debugSessionDir) { throw 'Could not prepare debug recording session folder.' }
    $stdoutLog = Join-Path $debugSessionDir 'stdout.log'
    $stderrLog = Join-Path $debugSessionDir 'stderr.log'
    $arguments += ('"-Dmcyukkuri.debugRecord=' + $debugSessionDir + '"')
}
$recording = $null
if ($Profile -or $DebugRecord) {
    if ($DebugRecord) {
        $recording = Join-Path $debugSessionDir 'client.jfr'
    } else {
        $recordingRoot = Join-Path $projectRoot '.local/reports/jfr'
        New-Item -ItemType Directory -Force -Path $recordingRoot | Out-Null
        $recording = Join-Path $recordingRoot "$stamp.jfr"
    }
    $arguments += @(
        '-Dmcyukkuri.clientProfile=true',
        ('"-XX:StartFlightRecording=name=mcyukkuri-client,settings=profile,dumponexit=true,maxage=30m,maxsize=256m,jdk.ClassLoad#enabled=true,jdk.ClassLoad#threshold=5ms,filename=' + $recording + '"')
    )
}
$arguments += @(
    'net.neoforged.devlaunch.Main',
    ('"@' + (Join-Path $runtimeRoot 'clientRunProgramArgs.txt') + '"'),
    '--username','LabPlayer','--width','1440','--height','900'
)
if (-not $Menu) { $arguments += @('--quickPlaySingleplayer',$world) }
$sessionFile = Join-Path $logRoot "$stamp.session.json"
# Freeze the installed runtime identity before starting; later updates must not relabel old logs.
$session = @{
    session=$stamp; startedAt=$launchTime.ToString('o'); timezone=[TimeZoneInfo]::Local.Id
    stdout=$stdoutLog; stderr=$stderrLog
    world=$world; gameRoot=$gameRoot; runtimeConfig=$runtimeConfig
}
if ($DebugRecord) {
    $session.debugRecord = $true
    $session.debugSessionDir = $debugSessionDir
}
if ($recording) { $session.jfr = $recording }
$session | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $sessionFile -Encoding utf8
$client = Start-Process -FilePath $javaExe -ArgumentList $arguments -WorkingDirectory $gameRoot -WindowStyle Normal -PassThru -RedirectStandardOutput $stdoutLog -RedirectStandardError $stderrLog
$session.pid = $client.Id
$session.startedTicks = [string]$client.StartTime.ToUniversalTime().Ticks
$session | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $sessionFile -Encoding utf8
$session | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $processFile -Encoding utf8
Write-Host "Starting the Yukkuri playground (PID $($client.Id)). First entry builds the fields (about a minute); you are teleported to the lobby when done."
Write-Host "Logs: $stdoutLog (runtime $($runtimeConfig.commit), CI $($runtimeConfig.run))"
if ($DebugRecord) { Write-Host "Debug recording session (2 GiB total cap, oldest pruned): $debugSessionDir" }
if ($recording) { Write-Host "Client recording (written when Minecraft closes): $recording" }
