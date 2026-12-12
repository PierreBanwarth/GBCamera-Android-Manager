param(
    [string]$Device,
    [ValidateSet('start', 'live', 'usb', 'firmware', 'tap', 'report', 'logcat')]
    [string]$Action = 'start',
    # resource-id suffix to tap, e.g. btnFirmwareUpdateLive, btnGbxCartLiveCamera, button1 (dialog positive)
    [string]$TapId,
    [string]$Package = 'com.mraulio.gbcameramanager.isolatedtest',
    # skip the build + `adb install -r` (the installed app and its data are kept as-is)
    [switch]$NoBuild
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

if (-not $env:ANDROID_HOME) {
    $env:ANDROID_HOME = [Environment]::GetEnvironmentVariable('ANDROID_HOME', 'User')
}
if (-not $env:ANDROID_HOME) {
    $env:ANDROID_HOME = $env:ANDROID_SDK_ROOT
}
if (-not $env:ANDROID_HOME) {
    throw 'Set ANDROID_HOME or ANDROID_SDK_ROOT to the Android SDK directory.'
}

$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
if (-not (Test-Path -LiteralPath $adb -PathType Leaf)) {
    throw "ADB not found: $adb"
}

$devices = @(& $adb devices | ForEach-Object {
    if ($_ -match '^(\S+)\s+device\s*$') { $Matches[1] }
})
if ($Device) {
    if ($devices -notcontains $Device) { throw "Device is not connected and authorized: $Device" }
} else {
    if ($devices.Count -ne 1) {
        throw 'Connect and authorize exactly one device, or select one with -Device <adb serial>.'
    }
    $Device = $devices[0]
}
Write-Host "Device: $Device  Package: $Package"

if (-not $NoBuild) {
    # build + reinstall with -r (data preserved), same path as scripts/update-phone.ps1
    & (Join-Path $PSScriptRoot 'update-phone.ps1') -Device $Device
    if ($LASTEXITCODE -ne 0) { throw 'Build/install failed; the installed app was not changed.' }
}

switch ($Action) {
    { $_ -in 'start', 'live', 'usb', 'firmware' } {
        $args = @('-s', $Device, 'shell', 'am', 'start', '-n', "$Package/.MainActivity")
        if ($_ -ne 'start') { $args += @('--es', 'gbcam.action', $_) }
        & $adb @args
        if ($LASTEXITCODE -ne 0) { throw "am start failed for action '$_'" }
        Write-Host "Launched action '$_' (no UI interaction needed)."
    }
    'tap' {
        if (-not $TapId) { throw "-Action tap requires -TapId <resource-id suffix>, e.g. btnFirmwareUpdateLive" }
        & $adb -s $Device shell uiautomator dump /sdcard/gbcam_ui.xml | Out-Null
        $dump = Join-Path $env:TEMP 'gbcam_ui.xml'
        & $adb -s $Device pull /sdcard/gbcam_ui.xml $dump | Out-Null
        [xml]$ui = Get-Content -LiteralPath $dump -Raw
        $node = $ui.hierarchy.node | Where-Object {
            $_.'resource-id' -and $_.'resource-id'.EndsWith(":id/$TapId")
        } | Select-Object -First 1
        if (-not $node) { throw "No visible node with resource-id *:id/$TapId in the current UI dump" }
        if ($node.bounds -notmatch '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$') {
            throw "Unexpected bounds '$($node.bounds)' for $TapId"
        }
        $cx = [int]$Matches[1] + ([int]$Matches[3] - [int]$Matches[1]) / 2
        $cy = [int]$Matches[2] + ([int]$Matches[4] - [int]$Matches[2]) / 2
        & $adb -s $Device shell input tap ([int]$cx) ([int]$cy)
        if ($LASTEXITCODE -ne 0) { throw 'input tap failed' }
        Write-Host "Tapped $($node.'resource-id') at $cx,$cy"
    }
    'report' {
        # pull the newest diagnostic report the app wrote to its cache (run-as works on debug builds)
        $dirs = @(& $adb -s $Device shell run-as $Package ls cache/diagnostics) | Where-Object { $_ -match '^report_' }
        if (-not $dirs) { throw 'No diagnostic report found in cache/diagnostics; trigger one in the app first.' }
        $dir = ($dirs | Sort-Object)[-1]
        $remote = "cache/diagnostics/$dir/gbcamera-diagnostic.json"
        $outDir = Join-Path $root 'bug_report'
        New-Item -ItemType Directory -Force -Path $outDir | Out-Null
        $out = Join-Path $outDir ("gbcamera-diagnostic-adb-" + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.json')
        $json = & $adb -s $Device shell run-as $Package cat $remote
        if ($LASTEXITCODE -ne 0 -or -not $json) { throw "Could not read $remote on the device" }
        $json -join "`n" | Out-File -LiteralPath $out -Encoding utf8
        Write-Host "Report saved: $out"
    }
    'logcat' {
        & $adb -s $Device logcat -d -v brief |
            Where-Object { $_ -match 'UsbSerial|GBFlashFwUpdate|GBxCart|FwBtn|GBFlashFw|AndroidRuntime|FATAL' }
    }
}
