# Starts a virtual phone in its own window.
#   .\tools\start-phone.ps1                 (OnePlus 15)
#   .\tools\start-phone.ps1 Fold8_open
param(
    [ValidateSet('OnePlus_15', 'Fold8_closed', 'Fold8_open', 'RedMagic_12_Pro')]
    [string]$Phone = 'OnePlus_15'
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'android-env.ps1')
$emulator = Join-Path $env:ANDROID_HOME 'emulators\latest\emulator.exe'
if (-not (Test-Path -LiteralPath $emulator)) { throw 'The preview emulator is not installed. Run tools\setup-android.ps1.' }

$logs = Join-Path $env:LOCALAPPDATA 'Programs\android-dev\logs'
New-Item -ItemType Directory -Force -Path $logs | Out-Null
# Windows on this PC refuses the emulator's default connection port (5555), so each phone gets
# its own port pair. adb shows them as emulator-5584, emulator-5586 and so on.
$port = @{ OnePlus_15 = 5584; Fold8_closed = 5586; Fold8_open = 5588; RedMagic_12_Pro = 5590 }[$Phone]
$process = Start-Process -FilePath $emulator -ArgumentList '-avd', $Phone, '-port', $port, '-no-metrics' -PassThru `
    -RedirectStandardOutput (Join-Path $logs "$Phone.out.log") -RedirectStandardError (Join-Path $logs "$Phone.err.log")
"Starting $Phone (process $($process.Id)). Logs: $logs"
