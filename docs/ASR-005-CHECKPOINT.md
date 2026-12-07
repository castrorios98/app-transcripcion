# ASR-005 Checkpoint — Primera APK instalable

## Resumen

✅ **APK generada exitosamente**: `benchmark-apk/app/build/outputs/apk/debug/app-debug.apk`

## Detalles de la APK

- **Tamaño**: 24.2 MB
- **Arquitectura**: ARM64 (arm64-v8a)
- **SHA256**: `f744249bdb3e106512f8bf7f884f5b56535ccc0df5443a338b61c3038f2805ed`
- **minSdk**: 26 (Android 8.0)
- **targetSdk**: 34 (Android 14)

## Bibliotecas nativas incluidas

### whisper.cpp (JNI)
- `lib/arm64-v8a/libwhisper.so` — motor whisper.cpp
- `lib/arm64-v8a/libwhisper_jni.so` — wrapper JNI
- `lib/arm64-v8a/libggml.so`, `libggml-base.so`, `libggml-cpu.so`, `libomp.so` — dependencias

### sherpa-onnx (AAR)
- `lib/arm64-v8a/libsherpa-onnx-jni.so` — JNI principal
- `lib/arm64-v8a/libsherpa-onnx-c-api.so` — API C
- `lib/arm64-v8a/libsherpa-onnx-cxx-api.so` — API C++
- `lib/arm64-v8a/libonnxruntime.so` — runtime ONNX

## Motores integrados

1. **WhisperCppEngine** (JNI nativo)
   - `nativeInit` / `nativeFree` — gestión de contexto
   - `nativeTranscribe` — transcripción offline batch
   - `nativeTranscribeStreaming` — simulación streaming por ventanas
   - Modelos: `ggml-base-q5_0.bin`, `ggml-tiny-q5_0.bin`

2. **SherpaOnnxEngine** (AAR Java API)
   - `OfflineRecognizer` — transcripción offline con modelos Whisper int8
   - `OnlineRecognizer` — streaming (pendiente de implementación completa)
   - Modelos: `whisper-base-int8`, `whisper-tiny-int8`, `whisper-small-int8`, `zipformer`, `paraformer`

## Correcciones realizadas

### SherpaOnnxEngine.kt
- Constructor `OfflineRecognizer(AssetManager?, OfflineRecognizerConfig)` corregido
- `OfflineRecognizerConfig` con `FeatureConfig(16000, 80, 0.0f)` y `OfflineModelConfig` usando `OfflineWhisperModelConfig`
- `OfflineModelConfig` creado via `OfflineModelConfig().copy(whisper=..., numThreads=4, tokens=...)`
- `OfflineStream.acceptWaveform(float[], int)` — firma corregida

### Configuración de build
- `ndkVersion = "25.2.9519653"` en build.gradle.kts
- Gradle 8.5 (wrapper actualizado)
- CMake 3.22.1 para whisper.cpp JNI

## Pruebas

- ✅ `assembleDebug` — BUILD SUCCESSFUL
- ✅ `testDebugUnitTest` — BUILD SUCCESSFUL
- ✅ Verificación de arquitectura ARM64 en APK
- ✅ Verificación de bibliotecas nativas en APK

## Pendiente para validación física

- [ ] Instalar en dispositivo Android real (ARM64)
- [ ] Probar carga de modelos whisper.cpp (ggml-base-q5_0.bin)
- [ ] Probar carga de modelos sherpa-onnx (whisper-base-int8)
- [ ] Verificar transcripción offline funcional en ambos motores
- [ ] Medir RTF y latencia en dispositivo

## Próximos pasos

1. Descargar modelos de prueba y validar en dispositivo
2. Implementar `OnlineRecognizer` completo para streaming sherpa-onnx
3. Optimizar carga de modelos (async, progreso)
4. Añadir tests de integración con audio real

## Notas

- No se ha probado en dispositivo físico — solo compilación y pruebas unitarias
- El APK incluye ambas arquitecturas de motor pero requiere modelos externos
- Los modelos deben colocarse en almacenamiento accesible por la app