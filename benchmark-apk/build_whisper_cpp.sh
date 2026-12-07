#!/bin/bash
# Build whisper.cpp for Android ARM64
# Run this script on a machine with Android NDK r25c+ and CMake 3.22+

set -euo pipefail

# Configuration
WHISPER_CPP_VERSION="v1.8.3"
ANDROID_ABI="arm64-v8a"
ANDROID_API=26
NDK_VERSION="25.2.9519653"

# Paths
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
WHISPER_DIR="$PROJECT_ROOT/whisper.cpp"
BUILD_DIR="$WHISPER_DIR/build-android-$ANDROID_ABI"
JNI_LIBS_DIR="$PROJECT_ROOT/benchmark-apk/app/src/main/jniLibs/$ANDROID_ABI"

# Check for NDK
if [ -z "${ANDROID_NDK_HOME:-}" ]; then
    echo "ERROR: ANDROID_NDK_HOME not set. Please set it to your NDK r25c+ path."
    echo "Example: export ANDROID_NDK_HOME=/opt/android-ndk-r25c"
    exit 1
fi

echo "=== Building whisper.cpp for Android $ANDROID_ABI ==="
echo "NDK: $ANDROID_NDK_HOME"
echo "Whisper.cpp version: $WHISPER_CPP_VERSION"
echo "Build dir: $BUILD_DIR"
echo "Output dir: $JNI_LIBS_DIR"

# Clone whisper.cpp if not exists
if [ ! -d "$WHISPER_DIR" ]; then
    echo "Cloning whisper.cpp..."
    git clone https://github.com/ggml-org/whisper.cpp.git "$WHISPER_DIR"
    cd "$WHISPER_DIR"
    git checkout "$WHISPER_CPP_VERSION"
    git submodule update --init --recursive
else
    echo "whisper.cpp already exists at $WHISPER_DIR"
    cd "$WHISPER_DIR"
fi

# Create build directory
mkdir -p "$BUILD_DIR"
cd "$BUILD_DIR"

# Configure with CMake
echo "Configuring with CMake..."
cmake .. \
    -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ANDROID_ABI" \
    -DANDROID_PLATFORM="android-$ANDROID_API" \
    -DANDROID_NDK="$ANDROID_NDK_HOME" \
    -DCMAKE_BUILD_TYPE=Release \
    -DWHISPER_BUILD_EXAMPLES=OFF \
    -DWHISPER_BUILD_TESTS=OFF \
    -DWHISPER_ARM_NEON=ON \
    -DWHISPER_ARM_FP16=ON \
    -DCMAKE_C_FLAGS="-march=armv8.2-a+fp16" \
    -DCMAKE_CXX_FLAGS="-march=armv8.2-a+fp16"

# Build
echo "Building..."
cmake --build . --config Release -- -j$(nproc)

# Copy libwhisper.so to jniLibs
echo "Copying libwhisper.so to jniLibs..."
mkdir -p "$JNI_LIBS_DIR"
cp "$BUILD_DIR/libwhisper.so" "$JNI_LIBS_DIR/"

# Strip the library to reduce size
if command -v "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" &> /dev/null; then
    "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" "$JNI_LIBS_DIR/libwhisper.so"
    echo "Stripped libwhisper.so"
fi

# Verify
echo "=== Build complete ==="
ls -lh "$JNI_LIBS_DIR/libwhisper.so"
file "$JNI_LIBS_DIR/libwhisper.so"

echo ""
echo "libwhisper.so is ready at: $JNI_LIBS_DIR/libwhisper.so"
echo "You can now build the benchmark-apk with Gradle."