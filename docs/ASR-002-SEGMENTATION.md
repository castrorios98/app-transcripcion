# ASR-002 — Transcripción larga por segmentos: diseño y algoritmo

Objetivo: definir la arquitectura de transcripción de audios largos (30-120 min) con progreso, cancelación, recuperación y marcas de tiempo, compatible con whisper.cpp (offline) y sherpa-onnx (streaming/offline).

---

## 1. Requisitos funcionales

| ID | Requisito | Prioridad |
|----|-----------|-----------|
| FR-01 | Procesar audio > 30 min sin OOM en 8 GB RAM | Crítica |
| FR-02 | Emitir texto incremental con timestamps (segmento/palabra) | Crítica |
| FR-03 | Reportar progreso 0-100% cada N segundos | Alta |
| FR-04 | Cancelar en cualquier momento, liberar recursos | Alta |
| FR-05 | Recuperar sesión tras interrupción (app kill, crash, batería) | Alta |
| FR-06 | Exportar TXT, SRT, VTT con timestamps | Media |
| FR-07 | Modo dictado (streaming baja latencia) y modo archivo (offline batch) | Crítica |

---

## 2. Estrategia de segmentación

### 2.1 Niveles de segmentación

```
Audio completo (fuente)
    │
    ├─ Nivel 1: Chunks de VAD (Voice Activity Detection)
    │   └─ Duración: 0.5-30 s (silencios cortados)
    │
    ├─ Nivel 2: Ventanas de inferencia (motor ASR)
    │   ├─ whisper.cpp: archivo completo O ventana fija (ej. 30 s) con solape
    │   └─ sherpa-onnx: streaming chunks (ej. 0.5 s) O offline segments
    │
    └─ Nivel 3: Segmentos de salida (timestamps + texto)
        └─ Alineados a Nivel 1 (VAD) o Nivel 2 (motor)
```

### 2.2 Algoritmo unificado (agnóstico al motor)

```python
def transcribe_long_audio(audio_path, engine, config):
    """
    engine: 'whisper.cpp' | 'sherpa-onnx-streaming' | 'sherpa-onnx-offline'
    config: dict con chunk_size, vad_params, overlap, etc.
    """
    # 1. VAD previo (común) → segmentos de voz con timestamps absolutos
    vad_segments = run_vad(audio_path, config.vad)  # [(t0, t1), ...]
    
    # 2. Para cada segmento VAD, procesar con motor
    results = []
    for i, (t0, t1) in enumerate(vad_segments):
        if cancelled(): break
        
        progress = i / len(vad_segments)
        report_progress(progress, t0, t1)
        
        # Extraer chunk de audio [t0, t1]
        chunk = extract_audio(audio_path, t0, t1)
        
        # Inferencia según motor
        if engine == 'whisper.cpp':
            seg_result = whisper_cpp_transcribe(chunk, config)
        elif engine.startswith('sherpa-onnx'):
            seg_result = sherpa_onnx_transcribe(chunk, engine, config)
        
        # Ajustar timestamps a absoluto
        seg_result = shift_timestamps(seg_result, t0)
        results.append(seg_result)
        
        # Checkpoint periódico (cada N segmentos)
        if i % config.checkpoint_every == 0:
            save_checkpoint(results, i, audio_path)
    
    # 3. Merge y post-procesamiento
    merged = merge_segments(results, config.merge_gap)
    return merged
```

---

## 3. Detalle por motor

### 3.1 whisper.cpp (offline batch + ventana deslizante)

**Limitación:** No tiene streaming nativo. Solución: ventana fija con solape.

```c
// Parámetros recomendados Edge 50 Pro
#define WINDOW_MS       30000   // 30 s ventana
#define OVERLAP_MS      2000    // 2 s solape
#define MAX_SEGMENTS    200     // límite seguridad

// Flujo:
// 1. VAD → segmentos voz
// 2. Agrupar segmentos VAD en ventanas de ~30 s
// 3. Por ventana: whisper_full(ctx, params, audio, n_samples)
// 4. Extraer segmentos internos con t0/t1 relativos
// 5. Convertir a absolutos + merge con solape (deduplicar overlap)
```

**Checkpoint:** Guardar `(window_index, accumulated_text, last_timestamp)` cada N ventanas.

**Cancelación:** `whisper_free(ctx)` + liberar buffers. Re-inicio desde último checkpoint.

### 3.2 sherpa-onnx Streaming (OnlineRecognizer)

