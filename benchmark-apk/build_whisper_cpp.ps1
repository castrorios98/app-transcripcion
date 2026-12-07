<# 
.SYNOPSIS
    Build whisper.cpp for Android ARM64 on Windows

.DESCRIPTION
    This script clones whisper.cpp, configures it for Android ARM64 using the NDK,
    builds it, and copies the resulting libwhisper.so to the benchmark-apk jniLibs directory.

.PREREQUISITES
    - Android NDK r25c (25.2.9519653) or later
    - CMake 3.22+
    - Git
    - Visual Studio Build Tools or MinGW (for ninja/make)

.PARAMETER NdkPath
    Path to Android NDK (default: $env:ANDROID_NDK_HOME)

.PARAMETER WhisperVersion
    whisper.cpp version/tag to build (default: v1.8.3)

.EXAMPLE
    .\build_whisper_cpp.ps1 -NdkPath "C:\Android\ndk\25.2.9519653"
#>

param(
    [string]$NdkPath = $env:ANDROID_NDK_HOME,
    [string]$WhisperVersion = "v1.8.3",
    [string]$Abi = "arm64-v8a",
    [int]$ApiLevel = 26
)

$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Definition
$projectRoot = Split-Path -Parent $scriptDir
$whisperDir = Join-Path $projectRoot "whisper.cpp"
$buildDir = Join-Path $whisperDir "build-android-$Abi"
$jniLibsDir = Join-Path $projectRoot "benchmark-apk\app\src\main\jniLibs\$Abi"

Write-Host "=== Building whisper.cpp for Android $Abi ===" -ForegroundColor Green
Write-Host "NDK: $NdkPath"
Write-Host "Whisper.cpp version: $WhisperVersion"
Write-Host "Build dir: $buildDir"
Write-Host "Output dir: $jniLibsDir"

if (-not $NdkPath -or -not (Test-Path $NdkPath)) {
    Write-Error "ANDROID_NDK_HOME not set or invalid. Please set it to your NDK r25c+ path."
    Write-Error "Example: `$env:ANDROID_NDK_HOME = 'C:\Android\ndk\25.2.9519653'"
    exit 1
}

# Check for CMake
if (-not (Get-Command cmake -ErrorAction SilentlyContinue)) {
    Write-Error "CMake not found in PATH. Please install CMake 3.22+"
    exit 1
}

# Clone whisper.cpp if not exists
if (-not (Test-Path $whisperDir)) {
    Write-Host "Cloning whisper.cpp..." -ForegroundColor Cyan
    git clone https://github.com/ggml-org/whisper.cpp.git $whisperDir
    Set-Location $whisperDir
    git checkout $WhisperVersion
    git submodule update --init --recursive
} else {
    Write-Host "whisper.cpp already exists at $whisperDir" -ForegroundColor Cyan
    Set-Location $whisperDir
}

# Create build directory
New-Item -ItemType Directory -Force -Path $buildDir | Out-Null
Set-Location $buildDir

# Configure with CMake
Write-Host "Configuring with CMake..." -ForegroundColor Cyan
$cmakeArgs = @(
    "..",
    "-G", "Ninja",
    "-DCMAKE_TOOLCHAIN_FILE=$NdkPath\build\cmake\android.toolchain.cmake",
    "-DANDROID_ABI=$Abi",
    "-DANDROID_PLATFORM=android-$ApiLevel",
    "-DANDROID_NDK=$NdkPath",
    "-DCMAKE_BUILD_TYPE=Release",
    "-DWHISPER_BUILD_EXAMPLES=OFF",
    "-DWHISPER_BUILD_TESTS=OFF",
    "-DWHISPER_ARM_NEON=ON",
    "-DWHISPER_ARM_FP16=ON",
    "-DCMAKE_C_FLAGS=-march=armv8.2-a+fp16",
    "-DCMAKE_CXX_FLAGS=-march=armv8.2-a+fp16"
)

cmake @cmakeArgs

# Build
Write-Host "Building..." -ForegroundColor Cyan
$procCount = [Environment]::ProcessorCount
cmake --build . --config Release -- -j$procCount

# Copy libwhisper.so to jniLibs
Write-Host "Copying libwhisper.so to jniLibs..." -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path $jniLibsDir | Out-Null
Copy-Item -Path "$buildDir\libwhisper.so" -Destination $jniLibsDir -Force

# Try to strip the library
$stripTool = "$NdkPath\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-strip.exe"
if (Test-Path $stripTool) {
    & $stripTool "$jniLibsDir\libwhisper.so"
    Write-Host "Stripped libwhisper.so" -ForegroundColor Green
}

# Verify
Write-Host "=== Build complete ===" -ForegroundColor Green
Get-ChildItem "$jniLibsDir\libwhisper.so" | Format-Table Name, Length, LastWriteTime

Write-Host ""
Write-Host "libwhisper.so is ready at: $jniLibsDir\libwhisper.so" -ForegroundColor Green
Write-Host "You can now build the benchmark-apk with Gradle." -ForegroundColor Green