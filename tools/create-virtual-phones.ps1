# Creates virtual phones matching the target screens. Google's usual tools need the x64 emulator,
# so the definition files are written directly. Screen densities are estimates (see
# mockup/src/devices.js). Existing virtual phones are left alone.

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'android-env.ps1')
$image = 'system-images\android-37.0\default\arm64-v8a'
if (-not (Test-Path -LiteralPath (Join-Path $env:ANDROID_HOME $image))) { throw "Missing system image: $image" }

$phones = @(
    @{ name = 'OnePlus_15'; label = 'OnePlus 15'; w = 1272; h = 2772; dpi = 480 }
    @{ name = 'Fold8_closed'; label = 'Galaxy Z Fold 8 closed'; w = 1248; h = 1972; dpi = 420 }
    @{ name = 'Fold8_open'; label = 'Galaxy Z Fold 8 open'; w = 2448; h = 1848; dpi = 420 }
    @{ name = 'RedMagic_12_Pro'; label = 'RedMagic 12 Pro'; w = 1216; h = 2688; dpi = 480 }
)

$root = Join-Path $HOME '.android\avd'
New-Item -ItemType Directory -Force -Path $root | Out-Null

foreach ($phone in $phones) {
    $folder = Join-Path $root "$($phone.name).avd"
    if (Test-Path -LiteralPath $folder) { "$($phone.name): already exists"; continue }
    New-Item -ItemType Directory -Path $folder | Out-Null
    $orientation = if ($phone.w -gt $phone.h) { 'landscape' } else { 'portrait' }
    @"
AvdId=$($phone.name)
avd.ini.displayname=$($phone.label)
avd.ini.encoding=UTF-8
abi.type=arm64-v8a
hw.cpu.arch=arm64
hw.cpu.ncore=4
hw.ramSize=4096
vm.heapSize=512
disk.dataPartition.size=6G
image.sysdir.1=$image\
tag.id=default
tag.display=Default Android System Image
PlayStore.enabled=false
hw.lcd.width=$($phone.w)
hw.lcd.height=$($phone.h)
hw.lcd.density=$($phone.dpi)
hw.initialOrientation=$orientation
skin.name=$($phone.w)x$($phone.h)
skin.path=$($phone.w)x$($phone.h)
showDeviceFrame=no
hw.gpu.enabled=yes
hw.gpu.mode=auto
hw.keyboard=yes
hw.mainKeys=no
hw.gsmModem=yes
hw.audioInput=yes
hw.audioOutput=yes
hw.accelerometer=yes
hw.sensors.proximity=yes
fastboot.forceColdBoot=no
"@ | Set-Content -LiteralPath (Join-Path $folder 'config.ini') -Encoding utf8NoBOM
    @"
avd.ini.encoding=UTF-8
path=$folder
path.rel=avd\$($phone.name).avd
target=android-37.0
"@ | Set-Content -LiteralPath (Join-Path $root "$($phone.name).ini") -Encoding utf8NoBOM
    "$($phone.name): created"
}
