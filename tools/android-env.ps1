# Points this PowerShell session at the Android tools. Changes nothing permanently.
# Use it as:  . .\tools\android-env.ps1

$devRoot = Join-Path $env:LOCALAPPDATA 'Programs\android-dev'
$jdk = Get-ChildItem -LiteralPath (Join-Path $devRoot 'jdk') -Directory | Sort-Object Name | Select-Object -Last 1
if (-not $jdk) { throw "No JDK found under $devRoot\jdk" }

$env:JAVA_HOME = $jdk.FullName
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$env:Path = @(
    (Join-Path $env:JAVA_HOME 'bin')
    (Join-Path $env:ANDROID_HOME 'cmdline-tools\latest\bin')
    (Join-Path $env:ANDROID_HOME 'platform-tools')
    $env:Path
) -join ';'
