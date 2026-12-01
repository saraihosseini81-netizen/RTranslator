# Experimental Whisper Tiny spoken LID (Phase 8C.6)

Debug-only. Production ASR / hybrid enablement unchanged. No sherpa JNI.

## Compatibility note (Whisper Small)

Production Small graphs **force** a language token in the decoder prompt
(`SOT → languageID → TRANSCRIBE → …`) and dual-auto mode runs **full transcription**
for both pair languages, then compares confidence. There is **no** language-token-only
inference path on the existing Small export without a separate LID-capable graph.

## Provenance

| Item | Value |
| --- | --- |
| Package | [sherpa-onnx-whisper-tiny](https://github.com/k2-fsa/sherpa-onnx/releases/tag/asr-models) (`csukuangfj` multilingual tiny, **not** tiny.en) |
| Docs | [Spoken language identification](https://k2-fsa.github.io/sherpa/onnx/spoken-language-identification/pretrained_models.html) |
| License | OpenAI Whisper MIT weights; sherpa-onnx packaging Apache-2.0 |
| Files used | `tiny-encoder.int8.onnx` (12 937 772 B), `tiny-decoder.int8.onnx` (89 855 401 B) |
| SHA-256 | encoder `d24fb083…a434`; decoder `d2fece8d…0925` |
| Languages | 99 codes including `fa`/`fi`/`en` (tokens 50300 / 50277 / 50259) |
| Runtime | Existing `onnxruntime-android` + production `Whisper_initializer.onnx` mel frontend |

Weights outside git: `files/experimental-asr/whisper-tiny-lid-int8/`.

## Method

1. Mel via production initializer (Ortx).
2. Tiny INT8 encoder → cross K/V.
3. One decoder step with **SOT only**.
4. Argmax over Whisper language-token logits (pair-restricted for hybrid).
5. Untuned pair logit margin `0.15` → abstain.

## Diagnostics backends

- `experimental_whisper_tiny_lid` — LID only.
- `experimental_hybrid_auto_ecapa_tiny` — ECAPA confident → route; else Tiny LID; both uncertain → Small abstain fallback.

## Device results (Phase 8C.6)

APK `4e6921a`, Galaxy S21 Ultra offline. Metrics: `C:\RTranslatorTests\speech-benchmark\results\phase8c6_final_metrics.json`. Persian decision: `phase8c6_whisper_tiny_lid_decision_fa.md`.

| Suite | Result |
| --- | --- |
| Early 27 ECAPA abstains | Tiny **74.1%** / med **829 ms** vs dual **63.0%** / **3865 ms** |
| Short pair all 60 | Tiny **75%** (fa 30% / fi 95% / en 100%); med **904 ms** |
| Cascade short 30 | Combined LID **86.7%**; total med ≈3.8 s |
| Cascade switch full 24 | LID **100%** |

**Production hybrid remains disabled.**
