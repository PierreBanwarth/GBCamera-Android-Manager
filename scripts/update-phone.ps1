param(
    [string]$Device
)

$ErrorActionPreference = 'Stop'
$package = 'com.mraulio.gbcameramanager.isolatedtest'
$root = Split-Path -Parent $PSScriptRoot

if (-not $env:JAVA_HOME) {
    $env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
}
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
if (-not $env:JAVA_HOME -or -not (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\java.exe') -PathType Leaf)) {
    throw 'Set JAVA_HOME to a Java 17 installation.'
}

$devicesOutput = & $adb devices
if ($LASTEXITCODE -ne 0) { throw 'Could not list Android devices.' }
$devices = @($devicesOutput | ForEach-Object {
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

$installed = @(& $adb -s $Device shell pm list packages -e $package)
if ($LASTEXITCODE -ne 0) { throw 'Could not check the installed package.' }
if ($installed -notcontains "package:$package") {
    throw "The enabled working app $package is not installed on $Device. Refusing to install a new app."
}

Write-Host "Building $package for $Device..."
Push-Location $root
try {
    & (Join-Path $root 'gradlew.bat') -I (Join-Path $PSScriptRoot 'isolated-debug.gradle') ':app:assembleDebug'
    if ($LASTEXITCODE -ne 0) { throw 'Build failed; the installed app was not changed.' }
} finally {
    Pop-Location
}

$outputDir = Join-Path $root 'app\build\outputs\apk\debug'
$metadata = Get-Content -LiteralPath (Join-Path $outputDir 'output-metadata.json') -Raw | ConvertFrom-Json
if ($metadata.applicationId -ne $package -or @($metadata.elements).Count -ne 1) {
    throw 'The build output is not the expected single working-app APK; refusing to install.'
}
$apkName = $metadata.elements[0].outputFile
if ([System.IO.Path]::GetFileName($apkName) -ne $apkName -or -not $apkName.EndsWith('.apk')) {
    throw 'Invalid APK name in build output; refusing to install.'
}
$apk = Join-Path $outputDir $apkName
if (-not (Test-Path -LiteralPath $apk -PathType Leaf)) { throw "APK not found: $apk" }
$expectedHash = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash

Write-Host 'Updating the existing app without uninstalling it...'
& $adb -s $Device install -r $apk
if ($LASTEXITCODE -ne 0) {
    throw 'Update failed. The existing app was not uninstalled. Check the signing key, version code and device connection.'
}

$paths = @(& $adb -s $Device shell pm path $package)
if ($LASTEXITCODE -ne 0 -or $paths.Count -ne 1 -or $paths[0] -notmatch '^package:(.+)$') {
    throw 'Update completed, but the installed APK path could not be verified.'
}
$installedPath = $Matches[1].Trim()
$hashOutput = @(& $adb -s $Device shell sha256sum $installedPath)
if ($LASTEXITCODE -ne 0 -or $hashOutput.Count -ne 1 -or $hashOutput[0] -notmatch '^([a-fA-F0-9]{64})\s') {
    throw 'Update completed, but the installed APK checksum could not be read.'
}
if ($Matches[1] -ne $expectedHash) {
    throw 'Update completed, but the installed APK differs from the built APK.'
}
Write-Host "Update verified: $package on $Device (SHA-256 $expectedHash)."
