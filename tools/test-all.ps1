# Runs every check there is, one step after another, and says which failed.
#   .\tools\test-all.ps1              on the computer only
#   .\tools\test-all.ps1 -Device      also the tests on a running virtual phone (emulator-5584)
#   .\tools\test-all.ps1 -Online      let Gradle download; without it nothing is fetched
# Device tests are installed with "adb install -r" and started with "am instrument". Gradle's
# connected* tasks are never used: they remove the app, with its saved data and its role as the
# default phone app.
param(
    [switch]$Device,
    [switch]$Online,
    [string]$Serial = 'emulator-5584'
)
$ErrorActionPreference = 'Stop'
$gradle = Join-Path $PSScriptRoot 'gradle.ps1'
$android = Join-Path (Split-Path $PSScriptRoot -Parent) 'android'
$failed = [Collections.Generic.List[string]]::new()
$summary = [Collections.Generic.List[string]]::new()
$network = @(if (-not $Online) { '--offline' })

function Invoke-Gradle([string]$Name, [string[]]$Tasks) {
    Write-Host "`n=== $Name ===" -ForegroundColor Cyan
    & $gradle @Tasks @network --continue
    $ok = $LASTEXITCODE -eq 0
    if (-not $ok) { $script:failed.Add($Name) }
    $script:summary.Add(('{0}: {1}' -f $Name, $(if ($ok) { 'passed' } else { 'FAILED' })))
}

# ---- Unit tests and coverage ---------------------------------------------------------------
Get-ChildItem -Path $android -Recurse -Directory -Filter test-results -ErrorAction SilentlyContinue |
    Where-Object { $_.Parent.Name -eq 'build' } | Remove-Item -Recurse -Force
Invoke-Gradle 'unit tests' @('testDebugUnitTest', 'coverageReport')

$results = @(Get-ChildItem -Path $android -Recurse -File -Filter 'TEST-*.xml' -ErrorAction SilentlyContinue |
    Where-Object { $_.FullName -match '[\\/]build[\\/]test-results[\\/]' } |
    ForEach-Object { ([xml](Get-Content -LiteralPath $_.FullName -Raw)).testsuite })
if ($results) {
    $count = { param($field) ($results | ForEach-Object { [int]$_.$field } | Measure-Object -Sum).Sum }
    $summary.Add(('  {0} tests, {1} failures, {2} errors, {3} skipped' -f
            (& $count tests), (& $count failures), (& $count errors), (& $count skipped)))
}
$coverage = Join-Path $android 'build\reports\coverage\coverage.xml'
if (Test-Path -LiteralPath $coverage) {
    # The report names a DTD that is not there, so the line is cut out before reading it.
    [xml]$jacoco = (Get-Content -LiteralPath $coverage -Raw) -replace '<!DOCTYPE[^>]*>', ''
    $line = $jacoco.report.counter | Where-Object type -EQ 'LINE'
    $total = [int]$line.covered + [int]$line.missed
    $summary.Add(('  line coverage {0:N1}% ({1} of {2}): android\build\reports\coverage\html\index.html' -f
            (100 * [int]$line.covered / $total), $line.covered, $total))
}

# ---- Module rules, internet permission, Play libraries --------------------------------------
Invoke-Gradle 'dependency checks' @('checkModuleDependencies', ':app:forbidInternetDebug',
    ':app:forbidInternetRelease', ':app:forbidInternetBenchmarkRelease', ':app:forbidInternetNonMinifiedRelease',
    # Every app module, which includes :checks:engines, the stand-in that takes in the engines.
    'checkOfflineDebug', 'checkOfflineRelease', ':app:checkOfflineBenchmarkRelease',
    ':app:checkOfflineNonMinifiedRelease')

# ---- Lint ------------------------------------------------------------------------------------
Invoke-Gradle 'lint' @(':app:lintDebug')
$lint = Join-Path $android 'app\build\reports\lint-results-debug.xml'
if (Test-Path -LiteralPath $lint) {
    $issues = @(([xml](Get-Content -LiteralPath $lint -Raw)).issues.issue)
    $bySeverity = $issues | Where-Object { $_ } | Group-Object severity | ForEach-Object { "$($_.Count) $($_.Name)" }
    $summary.Add(('  {0}: android\app\build\reports\lint-results-debug.html' -f
            $(if ($bySeverity) { $bySeverity -join ', ' } else { 'no issues' })))
}

