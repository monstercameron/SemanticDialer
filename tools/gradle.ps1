# Runs Gradle for the Android project, one build at a time, so that several people or agents can
# share it safely.   .\tools\gradle.ps1 :app:assembleDebug
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'android-env.ps1')
$mutex = [Threading.Mutex]::new($false, 'Local\SmartDialerGradle')
try {
    # Several people or agents may be queued, so wait generously.
    try { $held = $mutex.WaitOne([TimeSpan]::FromMinutes(60)) }
    catch [Threading.AbandonedMutexException] { $held = $true }
    if (-not $held) { throw 'Timed out waiting for another build.' }
    try {
        $project = Join-Path (Split-Path $PSScriptRoot -Parent) 'android'
        & (Join-Path $project 'gradlew.bat') -p $project @args --console=plain
        $code = $LASTEXITCODE
    } finally { $mutex.ReleaseMutex() }
} finally { $mutex.Dispose() }
exit $code
