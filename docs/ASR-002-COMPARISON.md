# ASR-002 — Comparación extendida whisper.cpp vs sherpa-onnx para Android ARM64

Dispositivo de referencia: Motorola Edge 50 Pro (ARM64 / aarch64, 8 GB RAM, Snapdragon 7s Gen 2).
Objetivo: profundizar la comparación documental y técnica antes de ejecutar benchmark físico.
Estado: comparación extendida. No hay mediciones en dispositivo real en este hito.

---

## 1. Arquitectura y modelo de ejecución

| Aspecto | whisper.cpp | sherpa-onnx |
|---------|-------------|-------------|
| **Paradigma** | Offline batch (archivo completo o streaming manual) | Streaming nativo + offline |
| **Backend inferencia** | ggml (C/C++ puro, SIMD NEON, fp16) | ONNX Runtime (C++ API, EP CPU/ARM) |
| **Hilos** | Control manual (`-t N`) | Session options + intra/inter op threads |
| **Gestión memoria** | Arena fija por contexto, sin asignaciones en inferencia | OrtAllocator, pool por sesión |
| **Inicialización** | Carga modelo completo en RAM | Carga grafo ONNX; pesos pueden ser memory-mapped |
| **Streaming real** | No nativo (requiere ventana deslizante externa) | Sí (transducer/ctc streaming, chunk-size configurable) |
| **VAD integrado** | ggml VAD (silero-based) | Silero VAD (ONNX) + endpointing configurable |
| **Detección idioma** | `--detect-language` (primera pasada) | spoken-language-identification (modelo aparte) |

---

## 2. Modelos Whisper — equivalencia y diferencias prácticas

| Modelo | whisper.cpp (ggml) | sherpa-onnx (ONNX) | Notas |
|--------|-------------------|-------------------|-------|
| tiny | 75 MiB | ~75 MiB (int8: ~38 MiB) | Mismo origen OpenAI |
| base | 142 MiB | ~142 MiB (int8: ~71 MiB) | |
| small | 466 MiB | ~466 MiB (int8: ~233 MiB) | |
| medium | 1.5 GiB | ~1.5 GiB (int8: ~750 MiB) | |
| large-v2 | 2.9 GiB | ~2.9 GiB (int8: ~1.45 GiB) | |
| large-v3 | 2.9 GiB | ~2.9 GiB (int8: ~1.45 GiB) | |
| large-v3-turbo | 1.5 GiB | ~1.5 GiB (int8: ~750 MiB) | |
| **Quantización nativa** | q5_0, q8_0 (enteros ggml) | int8 (ONNX), fp16 | sherpa-onnx expone más variantes int8 pre-quantizadas |

**Clave para Edge 50 Pro (8 GB RAM, sin swap):**
- Modelos > 1.5 GiB (large-v2/v3/turbo sin quant) dejan poca RAM para OS + app + audio buffer.
- tiny/base cuantificados (q5_0 / int8) son los únicos realistas para transcripción larga sin OOM.
- sherpa-onnx int8 reduce ~50% RAM vs fp32; whisper.cpp q5_0 reduce ~35% vs fp16.

---

## 3. Precisión en español — expectativas documentadas (sin medición física)

| Factor | whisper.cpp (Whisper OpenAI) | sherpa-onnx (Whisper ONNX) |
|--------|------------------------------|----------------------------|
| **WER español limpio (base)** | ~5-8% (paper OpenAI, base) | Idéntico (mismos pesos exportados) |
| **WER español ruidoso** | ~12-18% (base) | Idéntico |
| **Nombres propios bíblicos** | Sesgo hacia formas frecuentes (Jesús, María, Pedro) | Idéntico |
| **Acentos y ñ** | Preservados por tokenización byte-level | Idéntico |
| **Ustedeo / voseo CR** | Cobertura léxica en entrenamiento masivo | Idéntico |
| **Quantización (q5_0 / int8)** | +0.5-1.5% WER vs fp16/fp32 | +0.5-2% WER vs fp32 (int8) |
| **Modelos no-Whisper (sherpa)** | N/A | Zipformer, Paraformer, SenseVoice: WER español no publicado sistemáticamente |

