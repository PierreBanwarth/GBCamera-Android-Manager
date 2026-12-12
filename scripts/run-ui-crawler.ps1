param(
    [string]$Device = '192.168.1.152:37623',
    # force a Gradle build of the app + test APKs
    [switch]$Build,
    # max screenshots taken by the crawler (must match UiCrawlerInstrumentedTest defaults)
    [int]$MaxScreens = 40
)

# UI crawler runner: installs app + test APKs, runs UiCrawlerInstrumentedTest,
# then replaces docs/screenshots with the artifacts of the last successful run.
# README-referenced documentation images (live-camera*.png) are preserved.

$ErrorActionPreference = 'Stop'
$appPackage = 'com.mraulio.gbcameramanager.isolatedtest'
$testPackage = "${appPackage}.test"
$testClass = 'com.mraulio.gbcameramanager.UiCrawlerInstrumentedTest'
$root = Split-Path -Parent $PSScriptRoot
$shotsDir = Join-Path $root 'docs\screenshots'
$kept = @('live-camera.png', 'live-camera-palettes.png', 'live-camera-settings.png')

if (-not $env:ANDROID_HOME) {
    $env:ANDROID_HOME = [Environment]::GetEnvironmentVariable('ANDROID_HOME', 'User')
}
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = $env:ANDROID_SDK_ROOT }
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'

& $adb connect $Device | Out-Null
$states = & $adb devices | Select-String "^\$([regex]::Escape($Device))\s+device\s*$"
if (-not $states) { throw "Device $Device is not connected and authorized." }

if ($Build -or -not (Test-Path (Join-Path $root 'app\build\outputs\apk\debug'))) {
    Push-Location $root
    try {
        & (Join-Path $root 'gradlew.bat') -I (Join-Path $PSScriptRoot 'isolated-debug.gradle') `
            ':app:assembleDebug' ':app:assembleDebugAndroidTest'
        if ($LASTEXITCODE -ne 0) { throw 'Build failed.' }
    } finally { Pop-Location }
}

$appApk = Get-ChildItem (Join-Path $root 'app\build\outputs\apk\debug\*.apk') | Select-Object -First 1
$testApk = Get-ChildItem (Join-Path $root 'app\build\outputs\apk\androidTest\debug\*.apk') | Select-Object -First 1
Write-Host "Installing $($appApk.Name) and $($testApk.Name) on $Device..."
& $adb -s $Device install -r -t $appApk.FullName
if ($LASTEXITCODE -ne 0) { throw 'App install failed.' }
& $adb -s $Device install -r -t $testApk.FullName
if ($LASTEXITCODE -ne 0) { throw 'Test APK install failed.' }

$deviceDir = "/sdcard/Android/data/$appPackage/files/ui-crawl"
& $adb -s $Device shell rm -rf $deviceDir

Write-Host "Running the UI crawler..."
$output = & $adb -s $Device shell am instrument -w -e class $testClass $testPackage
$output | ForEach-Object { Write-Host $_ }
if (-not ($output | Where-Object { $_ -match '^OK \(\d+ tests?\)' })) {
    throw 'Crawler failed - docs/screenshots left untouched.'
}

$staging = Join-Path $env:TEMP ("ui-crawl-" + [guid]::NewGuid().ToString('N').Substring(0, 8))
New-Item -ItemType Directory -Path $staging | Out-Null
& $adb -s $Device pull $deviceDir $staging
if ($LASTEXITCODE -ne 0) { throw 'Pull failed.' }
& $adb -s $Device shell rm -rf $deviceDir

Get-ChildItem $shotsDir | Where-Object { $kept -notcontains $_.Name } |
    Remove-Item -Recurse -Force
$report = Get-ChildItem (Join-Path $staging 'ui-crawl') -Filter '*.json'
Copy-Item (Join-Path $staging 'ui-crawl\*.png') $shotsDir
Copy-Item (Join-Path $staging 'ui-crawl\*.json') $shotsDir
Remove-Item -Recurse -Force $staging

$shots = @(Get-ChildItem $shotsDir -Filter 'screen_*.png')
Write-Host ("UI CRAWL OK: {0} screenshot(s) + report in docs/screenshots" -f $shots.Count)
