param(
    [string]$Device,
    # fully-qualified test class, e.g. com.mraulio.gbcameramanager.ui.usbserial.LiveCameraLayoutInstrumentedTest
    # or Class#method to run a single test method
    [string]$Class,
    [string]$Method,
    # force a Gradle build of the app + test APKs (default: build only when an APK is missing)
    [switch]$Build,
    # run am instrument without reinstalling the APKs (installed app and data are kept as-is)
    [switch]$NoInstall,
    # list the test classes available on the device and exit
    [switch]$List
)

# Targeted instrumented-test runner: installs the app + test APKs once, then runs
# `am instrument -e class Class#method` directly. This skips Gradle's full
# connectedDebugAndroidTest cycle (which re-installs both APKs and always runs
# the whole suite), so a single test round-trip takes seconds instead of minutes.

$ErrorActionPreference = 'Stop'
$appPackage = 'com.mraulio.gbcameramanager.isolatedtest'
$testPackage = "${appPackage}.test"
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
Write-Host "Device: $Device"

$needBuild = $Build
$appApkDir = Join-Path $root 'app\build\outputs\apk\debug'
$testApkDir = Join-Path $root 'app\build\outputs\apk\androidTest\debug'
$appMetadataPath = Join-Path $appApkDir 'output-metadata.json'
$testMetadataPath = Join-Path $testApkDir 'output-metadata.json'

if (-not $needBuild) {
    $needBuild = -not (Test-Path -LiteralPath $appMetadataPath) -or -not (Test-Path -LiteralPath $testMetadataPath)
}

if ($needBuild) {
    if (-not $env:JAVA_HOME) {
        $env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
    }
    if (-not $env:JAVA_HOME -or -not (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\java.exe') -PathType Leaf)) {
        throw 'Set JAVA_HOME to a Java 17 installation.'
    }
    Write-Host 'Building app + androidTest APKs (isolated debug)...'
    Push-Location $root
    try {
        & (Join-Path $root 'gradlew.bat') -I (Join-Path $PSScriptRoot 'isolated-debug.gradle') ':app:assembleDebug' ':app:assembleDebugAndroidTest'
        if ($LASTEXITCODE -ne 0) { throw 'Build failed.' }
    } finally {
        Pop-Location
    }
}

function Resolve-Apk([string]$MetadataPath) {
    if (-not (Test-Path -LiteralPath $MetadataPath -PathType Leaf)) {
        throw "Build output missing: $MetadataPath (run with -Build)."
    }
    $metadata = Get-Content -LiteralPath $MetadataPath -Raw | ConvertFrom-Json
    if (@($metadata.elements).Count -ne 1) {
        throw "Unexpected build output in $MetadataPath; refusing to continue."
    }
    $apkName = $metadata.elements[0].outputFile
    if ([System.IO.Path]::GetFileName($apkName) -ne $apkName -or -not $apkName.EndsWith('.apk')) {
        throw "Invalid APK name in $MetadataPath; refusing to continue."
    }
    return Join-Path (Split-Path -Parent $MetadataPath) $apkName
}

$appApk = Resolve-Apk $appMetadataPath
$testApk = Resolve-Apk $testMetadataPath

if ($List) {
    Write-Host "Listing instrumentation tests in $testPackage on $Device..."
    & $adb -s $Device shell pm list instrumentation | Select-String $testPackage
    if ($LASTEXITCODE -ne 0) { throw 'Could not list instrumentation.' }
    # adb cannot enumerate methods; the class list comes from the source tree
    $classes = Get-ChildItem -Recurse -Filter '*Test.java' (Join-Path $root 'app\src\androidTest') | ForEach-Object {
        $rel = $_.FullName.Substring((Join-Path $root 'app\src\androidTest\').Length)
        $rel -replace '\\', '.' -replace '\.java$', ''
    }
    Write-Host 'Test classes in the source tree:'
    $classes | Sort-Object | ForEach-Object { Write-Host "  $_" }
    return
}

if (-not $NoInstall) {
    Write-Host "Installing app APK ($appPackage)..."
    & $adb -s $Device install -r -t $appApk
    if ($LASTEXITCODE -ne 0) {
        throw 'App install failed. Check the signing key, version code and device connection.'
    }
    Write-Host "Installing test APK ($testPackage)..."
    & $adb -s $Device install -r -t $testApk
    if ($LASTEXITCODE -ne 0) {
        throw 'Test APK install failed.'
    }
}

if ($Class -and $Method) {
    $target = "$Class#$Method"
} elseif ($Class) {
    $target = $Class
} else {
    $target = $testPackage
}

Write-Host "Running: am instrument -w -e class $target $testPackage"
$output = @(& $adb -s $Device shell am instrument -w -e class $target $testPackage)
$output | ForEach-Object { Write-Host $_ }

$summary = $output | Where-Object { $_ -match '^(OK \(\d+ tests?\)|FAILURES!)' } | Select-Object -First 1
if (-not $summary) {
    throw 'Could not parse the am instrument result (no OK/FAILURES summary).'
}
if ($summary -match '^FAILURES!') {
    Write-Host 'UI TESTS FAILED.'
    exit 1
}
Write-Host 'UI TESTS PASSED.'
