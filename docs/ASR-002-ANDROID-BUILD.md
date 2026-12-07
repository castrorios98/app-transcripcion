# ASR-002 — Build Android ARM64 para whisper.cpp y sherpa-onnx

Dispositivo: Motorola Edge 50 Pro (arm64-v8a, API 26+).
Objetivo: documentar compilación reproducible de ambos motores para benchmark APK.

---

## 1. Requisitos previos

| Herramienta | Versión mínima | Notas |
|-------------|----------------|-------|
| Android NDK | r25c (25.2.9519653) | whisper.cpp ejemplo usa esta |
| CMake | 3.22+ | Incluido en Android Studio / SDK |
| Gradle | 8.0+ | Wrapper recomendado |
| JDK | 17 | Para Gradle 8+ |
| Python | 3.10+ | Scripts de build / descarga modelos |
| Git | 2.30+ | Submódulos / clones |

**Variables de entorno:**
```bash
export ANDROID_NDK_HOME=/path/to/ndk/25.2.9519653
export ANDROID_SDK_ROOT=/path/to/sdk
```

---

## 2. whisper.cpp — Build Android ARM64

### 2.1 Clonar y preparar

```bash
git clone https://github.com/ggml-org/whisper.cpp.git
cd whisper.cpp
git checkout v1.8.3  # versión estable verificada
git submodule update --init --recursive
```

### 2.2 Compilar libwhisper para arm64-v8a

```bash
mkdir -p build-android-arm64
cd build-android-arm64

cmake .. \
  -DCMAKE_TOOLCHAIN_FILE=$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-26 \
  -DANDROID_NDK=$ANDROID_NDK_HOME \
  -DCMAKE_BUILD_TYPE=Release \
  -DWHISPER_BUILD_EXAMPLES=OFF \
  -DWHISPER_BUILD_TESTS=OFF \
  -DWHISPER_ARM_NEON=ON \
  -DWHISPER_ARM_FP16=ON \
  -DCMAKE_C_FLAGS="-march=armv8.2-a+fp16" \
  -DCMAKE_CXX_FLAGS="-march=armv8.2-a+fp16"

cmake --build . --config Release -- -j$(nproc)
```

**Artefactos generados:**
- `libwhisper.so` (shared) ~3.5-4.5 MiB strip
- `libwhisper.a` (static)
- Headers en `../include/`

### 2.3 Modelos — descarga y conversión

```bash
# Desde raíz whisper.cpp
bash ./models/download-ggml-model.sh base
# Genera: models/ggml-base.bin (~142 MiB)

# Para quantizado q5_0 (recomendado Edge 50 Pro)
bash ./models/download-ggml-model.sh base-q5_0
# Genera: models/ggml-base-q5_0.bin (~50 MiB)

# Verificar SHA-256 (desde models/README.md)
sha256sum models/ggml-base-q5_0.bin
```

### 2.4 JNI Wrapper (manual)

Crear `jni/whisper_jni.c`:
```c
#include <jni.h>
#include <whisper.h>

JNIEXPORT jlong JNICALL
Java_com_example_asr_WhisperContext_nativeInit(JNIEnv* env, jclass clazz, jstring modelPath) {
    const char* path = (*env)->GetStringUTFChars(env, modelPath, NULL);
    struct whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    struct whisper_context* ctx = whisper_init_from_file_with_params(path, params);
    (*env)->ReleaseStringUTFChars(env, modelPath, path);
    return (jlong)ctx;
}

JNIEXPORT void JNICALL
Java_com_example_asr_WhisperContext_nativeFree(JNIEnv* env, jclass clazz, jlong ctxPtr) {
    whisper_free((struct whisper_context*)ctxPtr);
}

JNIEXPORT jstring JNICALL
Java_com_example_asr_WhisperContext_nativeTranscribe(JNIEnv* env, jclass clazz, jlong ctxPtr, jfloatArray audio, jint len) {
    struct whisper_context* ctx = (struct whisper_context*)ctxPtr;
    jfloat* samples = (*env)->GetFloatArrayElements(env, audio, NULL);
    
    struct whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.language = "es";
    params.translate = false;
    params.print_progress = false;
    params.print_timestamps = true;
    
    int ret = whisper_full(ctx, params, samples, len);
    (*env)->ReleaseFloatArrayElements(env, audio, samples, JNI_ABORT);
    
    if (ret != 0) return (*env)->NewStringUTF(env, "");
    
    int n_segments = whisper_full_n_segments(ctx);
    std::string result;
    for (int i = 0; i < n_segments; ++i) {
        const char* text = whisper_full_get_segment_text(ctx, i);
        int64_t t0 = whisper_full_get_segment_t0(ctx, i);
        int64_t t1 = whisper_full_get_segment_t1(ctx, i);
        result += "[" + std::to_string(t0) + "->" + std::to_string(t1) + "] " + text + "\n";
    }
    return (*env)->NewStringUTF(env, result.c_str());
}
```

