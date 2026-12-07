# ASR Benchmark APK - Build Instructions

This project benchmarks ASR engines (whisper.cpp and sherpa-onnx) on Android ARM64 devices.

## Prerequisites

### Required Software
| Tool | Version | Purpose |
|------|---------|---------|
| Android SDK | API 34 (Android 14) | Build platform |
| Android NDK | r25c (25.2.9519653) | Native compilation |
| CMake | 3.22+ | Native build system |
| JDK | 17 | Gradle/Kotlin compilation |
| Git | 2.30+ | Fetch dependencies |

### Environment Variables
Set these in your shell profile (`~/.bashrc`, `~/.zshrc`, or Windows Environment Variables):

```bash
# Linux/macOS
export ANDROID_SDK_ROOT=$HOME/Android/Sdk
export ANDROID_NDK_HOME=$ANDROID_SDK_ROOT/ndk/25.2.9519653
export PATH=$PATH:$ANDROID_SDK_ROOT/cmdline-tools/latest/bin:$ANDROID_SDK_ROOT/platform-tools

# Windows (PowerShell)
$env:ANDROID_SDK_ROOT = "C:\Users\<user>\AppData\Local\Android\Sdk"
$env:ANDROID_NDK_HOME = "C:\Users\<user>\AppData\Local\Android\Sdk\ndk\25.2.9519653"
$env:PATH += ";$env:ANDROID_SDK_ROOT\cmdline-tools\latest\bin;$env:ANDROID_SDK_ROOT\platform-tools"
```

### local.properties
Copy `local.properties.template` to `local.properties` and fill in the paths:

```bash
cp local.properties.template local.properties
# Edit local.properties with your SDK/NDK paths
```

## Building whisper.cpp (Required for whisper.cpp engine)

The whisper.cpp engine requires a custom-built `libwhisper.so` for Android ARM64.

### Linux/macOS
```bash
cd benchmark-apk
chmod +x build_whisper_cpp.sh
./build_whisper_cpp.sh
```

### Windows (PowerShell)
```powershell
cd benchmark-apk
.\build_whisper_cpp.ps1 -NdkPath "C:\Android\ndk\25.2.9519653"
```

This will:
1. Clone whisper.cpp v1.8.3
2. Build `libwhisper.so` for arm64-v8a with NEON/FP16 optimizations
3. Copy to `benchmark-apk/app/src/main/jniLibs/arm64-v8a/libwhisper.so`

## Building the APK

### Debug Build
```bash
cd benchmark-apk
./gradlew assembleDebug
```

Output: `benchmark-apk/app/build/outputs/apk/debug/app-debug.apk`

### Release Build (requires signing config)
```bash
cd benchmark-apk
./gradlew assembleRelease
```

## Installing on Device

### Motorola Edge 50 Pro (or any ARM64 Android 8.0+ device)

1. Enable USB Debugging on device
2. Connect via USB
3. Install:
```bash
adb install -r benchmark-apk/app/build/outputs/apk/debug/app-debug.apk
```

## Downloading Models

The app includes a model downloader. On first run:

1. Select engine (whisper.cpp or sherpa-onnx)
2. Select model (e.g., `ggml-base-q5_0.bin` or `whisper-base-int8`)
3. Tap "Download Model" - downloads from Hugging Face with SHA-256 verification
4. Models are stored in app private storage (no external storage permission needed)

### Model Sources (verified SHA-256)
| Engine | Model | Size | Source |
|--------|-------|------|--------|
| whisper.cpp | ggml-base-q5_0.bin | ~50 MB | ggerganov/whisper.cpp |
| whisper.cpp | ggml-tiny-q5_0.bin | ~20 MB | ggerganov/whisper.cpp |
| sherpa-onnx | whisper-base-int8 | ~65 MB | csukuangfj/sherpa-onnx-whisper-base-int8 |
| sherpa-onnx | whisper-tiny-int8 | ~31 MB | csukuangfj/sherpa-onnx-whisper-tiny-int8 |

**Note:** SHA-256 hashes in `ModelDownloader.kt` are placeholders. Update them from official sources before production use.

## Running Benchmarks