```cpp
// Configuración recomendada
OnlineRecognizerConfig cfg;
cfg.feat_config.sampling_rate = 16000;
cfg.model_config.tokens = "tokens.txt";
cfg.model_config.encoder = "encoder.onnx";
cfg.model_config.decoder = "decoder.onnx";
cfg.model_config.joiner = "joiner.onnx";
cfg.decoding_method = "greedy_search";
cfg.max_active_paths = 4;
cfg.chunk_size = 0.5;  // segundos

OnlineRecognizer recognizer(cfg);
OnlineStream stream = recognizer.CreateStream();

// Loop: leer audio en chunks de 0.5s (8000 samples @ 16kHz)
while (read_chunk(audio, chunk)) {
    if (cancelled) break;
    stream.AcceptWaveform(16000, chunk.data(), chunk.size());
    
    while (recognizer.IsReady(stream)) {
        recognizer.DecodeStream(stream);
    }
    
    // Resultado incremental
    auto result = recognizer.GetResult(stream);
    emit_segment(result.text, result.timestamps, global_offset);
    
    progress = processed_samples / total_samples;
    report_progress(progress);
    
    // Checkpoint: serializar stream state (si ONNX Runtime lo permite)
    // O guardar offset actual + texto acumulado
}

// Final flush
recognizer.DecodeStream(stream);
auto final = recognizer.GetResult(stream);
```

**Ventaja:** Estado incremental nativo, timestamps por token, latencia ~chunk_size.

### 3.3 sherpa-onnx Offline (OfflineRecognizer + VAD)

```cpp
OfflineRecognizer recognizer(offline_cfg);

// VAD integrado o externo → segmentos
auto vad = sherpa_onnx::CreateVad(vad_cfg);
std::vector<SherpaOnnxVadSegment> segments = vad.ExtractSegments(audio);

for (auto& seg : segments) {
    if (cancelled) break;
    
    OfflineStream stream = recognizer.CreateStream();
    stream.AcceptWaveform(seg.samples, seg.n_samples);
    recognizer.DecodeStream(stream);
    
    auto result = recognizer.GetResult(stream);
    // result tiene timestamps por palabra/segmento
    emit_segment(result.text, result.timestamps, seg.start_time);
    
    progress = seg.index / segments.size();
    report_progress(progress);
}
```

---

## 4. Persistencia y recuperación (Checkpointing)

### 4.1 Formato de checkpoint (JSON)

```json
{
  "version": 1,
  "audio_path": "/storage/emulated/0/Download/sermon.opus",
  "audio_duration_sec": 3642.5,
  "engine": "sherpa-onnx-streaming",
  "model": "whisper-base-int8",
  "config": {
    "chunk_size": 0.5,
    "vad_threshold": 0.5,
    "checkpoint_every": 10
  },
  "progress": {
    "processed_segments": 47,
    "total_segments": 182,
    "last_timestamp_sec": 943.2,
    "percent": 25.8
  },
  "results": [
    {"t0": 0.0, "t1": 12.3, "text": "En el principio...", "words": [...]},
    ...
  ],
  "sha256_audio": "a1b2c3...",
  "created_at": "2026-12-07T12:00:00Z"
}
```

### 4.2 Estrategia de recuperación

1. **App kill / crash:** Al reabrir, escanear directorio checkpoints. Ofrecer "Continuar" o "Reiniciar".
2. **Validación:** Verificar `sha256_audio` y duración. Si cambió → reiniciar.
3. **Reanudación:** Cargar `results` hasta `last_timestamp`. Continuar desde segmento siguiente.
4. **Limpieza:** Borrar checkpoints antiguos (> 7 días) al iniciar app.

---

## 5. Métricas de progreso para UI

| Métrica | Cálculo | Frecuencia |
|---------|---------|------------|
| % completado | `segmentos_procesados / total_segmentos_vad` | Cada segmento |
| Tiempo estimado restante | `(duración_total - timestamp_actual) / velocidad_promedio` | Cada 5 seg |
| Velocidad actual (RTF) | `duración_audio_procesado / tiempo_real_transcurrido` | Cada segmento |
| RAM actual | `Debug.getPss()` / 1024² | Cada 10 seg |

---

## 6. Exportación formato estándar

### 6.1 TXT (texto plano)
```
En el principio creó Dios los cielos y la tierra.
La tierra estaba desordenada y vacía...
```

### 6.2 SRT (subtítulos)
```
1
00:00:00,000 --> 00:00:12,340
En el principio creó Dios los cielos y la tierra.

2
00:00:12,340 --> 00:00:25,100
La tierra estaba desordenada y vacía...
```