**CMakeLists.txt para JNI:**
```cmake
cmake_minimum_required(VERSION 3.22)
project(whisper_jni LANGUAGES C CXX)

add_library(whisper_jni SHARED whisper_jni.cpp)
target_link_libraries(whisper_jni whisper lib_openal)
target_include_directories(whisper_jni PRIVATE ${CMAKE_SOURCE_DIR}/../include)
```

---

## 3. sherpa-onnx — Build Android ARM64 (AAR oficial)

### 3.1 Opción A: AAR pre-built (recomendado)

```bash
# Descargar release
wget https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-v2.0.3-android.tar.bz2
tar xjf sherpa-onnx-v2.0.3-android.tar.bz2

# Contenido:
# sherpa-onnx-v2.0.3-android/
#   ├── arm64-v8a/
#   │   ├── libsherpa-onnx-jni.so
#   │   ├── libonnxruntime.so
#   │   └── libsherpa-onnx.so
#   ├── include/sherpa-onnx/c-api.h
#   └── sherpa-onnx.aar (para Gradle)
```

**build.gradle (app module):**
```gradle
dependencies {
    implementation files('libs/sherpa-onnx.aar')
    // O desde Maven Central si se publica:
    // implementation 'com.k2fsa:sherpa-onnx:2.0.3'
}
```

### 3.2 Opción B: Compilar desde fuente (avanzado)

```bash
git clone https://github.com/k2-fsa/sherpa-onnx.git
cd sherpa-onnx
git checkout v2.0.3

# Requiere: ONNX Runtime build, CMake, NDK
# Ver sherpa-onnx/scripts/build_android.sh
./scripts/build_android.sh --android-abi arm64-v8a --android-api 26
```

### 3.3 Modelos sherpa-onnx (Whisper ONNX int8)

```bash
# Descargar desde releases o HuggingFace
# https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8
wget https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8/resolve/main/encoder.onnx
wget https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8/resolve/main/decoder.onnx
wget https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8/resolve/main/joiner.onnx
wget https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8/resolve/main/tokens.txt

# Verificar SHA-256 (publicar en docs)
```

---

## 4. Estructura APK Benchmark (benchmark-apk/)

```
benchmark-apk/
├── app/
│   ├── src/
│   │   ├── main/
│   │   │   ├── java/com/example/asrbenchmark/
│   │   │   │   ├── MainActivity.kt
│   │   │   │   ├── BenchmarkRunner.kt
│   │   │   │   ├── WhisperCppEngine.kt
│   │   │   │   ├── SherpaOnnxEngine.kt
│   │   │   │   ├── VadProcessor.kt
│   │   │   │   ├── CheckpointManager.kt
│   │   │   │   ├── ResultExporter.kt
│   │   │   │   └── model/
│   │   │   │       ├── ModelConfig.kt
│   │   │   │       └── ModelDownloader.kt
│   │   │   ├── jni/
│   │   │   │   ├── whisper_jni.cpp
│   │   │   │   └── CMakeLists.txt
│   │   │   ├── assets/
│   │   │   │   ├── models/
│   │   │   │   │   ├── whisper-base-q5_0.bin
│   │   │   │   │   ├── sherpa-whisper-base-int8/
│   │   │   │   │   │   ├── encoder.onnx
│   │   │   │   │   │   ├── decoder.onnx
│   │   │   │   │   │   ├── joiner.onnx
│   │   │   │   │   │   └── tokens.txt
│   │   │   │   └── test-audio/
│   │   │   │       ├── sample_30s.wav
│   │   │   │       └── sample_5min.wav
│   │   │   └── res/
│   │   │       ├── layout/activity_main.xml
│   │   │       └── values/strings.xml
│   │   ├── androidTest/
│   │   │   └── java/com/example/asrbenchmark/
│   │   │       └── BenchmarkInstrumentedTest.kt
│   │   └── test/
│   │       └── java/com/example/asrbenchmark/
│   │           └── BenchmarkUnitTest.kt
│   ├── build.gradle.kts
│   └── proguard-rules.pro
├── gradle/
│   └── wrapper/gradle-wrapper.properties
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── local.properties (no commit, SDK/NDK paths)
```

---

## 5. Gradle Configuration (Kotlin DSL)

### 5.1 Root `build.gradle.kts`
```kotlin
plugins {
    id("com.android.application") version "8.3.0" apply false
    id("org.jetbrains.kotlin.android") version "1.9.20" apply false
}

plugins {
    id("com.android.library") version "8.3.0" apply false
}
```