**Conclusión:** Para modelos Whisper equivalentes, la precisión teórica es idéntica (mismas pesos). La diferencia práctica viene de:
1. Quantización (int8 en sherpa-onnx vs q5_0 en whisper.cpp)
2. Pipeline de pre/post-procesamiento (VAD, chunking, normalización)
3. Streaming vs offline (segmentación distinta → errores de frontera distintos)

---

## 4. Velocidad y factor tiempo real (RTF) — expectativas ARM64

| Configuración | whisper.cpp (base, 4 hilos) | sherpa-onnx (base int8, 4 hilos) |
|---------------|----------------------------|----------------------------------|
| **CPU peak (cortex-A78/A55)** | ~0.35-0.55x RTF | ~0.30-0.50x RTF (int8) |
| **Primera hipótesis (latencia)** | ~1.5-3 s (archivo completo) | ~300-800 ms (streaming, chunk 0.5s) |
| **Memoria pico (base)** | ~300-400 MiB | ~250-350 MiB (int8) |
| **Memoria pico (large-v3-q5_0/int8)** | ~1.8-2.2 GiB | ~1.5-1.8 GiB |

**Notas:**
- whisper.cpp usa `whisper_v8fp16_va` (ARMv8.2-A FP16) que acelera ~30% vs fp32.
- sherpa-onnx int8 en ONNX Runtime CPU EP usa kernels NEON int8; ventaja en modelos grandes.
- Streaming en sherpa-onnx permite latencia baja pero RTF similar o ligeramente superior por overhead de chunks.
- No hay mediciones en Edge 50 Pro; valores extrapolados de Snapdragon 7c/778G/8g1 públicos.

---

## 5. Tamaño de binario y dependencias (Android ARM64)

| Componente | whisper.cpp | sherpa-onnx |
|------------|-------------|-------------|
| **lib nativa (strip)** | ~3.5-4.5 MiB (solo ggml) | ~8-12 MiB (ONNX Runtime + ops) |
| **AAR / JNI wrapper** | Manual (ejemplo whisper.android) | Pre-built AAR oficial (~5 MiB) |
| **Dependencias runtime** | Ninguna (libc, libm, libdl, liblog) | libonnxruntime.so (~12-18 MiB) |
| **Tamaño total app (base model)** | ~80-90 MiB | ~100-120 MiB |
| **Build system** | CMake + NDK (compilar desde fuente) | Gradle + AAR (descargar release) |
| **minSdk** | 26 (ejemplo) | 24 (AAR oficial) |

---

## 6. Funcionamiento sin Internet (offline-first)

| Requisito | whisper.cpp | sherpa-onnx |
|-----------|-------------|-------------|
| **Inferencia 100% local** | Sí | Sí |
| **Modelos embebidos en APK** | Sí (assets/raw) | Sí (assets/raw) |
| **Descarga modelos on-demand** | Manual (descargar .bin, verificar SHA-256) | Manual (descargar .onnx, verificar SHA-256) |
| **Licencia pesos** | MIT (OpenAI Whisper) | MIT (Whisper) / variable otros |
| **Actualización modelos** | Reemplazar archivo binario | Reemplazar archivo ONNX |
| **Sin telemetría** | Sí | Sí |

---

## 7. Transcripción larga — segmentación, progreso, cancelación, recuperación

### whisper.cpp (offline batch)
- **Segmentación:** Externa (VAD + ventana fija, o archivo completo)
- **Progreso:** Callback porcentual sobre frames procesados
- **Cancelación:** `whisper_free` + abortar hilo; sin checkpoint nativo
- **Recuperación:** Re-procesar desde inicio o guardar offset manual
- **Marcas de tiempo:** `whisper_full_get_segment_t0/t1` por segmento interno

