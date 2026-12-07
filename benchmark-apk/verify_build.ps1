<# 
.SYNOPSIS
    Verify ASR Benchmark APK build on Windows

.DESCRIPTION
    Checks environment, required files, and attempts to build the APK.
#>

$ErrorActionPreference = "Stop"

Write-Host "=== Verifying ASR Benchmark APK Build ===" -ForegroundColor Green

# Check environment
if (-not $env:ANDROID_SDK_ROOT -or -not (Test-Path $env:ANDROID_SDK_ROOT)) {
    Write-Error "ANDROID_SDK_ROOT not set or invalid"
    exit 1
}

if (-not $env:ANDROID_NDK_HOME -or -not (Test-Path $env:ANDROID_NDK_HOME)) {
    Write-Error "ANDROID_NDK_HOME not set or invalid"
    exit 1
}

Write-Host "SDK: $env:ANDROID_SDK_ROOT"
Write-Host "NDK: $env:ANDROID_NDK_HOME"

# Check required files
$requiredFiles = @(
    "benchmark-apk\local.properties",
    "benchmark-apk\app\libs\sherpa-onnx.aar",
    "benchmark-apk\app\src\main\jniLibs\arm64-v8a\libwhisper.so"
)

foreach ($file in $requiredFiles) {
    if (-not (Test-Path $file)) {
        Write-Error "Missing required file: $file"
        exit 1
    }
    Write-Host "✓ Found: $file" -ForegroundColor Green
}

# Check local.properties
$localProps = Get-Content "benchmark-apk\local.properties"
if ($localProps -notmatch 'sdk\.dir=') {
    Write-Error "sdk.dir not set in local.properties"
    exit 1
}
if ($localProps -notmatch 'ndk\.dir=') {
    Write-Error "ndk.dir not set in local.properties"
    exit 1
}
Write-Host "✓ local.properties configured" -ForegroundColor Green

# Try to build
Set-Location "benchmark-apk"
Write-Host "=== Building APK ===" -ForegroundColor Cyan
& .\gradlew.bat assembleDebug --no-daemon

if ($LASTEXITCODE -eq 0) {
    $apkPath = "app\build\outputs\apk\debug\app-debug.apk"
    if (Test-Path $apkPath) {
        Write-Host "=== BUILD SUCCESSFUL ===" -ForegroundColor Green
        Write-Host "APK: $apkPath"
        Get-Item $apkPath | Select-Object Name, Length, LastWriteTime | Format-Table
        
        # Note: APK verification would require unzip/7zip
        Write-Host "Build completed. APK ready for installation." -ForegroundColor Green
    } else {
        Write-Error "APK not found at expected location"
        exit 1
    }
} else {
    Write-Error "=== BUILD FAILED ==="
    exit 1
}