### 5.2 App `build.gradle.kts`
```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.asrbenchmark"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.asrbenchmark"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        
        ndk {
            abiFilters.add("arm64-v8a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            ndk {
                debugSymbolLevel = "FULL"
            }
        }
        debug {
            isDebuggable = true
            ndk {
                debugSymbolLevel = "FULL"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
    }

    // CMake para whisper.cpp JNI
    externalNativeBuild {
        cmake {
            path("src/main/jni/CMakeLists.txt")
            version("3.22.1")
        }
    }

    packagingOptions {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    
    // sherpa-onnx AAR
    implementation(files("libs/sherpa-onnx.aar"))
    
    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.7.3")
    
    // Serialization (checkpoints JSON)
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.0")
    
    // Audio processing
    implementation("com.google.android.exoplayer:exoplayer:2.19.1")
    
    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.8.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
}

kotlin {
    serializable {
        compilerMode = "EXPLICIT"
    }
}
```

### 5.3 `gradle.properties`
```properties
org.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8
android.useAndroidX=true
android.enableJetifier=true
kotlin.code.style=official
android.nonTransitiveRClass=true
```

---

## 6. Modelos — Verificación y empaquetado

### 6.1 Checklist de modelos para APK

| Modelo | Motor | Tamaño | SHA-256 (verificar) | Licencia |
|--------|-------|--------|---------------------|----------|
| ggml-base-q5_0.bin | whisper.cpp | ~50 MiB | [verificar en whisper.cpp/models/README.md] | MIT |
| encoder.onnx + decoder.onnx + joiner.onnx + tokens.txt | sherpa-onnx | ~120 MiB total | [verificar en HF csukuangfj] | MIT |

**Regla:** No incluir modelos en repo. Script de descarga en `ModelDownloader.kt` que:
1. Verifica `local.properties` para rutas de modelos
2. Si no existen, descarga de URL oficial con SHA-256 esperado
3. Valida hash tras descarga
4. Copia a `assets/models/` o directorio interno

### 6.2 `ModelDownloader.kt` (esquema)

```kotlin
object ModelDownloader {
    data class ModelSpec(
        val name: String,
        val url: String,
        val sha256: String,
        val destination: String,
        val license: String
    )
    
    private val WHISPER_CPP_BASE_Q5_0 = ModelSpec(
        name = "whisper-base-q5_0",
        url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_0.bin",
        sha256 = "VERIFICAR_EN_REPO",
        destination = "models/whisper-base-q5_0.bin",
        license = "MIT (OpenAI)"
    )
    
    private val SHERPA_WHISPER_BASE_INT8 = listOf(
        ModelSpec("encoder", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8/resolve/main/encoder.onnx", "SHA256", "models/sherpa-base-int8/encoder.onnx", "MIT"),
        ModelSpec("decoder", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8/resolve/main/decoder.onnx", "SHA256", "models/sherpa-base-int8/decoder.onnx", "MIT"),
        ModelSpec("joiner", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8/resolve/main/joiner.onnx", "SHA256", "models/sherpa-base-int8/joiner.onnx", "MIT"),
        ModelSpec("tokens", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base-int8/resolve/main/tokens.txt", "SHA256", "models/sherpa-base-int8/tokens.txt", "MIT")
    )
    
    suspend fun ensureModels(context: Context): Result<List<File>> { ... }
}
```

---

## 7. Benchmark Runner — diseño

### 7.1 `BenchmarkRunner.kt` (interfaz)

```kotlin
interface AsrEngine {
    suspend fun initialize(modelPath: String): Result<Unit>
    suspend fun transcribe(audioPath: String, config: TranscribeConfig): Result<TranscribeResult>
    suspend fun transcribeStreaming(audioPath: String, config: TranscribeConfig, listener: SegmentListener): Result<TranscribeResult>
    fun shutdown()
}

data class TranscribeConfig(
    val language: String = "es",
    val enableVad: Boolean = true,
    val chunkSizeMs: Int = 500,
    val maxThreads: Int = 4,
    val checkpointEvery: Int = 10
)

data class TranscribeResult(
    val fullText: String,
    val segments: List<Segment>,
    val metrics: BenchmarkMetrics
)

data class Segment(
    val t0: Double,  // segundos
    val t1: Double,
    val text: String,
    val words: List<WordTimestamp>? = null
)

data class WordTimestamp(
    val word: String,
    val start: Double,
    val end: Double,
    val probability: Float
)

data class BenchmarkMetrics(
    val totalTimeMs: Long,
    val rtf: Double,           // real-time factor
    val peakMemoryMb: Long,
    val initTimeMs: Long,
    val firstTokenLatencyMs: Long,
    val segmentsCount: Int,
    val wer: Double? = null,   // si hay referencia
    val cer: Double? = null,
    val nameErrorRate: Double? = null
)

interface SegmentListener {
    fun onSegment(segment: Segment, progress: Float)
    fun onProgress(percent: Float, etaSeconds: Long)
    fun onError(error: Throwable)
}
```