### 6.3 VTT (WebVTT)
```
WEBVTT

00:00:00.000 --> 00:00:12.340
En el principio creó Dios los cielos y la tierra.

00:00:12.340 --> 00:00:25.100
La tierra estaba desordenada y vacía...
```

---

## 7. Manejo de errores y silencios

| Situación | Acción |
|-----------|--------|
| VAD detecta silencio largo (> 30s) | Insertar marcador `[silencio]` opcional, no inventar texto |
| Motor devuelve texto vacío en segmento voz | Log warning, continuar, no insertar basura |
| OOM / crash nativo | Capturar señal, guardar checkpoint de emergencia, reiniciar motor |
| Audio corrupto / formato no soportado | Error temprano en VAD, notificar usuario |
| Cancelación usuario | Guardar checkpoint, liberar recursos, permitir reanudar |

---

## 8. Configuración recomendada Edge 50 Pro

```json
{
  "engine": "sherpa-onnx-streaming",
  "model": "whisper-base-int8",
  "vad": {
    "threshold": 0.5,
    "min_silence_ms": 800,
    "min_speech_ms": 250,
    "window_ms": 100
  },
  "streaming": {
    "chunk_size_sec": 0.5,
    "max_batch_size": 1
  },
  "checkpoint": {
    "every_n_segments": 10,
    "dir": "app_transcripcion/checkpoints"
  },
  "output": {
    "formats": ["txt", "srt", "vtt"],
    "include_word_timestamps": true
  },
  "resources": {
    "max_threads": 4,
    "memory_limit_mb": 2048
  }
}
```

---

## 9. Pruebas automatizadas (sin dispositivo físico)

### 9.1 Simulador de segmentación (Python, stdlib)

```python
def test_segmentation_algorithm():
    # Audio simulado: 10 segmentos VAD de 30s cada uno
    vad_segments = [(i*30, (i+1)*30) for i in range(10)]
    
    # Mock engine: devuelve texto con timestamps relativos
    def mock_engine(chunk, t0, t1):
        return {
            "segments": [{"t0": 0, "t1": t1-t0, "text": f"Segmento {t0}-{t1}"}]
        }
    
    results = transcribe_long_audio_simulated(vad_segments, mock_engine)
    
    # Verificar timestamps absolutos
    assert results[0]["t0"] == 0
    assert results[0]["t1"] == 30
    assert results[9]["t0"] == 270
    assert results[9]["t1"] == 300
    
    # Verificar progreso
    assert len(results) == 10
    
    # Verificar checkpoint
    checkpoint = load_checkpoint()
    assert checkpoint["progress"]["processed_segments"] == 5
```

### 9.2 Casos de prueba obligatorios

| Caso | Descripción |
|------|-------------|
| TC-01 | Audio 5 min, 10 segmentos VAD, sin cancelación |
| TC-02 | Audio 60 min, 120 segmentos, checkpoint cada 10 |
| TC-03 | Cancelación en segmento 50, reanudación desde checkpoint |
| TC-04 | Audio con silencios largos (VAD los omite) |
| TC-05 | Motor falla en segmento N, recuperación y continuación |
| TC-06 | Exportación TXT/SRT/VTT con timestamps correctos |
| TC-07 | Cambio de modelo entre sesiones (invalidar checkpoint) |

---

## 10. Integración con evaluador ASR (tools/asr_evaluator.py)

Extender evaluador para métricas por segmento:

```python
def evaluate_segmented(reference_segments, hypothesis_segments):
    """
    reference_segments: [{"t0": 0, "t1": 10, "text": "..."}, ...]
    hypothesis_segments: [{"t0": 0, "t1": 10, "text": "..."}, ...]
    """
    # Alinear por timestamp (t0/t1) en lugar de solo texto
    # Calcular WER/CER por segmento + global
    # Métricas de timestamp drift (desviación t0/t1)
    # Métricas de cobertura temporal
    pass
```

---

## 11. Próximos pasos

1. Implementar `tools/asr_segmenter.py` con algoritmo unificado + mocks
2. Extender `tools/asr_evaluator.py` con `evaluate_segmented()`
3. Añadir tests en `tests/test_asr_segmenter.py` y `tests/test_asr_evaluator_extended.py`
4. Documentar build Android en `docs/ASR-002-ANDROID-BUILD.md`
5. Crear estructura APK benchmark en `benchmark-apk/`