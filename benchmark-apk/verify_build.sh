#!/bin/bash
# Verify build on a machine with Android SDK/NDK
# Run this after setting up the environment

set -euo pipefail

echo "=== Verifying ASR Benchmark APK Build ==="

# Check environment
if [ -z "${ANDROID_SDK_ROOT:-}" ]; then
    echo "ERROR: ANDROID_SDK_ROOT not set"
    exit 1
fi

if [ -z "${ANDROID_NDK_HOME:-}" ]; then
    echo "ERROR: ANDROID_NDK_HOME not set"
    exit 1
fi

echo "SDK: $ANDROID_SDK_ROOT"
echo "NDK: $ANDROID_NDK_HOME"

# Check required files
REQUIRED_FILES=(
    "benchmark-apk/local.properties"
    "benchmark-apk/app/libs/sherpa-onnx.aar"
    "benchmark-apk/app/src/main/jniLibs/arm64-v8a/libwhisper.so"
)

for file in "${REQUIRED_FILES[@]}"; do
    if [ ! -f "$file" ]; then
        echo "ERROR: Missing required file: $file"
        exit 1
    fi
    echo "✓ Found: $file"
done

# Check local.properties has valid paths
if ! grep -q "^sdk.dir=" benchmark-apk/local.properties; then
    echo "ERROR: sdk.dir not set in local.properties"
    exit 1
fi

if ! grep -q "^ndk.dir=" benchmark-apk/local.properties; then
    echo "ERROR: ndk.dir not set in local.properties"
    exit 1
fi

echo "✓ local.properties configured"

# Try to build
cd benchmark-apk
echo "=== Building APK ==="
./gradlew assembleDebug --no-daemon

if [ $? -eq 0 ]; then
    APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
    if [ -f "$APK_PATH" ]; then
        echo "=== BUILD SUCCESSFUL ==="
        echo "APK: $APK_PATH"
        ls -lh "$APK_PATH"
        
        # Verify APK structure
        echo "=== Verifying APK contents ==="
        unzip -l "$APK_PATH" | grep -E "(libwhisper|sherpa|classes\.dex)" | head -20
    else
        echo "ERROR: APK not found at expected location"
        exit 1
    fi
else
    echo "=== BUILD FAILED ==="
    exit 1
fi