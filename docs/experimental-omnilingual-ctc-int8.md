# Experimental Meta Omnilingual ASR CTC 300M v2 INT8

Research/integration notes for Phase 8C.2. **Production default remains Whisper Small.** Omnilingual is debug-diagnostics only.

## Provenance (verified locally after download)

| Item | Value |
| --- | --- |
| Upstream model | Meta `omniASR_CTC_300M_v2` ([facebookresearch/omnilingual-asr](https://github.com/facebookresearch/omnilingual-asr)) |
| License | Apache-2.0 (LICENSE in package; Meta copyright 2025) |
| Export | k2-fsa / sherpa-onnx official release asset `sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05.tar.bz2` |
| Download URL used | `https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05.tar.bz2` |
| Archive SHA-256 (computed) | `951b32409aade32bd525310bb39e9666773ba3fc611a39e817f620936d76c631` |
| `model.int8.onnx` size / SHA-256 | 365 841 453 bytes / `e3042b2f3b3ef0af2211bf99d2b4bf94a21f5ac0e9898827e7dd6d003a860e91` |
| `tokens.txt` SHA-256 | `7d99997ef207ff14c2cfe825f2aa037528ea250113cc3c6392bfe49326884ba6` |
| Vocab | 10 288 (CTC blank id `0`) |
| I/O | input `x` float `[N, num_samples]` 16 kHz mono zero-mean/unit-variance; output `logits` float `[N, num_frames, 10288]` (~20 ms frames) |
| Coverage | Meta Omnilingual 1600+ languages; training language IDs use `{lang}_{script}` (e.g. `eng_Latn`, `fas_Arab`, `fin_Latn`). CTC does **not** take these as decode inputs. |
| Runtime | Existing app `onnxruntime-android` only — **no** sherpa-onnx JNI / second native ASR runtime |
| Android ARM64 | ONNX Runtime CPU EP (same stack as Whisper) |

Weights live **outside git**, on device under:

`files/experimental-asr/omnilingual-ctc-300m-v2-int8/`

Whisper Small/Medium paths are never overwritten.

## Why ORT-only (no sherpa JNI)?

Sherpa’s omnilingual offline API is a thin CTC greedy decode over the same ONNX graph (`scripts/omnilingual-asr/test.py`). Reimplementing that decode in Java avoids packaging a second native stack and native-library conflicts with the existing ORT/Ortx/fastText/bergamot libs.

## Experimental integration

- Class: `ExperimentalOmnilingualCtcRecognizer` (debug source set).
- Diagnostics: `"asr_backend":"experimental_omnilingual_ctc_int8"`.
- Decode: greedy CTC collapse, blank=`0` (sherpa-compatible).
- Language fields on requests are accepted for harness compatibility but **ignored for decoding**.
- `detected_language` is always JSON `null` (LID unavailable). Do not treat `reference_language` as detected.

## LID limitation

Omnilingual CTC has **no** Whisper-style language conditioning. A genuine speech LID path was **not** added in 8C.2 (app FastText/Lingua are text LID after translation, not speech LID, and are not wired into diagnostics). Report automatic LID as **unavailable**.

## Unavoidable differences vs Whisper Small

| Topic | Small | Omnilingual CTC experimental |
| --- | --- | --- |
| Architecture | Encoder–decoder Whisper graphs | Single CTC encoder ONNX |
| Language control | Forced language tokens / dual confidence | None |
| Detokenizer | ONNX BPE detokenizer | Character `tokens.txt` |
| Auto mode | Dual-language decode | Same single CTC pass (languages ignored) |

No benchmark-specific decoding hacks or hardcoded sentence fixes.

## Device benchmark (Phase 8C.2 — offline FLEURS paired)

Device: Galaxy S21 Ultra, airplane mode. APK `82d5fa4`. Summary: `C:\RTranslatorTests\speech-benchmark\results\omni_vs_small_medium_summary.json`. Persian decision: `phase8c2_omnilingual_decision_fa.md`.

Early 9-clip screen: median total **2.54 s** (gate ≤10 s passed).

| Lang | Small WER | Medium WER | Omni WER | Small med | Medium med | Omni med / P95 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| fa | 58.2% | 37.5% | **30.0%** | 5.5 s | 75.6 s | **2.8 s / 3.4 s** |
| fi | 29.7% | 14.6% | 32.1% | 5.3 s | 57.1 s | **3.0 s / 3.6 s** |
| en | 11.4% | 5.0% | 19.4% | 4.5 s | 42.0 s | **2.8 s / 3.5 s** |

Diagnostic PSS: Omni ~560–763 MB vs Small ~1036 MB vs Medium ~1725 MB. LID: unavailable (`detected_language` null). Offline verified.

### Decision

**Do not replace production Small yet.** Omnilingual wins on Persian WER+latency+RAM but lacks speech LID and is weaker than Small on fi/en. Keep debug-only pending a real offline LID/hybrid plan.
