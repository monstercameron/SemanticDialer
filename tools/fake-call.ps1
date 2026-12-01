# Makes a virtual phone ring, or ends that pretend call.
#   .\tools\fake-call.ps1                 (rings from 5550134)
#   .\tools\fake-call.ps1 4155550112
#   .\tools\fake-call.ps1 4155550112 -End
# With several virtual phones open, check which one rings.
param(
    [ValidatePattern('^\+?\d{3,15}$')][string]$Number = '5550134',
    [switch]$End
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'android-env.ps1')
$netsim = Join-Path $env:ANDROID_HOME 'emulators\latest\bin\netsim.exe'
$action = if ($End) { 'cancel' } else { 'call' }
& $netsim gsm $action $Number