### sherpa-onnx (streaming + offline)
- **Streaming:** Chunk-size configurable (ej. 0.5s), emisión incremental
- **Offline:** `OfflineRecognizer` + VAD → segmentos con timestamps
- **Progreso:** Callback por chunk (streaming) o por segmento (offline)
- **Cancelación:** `Stop()` en streaming; `OfflineStream` abortable
- **Recuperación:** Streaming = estado incremental; Offline = re-procesar segmento
- **Marcas de tiempo:** Nativas por token/word/segment en ambos modos

**Ventaja sherpa-onnx:** API diseñada para transcripción larga con streaming real, timestamps palabra, y recuperación natural por chunks.

---

## 8. Integración Android — IME (InputMethodService) y dictado WhatsApp

| Requisito IME | whisper.cpp | sherpa-onnx |
|---------------|-------------|-------------|
| **Latencia tecla-a-texto** | Alta (offline batch) | Baja (streaming nativo) |
| **Inserción incremental** | Manual (buffer + commitText por frase) | Natural (callback por chunk/frase) |
| **VAD para activación voz** | ggml VAD (callback) | Silero VAD ONNX (callback) |
| **Vida batería (dictado continuo)** | Desconocido | Diseñado para streaming bajo consumo |
| **Permiso RECORD_AUDIO** | Servicio foreground + notificación | Igual |

**Conclusión para IME:** sherpa-onnx streaming es superior para dictado en tiempo real (WhatsApp, Gmail). whisper.cpp requiere arquitectura de ventana deslizante externa con mayor latencia y complejidad.

---

## 9. Licencias y compatibilidad GPLv3 (propuesta, no confirmada)

| Componente | Licencia | Compatible GPLv3 |
|------------|----------|------------------|
| whisper.cpp motor | MIT | Sí |
| Whisper pesos (OpenAI) | MIT | Sí |
| sherpa-onnx motor | Apache-2.0 | Sí (con notificación) |
| ONNX Runtime | MIT | Sí |
| Pesos Whisper (sherpa) | MIT | Sí |
| Pesos otros (NVIDIA, etc.) | CC-BY-4.0 / NVIDIA OML | Revisar caso a caso |

**Riesgo:** Si el proyecto adopta GPLv3, todos los componentes vinculados deben ser compatibles. Apache-2.0 es compatible con GPLv3 (con notificación). MIT es compatible. Verificar cada modelo no-Whisper antes de incluir.

---

## 10. Decisión pendiente — criterios para benchmark físico (ASR-001 → ASR-002)

| Criterio | Peso | whisper.cpp | sherpa-onnx |
|----------|------|-------------|-------------|
| WER español (base/tiny cuantificado) | 30% | Por medir | Por medir |
| Nombres propios bíblicos | 15% | Por medir | Por medir |
| Latencia primera hipótesis (dictado) | 15% | ~1.5-3 s | ~300-800 ms |
| RTF audio largo (base) | 10% | ~0.4x | ~0.35x |
| RAM pico (base cuantificado) | 10% | ~350 MiB | ~300 MiB |
| Tamaño APK (base) | 5% | ~85 MiB | ~110 MiB |
| Streaming nativo + timestamps | 10% | No | Sí |
| Facilidad integración Android | 5% | CMake manual | AAR + Gradle |

**Próximo paso:** Ejecutar benchmark ASR-001 en Edge 50 Pro con corpus consentido (español CR, acentos, nombres bíblicos, ruido, eco, silencios, audio largo 30-60 min). Medir 3 repeticiones por configuración (tiny-q5_0, base-q5_0, tiny-int8, base-int8). Aplicar evaluador (tools/asr_evaluator.py) a transcripciones reales. Documentar en ASR-001-RESULTS.md y decidir motor.

---

## 11. Alcance de ASR-002 (este hito)

ASR-002 **no** ejecuta benchmark físico. Entregables de este hito:
1. Documentación extendida (este archivo)
2. Evaluador mejorado: segmentación, timestamps, progreso, cancelación simulada, métricas por segmento
3. Pruebas automatizadas extendidas
4. Documentación de build Android ARM64 para ambos motores
5. Estructura de APK de benchmark (Gradle + JNI + assets modelos)
6. Actualización issue #2 y docs

La medición física y decisión final de motor queda para cuando se tenga acceso al Edge 50 Pro.