### 7.2 Implementaciones motor

```kotlin
// WhisperCppEngine.kt
class WhisperCppEngine : AsrEngine {
    private var nativeContext: Long = 0
    
    external fun nativeInit(modelPath: String): Int
    external fun nativeFree()
    external fun nativeTranscribe(audioPath: String, config: TranscribeConfig): TranscribeResult
    external fun nativeTranscribeStreaming(audioPath: String, config: TranscribeConfig, listener: SegmentListener): TranscribeResult
    
    companion object {
        init { System.loadLibrary("whisper_jni") }
    }
}

// SherpaOnnxEngine.kt
class SherpaOnnxEngine : AsrEngine {
    private var recognizer: OnlineRecognizer? = null
    
    override suspend fun initialize(modelPath: String): Result<Unit> {
        // Cargar encoder/decoder/joiner/tokens desde modelPath
        val config = OnlineRecognizerConfig().apply {
            featConfig.samplingRate = 16000
            modelConfig.encoder = "$modelPath/encoder.onnx"
            modelConfig.decoder = "$modelPath/decoder.onnx"
            modelConfig.joiner = "$modelPath/joiner.onnx"
            modelConfig.tokens = "$modelPath/tokens.txt"
            decodingMethod = "greedy_search"
        }
        recognizer = OnlineRecognizer(config)
        return Result.success(Unit)
    }
    // ... implementar transcribeStreaming con callbacks
}
```

---

## 8. Build reproducible — checklist

- [ ] `gradle-wrapper.properties` fija versión Gradle (8.3)
- [ ] `local.properties` **no** en git (SDK/NDK paths)
- [ ] NDK version fijada en `android.ndkVersion = "25.2.9519653"` en `build.gradle.kts`
- [ ] Versiones de dependencias en `gradle/libs.versions.toml` (TOML catalog)
- [ ] Modelos: SHA-256 documentados en `docs/ASR-002-MODELS-SHA256.md`
- [ ] ProGuard rules para preservar JNI names
- [ ] `minSdk 26`, `targetSdk 34`, `compileSdk 34`
- [ ] `abiFilters arm64-v8a` only (benchmark específico)
- [ ] Firmado: debug keystore para desarrollo, release keystore separado (no en repo)

---

## 9. Ejecución benchmark en dispositivo

```bash
# 1. Conectar Edge 50 Pro (USB debugging)
adb devices

# 2. Build e instalar
cd benchmark-apk
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk

# 3. Ejecutar benchmark (desde app UI o CLI)
# La app debe:
# - Permitir seleccionar motor (whisper.cpp / sherpa-onnx)
# - Seleccionar modelo (base-q5_0 / base-int8)
# - Cargar audio de prueba (assets o Storage Access Framework)
# - Ejecutar 3 repeticiones
# - Guardar resultados JSON en almacenamiento interno
# - Exportar resultados (Share intent → PC)

# 4. Recoger resultados
adb pull /sdcard/Android/data/com.example.asrbenchmark/files/benchmarks/ .
```

---

## 10. Limitaciones conocidas

| Limitación | Impacto | Mitigación |
|------------|---------|------------|
| No hay Edge 50 Pro físico | No hay métricas reales | Documentar como "pendiente medición" |
| Modelos grandes (>1.5 GiB) | OOM probable | Solo tiny/base cuantificados en APK |
| sherpa-onnx AAR size | APK ~120 MiB | Acceptable para benchmark; optimizar en release |
| whisper.cpp JNI manual | Mantenimiento extra | Considerar fork whisper.android upstream |
| VAD parameters tuning | Afecta segmentación | Exponer en UI benchmark para prueba |

---

## 11. Próximos pasos

1. Crear estructura `benchmark-apk/` con Gradle wrapper
2. Implementar `WhisperCppEngine` + JNI + CMake
3. Integrar sherpa-onnx AAR (descargar v2.0.3)
4. Implementar `BenchmarkRunner` con UI simple
5. Añadir corpus de prueba (assets/test-audio/) con licencia verificada
6. Scripts de descarga modelos con verificación SHA-256
7. Tests unitarios e instrumentados
8. Documentar en `docs/ASR-002-ANDROID-BUILD.md` (este archivo)