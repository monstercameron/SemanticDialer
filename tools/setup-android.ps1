# Installs Google's Android tools for this Windows ARM64 PC. Safe to run again: it skips what is
# already there. Run it yourself: it asks you to accept Google's terms before downloading.

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
. (Join-Path $PSScriptRoot 'android-env.ps1')
$sdk = $env:ANDROID_HOME
$android = Join-Path $sdk 'cmdline-tools\latest\bin\android.exe'

function Test-Package([string]$path) {
    Test-Path -LiteralPath (Join-Path $sdk ($path -replace '/', '\'))
}

function Install-Package([string]$path, [switch]$Canary) {
    $extra = @(); if ($Canary) { $extra += '--canary' }
    & $android --no-metrics "--sdk=$sdk" sdk install @extra $path
    if ($LASTEXITCODE -ne 0) { throw "Installing $path failed ($LASTEXITCODE)." }
}

$standard = 'platform-tools', 'build-tools/37.0.0', 'platforms/android-37.0',
    'system-images/android-37.0/default/arm64-v8a'
$needTools = -not (Test-Path -LiteralPath $android)
$missing = @($standard | Where-Object { -not (Test-Package $_) })

# 1. Standard tools, under the Android SDK terms.
if ($needTools -or $missing) {
    Write-Host 'This downloads Google Android tools from dl.google.com.'
    Write-Host 'Terms: https://developer.android.com/studio/terms'
    if ((Read-Host 'Type "yes" if you have read and accept those terms') -ne 'yes') {
        Write-Host 'Nothing was downloaded.'; return
    }
}
if ($needTools) {
    # Checked against the checksum in Google's package list.
    $file = 'commandlinetools-win-16111833_latest.zip'
    $work = Join-Path ([IO.Path]::GetTempPath()) ('android-tools-' + [guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $work | Out-Null
    $zip = Join-Path $work $file
    Write-Host 'Downloading the command-line tools (155 MB)...'
    Invoke-WebRequest -Uri "https://dl.google.com/android/repository/$file" -OutFile $zip
    if ((Get-FileHash -LiteralPath $zip -Algorithm SHA1).Hash -ne '57d04f2d75eb8e8fffc5000a987e5de4b5a63e9d') {
        throw 'Checksum mismatch. Stopping.'
    }
    Expand-Archive -LiteralPath $zip -DestinationPath (Join-Path $work 'out')
    New-Item -ItemType Directory -Force -Path (Join-Path $sdk 'cmdline-tools') | Out-Null
    Move-Item -LiteralPath (Join-Path $work 'out\cmdline-tools') -Destination (Join-Path $sdk 'cmdline-tools\latest')
    Remove-Item -LiteralPath $work -Recurse -Force
}
foreach ($package in $missing) { Install-Package $package }

# 2. The preview emulator for Windows ARM64, which has its own license.
if (Test-Path -LiteralPath (Join-Path $sdk 'emulators\latest')) {
    Write-Host 'The preview emulator is already installed.'
} else {
    Write-Host ''
    Write-Host 'Next: the Android Emulator PREVIEW (about 249 MB), from the developer channel.'
    Write-Host 'It has a separate license. Google warns that preview software may contain defects'
    Write-Host 'that can damage computers, devices and data.'
    Write-Host "Read it here: $(Join-Path $PSScriptRoot 'licenses\android-sdk-preview-license.txt')"
    if ((Read-Host 'Type "yes" if you have read and accept the preview license') -ne 'yes') {
        Write-Host 'The preview emulator was not installed.'; return
    }
    Install-Package 'emulators/latest' -Canary
}

Write-Host ''
& $android --no-metrics "--sdk=$sdk" sdk list
Write-Host ''
Write-Host 'Done. Tell Claude it has finished.'
