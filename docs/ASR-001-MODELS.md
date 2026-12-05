# ASR-001 — Modelos multilingües concretos (Whisper)

Base: OpenAI Whisper (modelos y pesos, MIT). Soporte de español (`es`) en todos los modelos multilingües (salvo variantes `.en`, solo inglés).

## whisper.cpp (ggml/gguf) — tamaños verificados en models/README.md

| Modelo | Disco | Multilingüe | Español | Quantización | Licencia pesos | Origen |
|--------|-------|-------------|---------|--------------|----------------|--------|
| tiny | 75 MiB | sí | sí | no | MIT (OpenAI) | download-ggml-model.sh |
| base | 142 MiB | sí | sí | no | MIT (OpenAI) | download-ggml-model.sh |
| small | 466 MiB | sí | sí | no | MIT (OpenAI) | download-ggml-model.sh |
| medium | 1.5 GiB | sí | sí | no | MIT (OpenAI) | download-ggml-model.sh |
| large-v2 | 2.9 GiB | sí | sí | no | MIT (OpenAI) | download-ggml-model.sh |
| large-v2-q5_0 | 1.1 GiB | sí | sí | q5_0 (entero) | MIT (OpenAI) | download-ggml-model.sh |
| large-v3 | 2.9 GiB | sí | sí | no | MIT (OpenAI) | download-ggml-model.sh |
| large-v3-q5_0 | 1.1 GiB | sí | sí | q5_0 (entero) | MIT (OpenAI) | download-ggml-model.sh |
| large-v3-turbo | 1.5 GiB | sí | sí | no | MIT (OpenAI) | download-ggml-model.sh |
| large-v3-turbo-q5_0 | 547 MiB | sí | sí | q5_0 (entero) | MIT (OpenAI) | download-ggml-model.sh |

Variantes `.en` (tiny.en, base.en, small.en, medium.en): solo inglés, NO sirven para español.

## sherpa-onnx (ONNX) — modelos disponibles (tamaños a verificar en release/HF)

| Modelo | Multilingüe | Español | Quantización | Licencia pesos | Origen |
|--------|-------------|---------|--------------|----------------|--------|
| whisper-tiny | sí | sí | no | MIT (OpenAI) | csukuangfj / release asr-models |
| whisper-tiny.en | no | no | no | MIT | |
| whisper-base | sí | sí | no | MIT | |
| whisper-base.en | no | no | no | MIT | |
| whisper-small | sí | sí | no | MIT | |
| whisper-small.en | no | no | no | MIT | |
| whisper-medium | sí | sí | no | MIT | |
| whisper-large-v1 | sí | sí | no | MIT | |
| whisper-large-v2 | sí | sí | no | MIT | |
| whisper-large-v3 | sí | sí | no | MIT | |
| whisper-turbo | sí | sí | no | MIT | |
| whisper-distil-small.en | no | no | no | MIT | |
| whisper-distil-medium.en | no | no | no | MIT | |
| whisper-distil-large-v2 | sí | sí | no | MIT | |
| whisper-distil-large-v3 | sí | sí | no | MIT | |
| whisper-distil-large-v3.5 | sí | sí | no | MIT | |

Variantes int8 cuantificadas disponibles para varios de los anteriores (ver release asr-models y huggingface.co/csukuangfj).

## Recomendación de candidatos para Edge 50 Pro (pendiente de medición)

Por limitación de RAM en gama media, los candidatos realistas son los más pequeños: tiny, base (y sus versiones cuantificadas q5_0/int8). small y superiores exceden probablemente lo práctico en el dispositivo y deben medirse antes de descartar. Ninguna selección definitiva se hace en este hito.