1. Launch "ASR Benchmark" app
2. Select engine and model
3. Download model (requires internet)
4. Tap "Select Audio File" - choose a WAV/PCM 16kHz 16-bit mono file
4. Adjust config if needed (chunk size, threads, etc.)
5. Tap "Start Benchmark" - runs 3 repetitions
6. View results (RTF, memory, latency, segments)
6. Tap "Export Results" - shares JSON/TXT/SRT/VTT/CSV via Android share sheet

## Offline Operation

Once models are downloaded:
- **No internet required** for transcription
- All inference runs locally on device
- No telemetry, no data upload
- Models stay in app private storage

## Project Structure

```
benchmark-apk/
├── app/
│   ├── src/main/
│   │   ├── java/com/example/asrbenchmark/
│   │   │   ├── AsrEngine.kt              # Engine interface
│   │   │   ├── WhisperCppEngine.kt       # whisper.cpp JNI wrapper
│   │   │   ├── SherpaOnnxEngine.kt       # sherpa-onnx Java API wrapper
│   │   │   ├── BenchmarkRunner.kt        # Benchmark orchestration
│   │   │   ├── ModelDownloader.kt        # Model download + SHA-256 verify
│   │   │   ├── CheckpointManager.kt      # Session checkpointing
│   │   │   ├── ResultExporter.kt         # Export JSON/TXT/SRT/VTT/CSV
│   │   │   ├── MainActivity.kt           # UI
│   │   │   └── model/ModelClasses.kt     # Data classes
│   │   ├── jni/
│   │   │   ├── CMakeLists.txt            # Native build config
│   │   │   └── whisper_jni.cpp           # JNI implementation
│   │   ├── jniLibs/arm64-v8a/
│   │   │   └── libwhisper.so             # Built by build_whisper_cpp.sh
│   │   ├── libs/
│   │   │   └── sherpa-onnx.aar           # Pre-downloaded
│   │   └── res/                          # Layouts, strings, themes
│   ├── build.gradle.kts
│   └── proguard-rules.pro
├── build_whisper_cpp.sh                  # Linux/macOS build script
├── build_whisper_cpp.ps1                 # Windows build script
├── local.properties.template
├── gradle.properties
├── settings.gradle.kts
└── build.gradle.kts
```

## Known Limitations

1. **Audio Format**: Only supports WAV/PCM 16kHz 16-bit mono. Other formats need conversion.
2. **whisper.cpp Streaming**: Implemented as windowed offline (30s windows with 2s overlap), not true streaming.
3. **sherpa-onnx Timestamps**: OnlineRecognizer may not provide word-level timestamps in all versions.
4. **Model SHA-256**: Placeholders in code - must be updated from official releases.
5. **No VAD in whisper.cpp engine**: Uses simple windowing; sherpa-onnx has built-in VAD.
6. **Memory**: Large models (>1GB) may OOM on 8GB devices. Use quantized models (q5_0, int8).

## Troubleshooting

### "NDK not found"
- Set `ANDROID_NDK_HOME` or `ndk.dir` in `local.properties`
- Ensure NDK r25c+ is installed via SDK Manager

### "libwhisper.so not found"
- Run `build_whisper_cpp.sh` or `build_whisper_cpp.ps1` first
- Check `app/src/main/jniLibs/arm64-v8a/libwhisper.so` exists

### "sherpa-onnx classes not found"
- Ensure `app/libs/sherpa-onnx.aar` exists (52 MB)
- Run `./gradlew --refresh-dependencies`

### Build fails with "Unsupported class file major version 61"
- Use JDK 17 (not JDK 11 or 21)
- Check `java -version` and `./gradlew --version`

### App crashes on startup
- Check logcat: `adb logcat -s SherpaOnnxEngine WhisperCppEngine MainActivity`
- Verify model files downloaded completely
- Check device architecture is arm64-v8a: `adb shell getprop ro.product.cpu.abi`

## License

- whisper.cpp: MIT (engine), MIT (OpenAI Whisper weights)
- sherpa-onnx: Apache-2.0 (engine), MIT (Whisper weights via ONNX export)
- This benchmark app: GPL-3.0 (proposed, pending confirmation)

## References

- whisper.cpp: https://github.com/ggml-org/whisper.cpp
- sherpa-onnx: https://github.com/k2-fsa/sherpa-onnx
- Android NDK: https://developer.android.com/ndk
- Benchmark protocol: ../docs/BENCHMARK.md
- Comparison: ../docs/ASR-002-COMPARISON.md