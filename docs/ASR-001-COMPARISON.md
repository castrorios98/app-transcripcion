# ASR-001 — Comparación de motores ASR para Android ARM64

Dispositivo de referencia: Motorola Edge 50 Pro (ARM64 / aarch64, gama media).
Objetivo: comparar whisper.cpp y sherpa-onnx antes de elegir el motor ASR definitivo.
Estado: SOLO comparación documental. No se ha ejecutado benchmark en el dispositivo.
No se selecciona definitivamente ningún motor aquí.

## 1. whisper.cpp

- Repositorio: github.com/ggml-org/whisper.cpp
- Licencia del motor: MIT
- Licencia de los pesos del modelo Whisper: MIT (OpenAI, 2022)
- Soporte Android: sí (examples/whisper.android), NDK/CMake, arm64-v8a, armeabi-v7a, x86, x86_64
- minSdk: 26 (ejemplo de referencia), compileSdk 34, NDK 25.2.9519653
- CPU primero; aceleración opcional (GPU/NPU tras medición)
- ARM64 (arm64-v8a) compila con `-march=armv8.2-a+fp16` (whisper_v8fp16_va)
- Sin red durante inferencia; modelos descargables con versión y SHA-256
- Formato de modelo: ggml/gguf binario convertido desde PyTorch (OpenAI)
- Quantización: entera, variantes `-q5_0`
- VAD integrado
- Versión estable observada: v1.8.x (v1.8.3, enero 2026)

### Modelos Whisper disponibles (whisper.cpp, ggml)

| Modelo | Disco | Multilingüe | Quantización | Notas |
|--------|-------|-------------|--------------|-------|
| tiny | 75 MiB | sí | no | recomendado para Android |
| tiny.en | 75 MiB | no (solo inglés) | no | |
| base | 142 MiB | sí | no | recomendado para Android |
| base.en | 142 MiB | no | no | |
| small | 466 MiB | sí | no | |
| small.en | 466 MiB | no | no | |
| medium | 1.5 GiB | sí | no | |
| large-v1 | 2.9 GiB | sí | no | |
| large-v2 | 2.9 GiB | sí | no | |
| large-v2-q5_0 | 1.1 GiB | sí | q5_0 | |
| large-v3 | 2.9 GiB | sí | no | |
| large-v3-q5_0 | 1.1 GiB | sí | q5_0 | |
| large-v3-turbo | 1.5 GiB | sí | no | |
| large-v3-turbo-q5_0 | 547 MiB | sí | q5_0 | |

Regla: los modelos son multilingües salvo que el nombre termine en `.en`. El español (`es`) está soportado por todos los modelos multilingües.

## 2. sherpa-onnx

- Repositorio: github.com/k2-fsa/sherpa-onnx
- Licencia del motor: Apache-2.0
- Licencia de los pesos: varía por modelo (Whisper: MIT/OpenAI; otros: Apache-2.0, CC-BY-4.0, NVIDIA Open Model License, etc.)
- Soporte Android ARM64: sí (arm64-v8a, armeabi-v7a, x86, x86_64; API 24+)
- Pre-built AAR y shared libraries en Releases (sherpa-onnx-v2.0.3-android.tar.bz2)
- Backend: ONNX Runtime (MIT)
- Modos: streaming y no-streaming (offline)
- Además de Whisper: Zipformer, Paraformer, SenseVoice, Moonshine, NeMo/CTC, FireRed, Qwen3 ASR, telespeech
- Modelo de idioma detectado opcional (spoken language identification)
- Versión observada: 2.0.3

### Modelos Whisper en sherpa-onnx (exportados a ONNX, repos csukuangfj / releases)

- tiny, tiny.en, base, base.en, small, small.en, medium, medium.en, large-v1, large-v2, large-v3, turbo, distil-small.en, distil-medium.en, distil-large-v2, distil-large-v3, distil-large-v3.5
- Regla: los que terminan en `.en` son solo inglés; los demás son multilingües (incluido español).
- Variantes quantizadas int8 disponibles para varios modelos.

## 3. Comparativa relevante para el Edge 50 Pro

| Aspecto | whisper.cpp | sherpa-onnx |
|---------|-------------|-------------|
| Licencia motor | MIT | Apache-2.0 |
| Android ARM64 | sí (NDK/CMake, arm64-v8a) | sí (AAR, arm64-v8a, API 24+) |
| minSdk ejemplo | 26 | 24 (wheels/AAR) |
| Optimización ARM64 | `-march=armv8.2-a+fp16` | ONNX Runtime CPU/ARM |
| Modelos multilingüe | Whisper (ggml) | Whisper + otros (ONNX) |
| Quantización | q5_0 (enteros) | int8 (varios modelos) |
| Streaming | no nativo (offline) | sí (streaming + offline) |
| VAD | integrado | sí (silero-vad) |
| Red en inferencia | no | no |
| Dependencia principal | ggml (C/C++, sin deps) | ONNX Runtime |
| Modelo más pequeño recomendado | tiny / base | tiny / base |
| Modelo más pesado | large-v3 (2.9 GiB) | large-v3 (2.9 GiB) |

Consideración Edge 50 Pro: gama media, RAM limitada. Modelos grandes (large-v2/v3, 2.9 GiB) probablemente no quepan ni sean prácticos; tiny/base son los candidatos realistas para el dispositivo. La cuantización (q5_0 / int8) reduce huella de memoria a costa de posible pérdida de precisión. Debe medirse en el dispositivo físico (WER, latencia, RAM, temperatura, batería) antes de decidir.

## 4. Licencia

- whisper.cpp motor: MIT. Pesos Whisper: MIT (OpenAI).
- sherpa-onnx motor: Apache-2.0. ONNX Runtime: MIT. Pesos: dependen del modelo (revisar cada uno; OpenAI Whisper = MIT; NVIDIA Canary/Parakeet = CC-BY-4.0 o NVIDIA Open Model License).
- El repositorio app-transcripcion aún no adopta licencia definitiva (GPLv3 propuesta, no confirmada). Ver compatibilidad antes de vincular cualquier motor o modelo.

## 5. Conclusión parcial

Ambos motores son viables en Android ARM64 y admiten modelos multilingües con soporte para español y cuantización. whisper.cpp es más ligero (sin dependencias, optimizaciones ARM NEON/fp16). sherpa-onnx ofrece más variantes de modelo y modo streaming. No hay evidencia de rendimiento sobre el Edge 50 Pro; la decisión del motor queda pendiente del benchmark ASR-001 en el dispositivo físico.
