[CmdletBinding()]
param(
    [string] $ToolRoot = $env:ANDROID_DEV_ROOT,
    [switch] $Offline,
    [switch] $SkipBuild,
    [string] $ReleaseApk
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
if ($ToolRoot) {
    $env:JAVA_HOME = Join-Path $ToolRoot 'jdk-21.0.13.1+2'
    $env:ANDROID_HOME = Join-Path $ToolRoot 'sdk'
}
if (!$env:ANDROID_HOME) { $env:ANDROID_HOME = $env:ANDROID_SDK_ROOT }
if (!$env:ANDROID_HOME) { throw 'Set ANDROID_HOME to the Android SDK directory.' }
if ($env:JAVA_HOME) { $env:Path = "$env:JAVA_HOME\bin;$env:Path" }
$tools = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0'
$gradle = Join-Path $root 'gradlew.bat'
if ($ToolRoot -and (Test-Path -LiteralPath "$ToolRoot\gradle-9.3.1\bin\gradle.bat")) {
    $gradle = Join-Path $ToolRoot 'gradle-9.3.1\bin\gradle.bat'
}
if ($ReleaseApk) {
    $apk = (Resolve-Path -LiteralPath $ReleaseApk).Path
    $SkipBuild = $true
} else {
    $apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
}
if (!$SkipBuild) {
    $tasks = @('-p',$root,':protocol:test',':app:assembleDebug',':app:lintDebug','--console','plain')
    if ($Offline) { $tasks += '--offline' }
    & $gradle @tasks
    if ($LASTEXITCODE -ne 0) { throw 'Gradle build, lint or tests failed.' }
}
$suites = Get-ChildItem -LiteralPath "$root\protocol\build\test-results\test" -Filter 'TEST-*.xml'
$count = 0
foreach ($suite in $suites) {
    $stats = ([xml](Get-Content -LiteralPath $suite.FullName -Raw -Encoding UTF8)).testsuite
    if ([int]$stats.failures + [int]$stats.errors + [int]$stats.skipped -gt 0) { throw "Check $($stats.name)" }
    $count += [int]$stats.tests
}
if ($count -lt 34) { throw 'Missing protocol tests.' }
Write-Output "$count JVM tests passed."
& "$tools\apksigner.bat" verify --verbose --print-certs $apk
if ($LASTEXITCODE -ne 0) { throw 'APK signature failed.' }
& "$tools\zipalign.exe" -c -P 16 4 $apk
if ($LASTEXITCODE -ne 0) { throw 'APK alignment failed.' }
Write-Output 'zipalign -c -P 16 4 passed.'
$info = (& "$tools\aapt2.exe" dump badging $apk) -join [Environment]::NewLine
if ($LASTEXITCODE -ne 0) { throw 'Cannot read manifest.' }
if ($ReleaseApk -and $info.Contains('application-debuggable')) { throw 'Release is debuggable.' }
foreach ($part in @("package: name='io.github.ns2pro.android'", "minSdkVersion:'30'", "targetSdkVersion:'36'",
        "launchable-activity: name='io.github.ns2pro.android.MainActivity'",'arm64-v8a','armeabi-v7a','x86_64',"'x86'")) {
    if (!$info.Contains($part)) { throw "Missing APK metadata $part" }
}
$info.Split([Environment]::NewLine,[StringSplitOptions]::RemoveEmptyEntries) |
    Where-Object { $_ -match '^(package:|minSdkVersion|targetSdkVersion|native-code|launchable-activity)' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead($apk)
try {
    foreach ($notice in @('NS2ProCon-LICENSE.txt','Shizuku-API-LICENSE.txt','Rust-NOTICES.txt','Setup-NOTICES.txt')) {
        if (!$zip.GetEntry("assets/$notice")) { throw "No license for $notice" }
    }
    $setup = $zip.GetEntry('assets/shizuku.apk')
    if (!$setup) { throw 'Missing Shizuku installer.' }
    $stream = $setup.Open()
    try {
        $setupHash = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash
        if ($setupHash -ne '6E273AB0E991C4E79BC8B1BBB9B9DD739CCAC1A8712A541A214078886B7B790F') {
            throw 'Shizuku installer hash mismatch.'
        }
    } finally { $stream.Dispose() }
    foreach ($abi in @('arm64-v8a','armeabi-v7a','x86','x86_64')) {
        foreach ($library in @('libns2pad.so','libns2protocol.so','libconscrypt_jni.so','libspake2.so')) {
            if (!$zip.GetEntry("lib/$abi/$library")) { throw "Missing $library for $abi" }
        }
    }
} finally { $zip.Dispose() }
$hash = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash
Write-Output "$apk  ($((Get-Item -LiteralPath $apk).Length) bytes)"
Write-Output "SHA256 $hash"
