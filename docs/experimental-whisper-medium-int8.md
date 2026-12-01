# Experimental Whisper Medium multilingual INT8

Research/integration notes for Phase 8C.1. **Production default remains Whisper Small.** Medium is debug-diagnostics only and is **not** a drop-in ONNX file swap.

## Provenance (verified locally after download)

| Item | Value |
| --- | --- |
| Source | [csukuangfj/sherpa-onnx-whisper-medium](https://huggingface.co/csukuangfj/sherpa-onnx-whisper-medium) (multilingual `medium`, **not** `medium.en`) |
| Maintainer metadata | `k2-fsa` / `model_type=whisper-medium` / `is_multilingual=1` |
| Upstream weights license | OpenAI Whisper MIT |
| Runtime packaging | sherpa-onnx ONNX INT8 export |
| Files | `medium-encoder.int8.onnx` (~357 MiB), `medium-decoder.int8.onnx` (~545 MiB), `medium-tokens.txt` (~798 KiB) |
| Local SHA-256 (downloaded 2026-11-30) | encoder `1c54582b4d829de0089f6cb63bbbdb3bf7555398bacaf855fbecf1a84dfd193e`; decoder `595d00a338a365a7bfa0ca7f296cabc639583bef770ab6130df90f49a6412747` |
| Languages | 99 codes including `fa`, `fi`, `en` |
| Geometry | `n_mels=80`, `n_text_layer=24`, `n_text_state=1024`, `n_text_ctx=448`, vocab `51865` |
| ONNX Runtime | App already uses `onnxruntime-android:1.30.0` (+ extensions for mel initializer only) |

Weights live **outside git**, on the device under:

`files/experimental-asr/whisper-medium-int8/`

Production Small files under `files/Whisper_*.onnx` are never overwritten.

## Why not file replacement?

RTranslator Small uses a custom multi-graph pipeline:

`Whisper_initializer` → `Whisper_encoder` → `Whisper_cache_initializer(_batch)` → `Whisper_decoder` → `Whisper_detokenizer`

Sherpa Medium INT8 uses:

mel → `medium-encoder.int8` (`n_layer_cross_k/v`) → iterative `medium-decoder.int8` + `medium-tokens.txt`

Tensor names, KV-cache layout, detokenizer, and batch dual-decode differ. Replacing Small ONNX files with Medium files **will not work**.

## Experimental integration

- Class: `ExperimentalWhisperMediumRecognizer` (debug source set).
- Mel frontend: reuses existing tiny production `Whisper_initializer.onnx` via Ortx (shared preprocess only; Small encoder/decoder are **not** loaded).
- Decode: greedy (beam 1), sherpa-style suppress tokens.
- Auto mode: **sequential** forced-language dual decode + mean log-prob confidence (documented difference vs Small batched dual decoder).
- Diagnostics request field: `"asr_backend":"experimental_medium_int8"` (default `"production_small"`).
- Only one backend is initialized per diagnostic process.

## Unavoidable differences vs Small

| Topic | Small (production) | Medium experimental |
| --- | --- | --- |
| Graphs | Custom 6-file family | Sherpa encoder/decoder INT8 + tokens |
| Auto dual | Batched 2-candidate decoder | Sequential two passes |
| Detokenizer | ONNX detokenizer session | Base64 token table |
| Beam | WalkieTalkie beam=1 greedy-equivalent | Explicit greedy |

No benchmark-specific decoding hacks or hardcoded sentence fixes.

## Device benchmark (Phase 8C.1 — offline FLEURS paired)

Device: Galaxy S21 Ultra, airplane mode, Wi‑Fi/data off. Commit APK `54f04a8`. Full numeric dump: `C:\RTranslatorTests\speech-benchmark\results\medium_vs_small_paired_summary.json`. Persian decision: `phase8c1_medium_decision_fa.md` in the same folder.

| Lang | Small WER mean | Medium WER mean | Small total med | Medium total med |
| --- | ---: | ---: | ---: | ---: |
| fa | 58.2% | 37.5% | 5.5 s | 75.6 s |
| fi | 29.7% | 14.6% | 5.3 s | 57.1 s |
| en | 11.4% | 5.0% | 4.5 s | 42.0 s |

Auto LID: Small 90% → Medium 100%; auto total med ~7.7 s → ~106 s. Diagnostic PSS: Small ~1.0 GB → Medium ~1.7 GB.

### Decision

**Do not replace production Small.** Medium is more accurate but ~9–14× slower and heavier in RAM; keep it debug/diagnostics-only.
