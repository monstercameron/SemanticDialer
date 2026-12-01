# Shuts down every running virtual phone, including its window.
. (Join-Path $PSScriptRoot 'android-env.ps1')

# Ask each phone to shut down cleanly first.
adb devices | Select-String -Pattern '^(emulator-\d+)\s+device' | ForEach-Object {
    adb -s $_.Matches[0].Groups[1].Value emu kill | Out-Null
}
Start-Sleep -Seconds 5

# Then close anything from the emulator folder that is still running.
$folder = Join-Path $env:ANDROID_HOME 'emulators'
Get-Process -Name 'emulator', 'qemu-system-aarch64', 'fishtank', 'netsimd' -ErrorAction SilentlyContinue |
    Where-Object { $_.Path -and $_.Path.StartsWith($folder, [StringComparison]::OrdinalIgnoreCase) } |
    Stop-Process -Force
'Virtual phones stopped.'