# ---- Style (reported, and does not fail the run until the code has been formatted once) ------
Write-Host "`n=== ktlint report ===" -ForegroundColor Cyan
$ktlint = Join-Path $android 'build\reports\ktlint\ktlint.json'
if (Test-Path -LiteralPath $ktlint) { Remove-Item -LiteralPath $ktlint }
# Gradle and ktlint print every violation; keep that out of this window.
$log = Join-Path $android 'build\reports\ktlint-run.log'
New-Item -ItemType Directory -Force -Path (Split-Path $log) | Out-Null
& $gradle ktlintCheck @network --rerun *> $log
if ((Test-Path -LiteralPath $ktlint) -and (Get-Item -LiteralPath $ktlint).Length -gt 0) {
    $files = @(Get-Content -LiteralPath $ktlint -Raw | ConvertFrom-Json | Where-Object { $_ })
    $violations = ($files | ForEach-Object { @($_.errors).Count } | Measure-Object -Sum).Sum
    $line = 'ktlint: {0} violations in {1} files (android\build\reports\ktlint\ktlint.json)' -f [int]$violations, $files.Count
} else {
    $failed.Add('ktlint')
    $line = "ktlint: FAILED to run; see $log"
}
Write-Host $line
$summary.Add($line)

# ---- Builds ----------------------------------------------------------------------------------
Invoke-Gradle 'debug and release builds' @('assembleDebug', 'assembleRelease', 'assembleDebugAndroidTest',
    ':benchmark:assemble')

# ---- Tests on a virtual phone ----------------------------------------------------------------
if ($Device) {
    Write-Host "`n=== device tests on $Serial ===" -ForegroundColor Cyan
    . (Join-Path $PSScriptRoot 'android-env.ps1')
    $app = Join-Path $android 'app\build\outputs\apk\debug\app-debug.apk'
    $tests = Join-Path $android 'app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk'
    $problem = $null
    if ($failed -contains 'debug and release builds') {
        $problem = 'not run: the build failed'
    } elseif ((adb -s $Serial get-state 2>$null) -ne 'device') {
        $problem = "not run: $Serial is not connected (start it with tools\start-phone.ps1)"
    } else {
        foreach ($apk in $app, $tests) {
            # -r keeps the app's data. If this fails, do not uninstall; find out why.
            $installed = adb -s $Serial install -r $apk 2>&1 | Out-String
            if ($LASTEXITCODE -ne 0 -or $installed -notmatch 'Success') {
                $problem = "install failed: $($installed.Trim())"
                break
            }
        }
    }
    if (-not $problem) {
        try {
            $output = adb -s $Serial shell am instrument -w --no-window-animation `
                dev.smartdialer.test/androidx.test.runner.AndroidJUnitRunner 2>&1 | Out-String
            Write-Host $output
            $log = Join-Path $android 'app\build\reports\instrumented.txt'
            New-Item -ItemType Directory -Force -Path (Split-Path $log) | Out-Null
            Set-Content -LiteralPath $log -Value $output
            # The exit code says nothing about the tests, so read the output.
            if ($output -match 'OK \((\d+) tests?\)' -and $output -notmatch 'FAILURES|Process crashed') {
                $summary.Add("device tests: passed ($($Matches[1]))")
            } elseif ($output -match 'Tests run: (\d+),\s+Failures: (\d+)') {
                $problem = "$($Matches[2]) of $($Matches[1]) failed (android\app\build\reports\instrumented.txt)"
            } else {
                $problem = 'did not finish (android\app\build\reports\instrumented.txt)'
            }
        } finally {
            adb -s $Serial shell am force-stop dev.smartdialer
        }
    }
    if ($problem) {
        $failed.Add('device tests')
        $summary.Add("device tests: FAILED, $problem")
    }
}

Write-Host "`n=== summary ===" -ForegroundColor Cyan
$summary | ForEach-Object { Write-Host $_ }
if ($failed.Count) {
    Write-Host "Failed: $($failed -join ', ')" -ForegroundColor Red
    exit 1
}
Write-Host 'All steps passed.' -ForegroundColor Green
exit 0
