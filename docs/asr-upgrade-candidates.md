# ASR upgrade candidates (research only — Phase 8B.2)

No alternative AI models were downloaded or integrated in this phase. Figures mix **verified published facts** with **estimates** for Exynos 2100 (Galaxy S21 Ultra).

**Current app baseline (prior verified phases):** Whisper Small-class ONNX already installed; Persian accuracy insufficient; encoder ≈ 2.8 s; app PSS ≈ 1460 MB.

RTranslator’s current stack is a custom multi-file Whisper ONNX graph (`Whisper_initializer/encoder/decoder/cache_initializer*/detokenizer.onnx`) with ORT + OrtxPackage pre-ops. **Alternative checkpoints are not drop-in replacements** for those filenames/IO contracts.

Official references:

- https://github.com/openai/whisper
- https://github.com/facebookresearch/omnilingual-asr
- https://k2-fsa.github.io/sherpa/onnx/omnilingual-asr/index.html
- https://k2-fsa.github.io/sherpa/onnx/qwen3-asr/pretrained.html

## 1) Existing Whisper Small + improved decoding

| Item | Notes |
| --- | --- |
| Exact variant | Current in-app Whisper Small multilingual ONNX graph family |
| Source / license | OpenAI Whisper code/weights MIT ([openai/whisper](https://github.com/openai/whisper)). Confirm license file of the exact ONNX export before redistribution. |
| Coverage | Multilingual including `fa`, `fi`, `en` |
| Size | ~244M params; official relative VRAM ~2 GB (GPU desktop reference, not Android PSS) |
| Quantization | Whatever is already shipped in-app (not re-exported here) |
| Runtime | Already ONNX Runtime + OrtxPackage in RTranslator |
| Android ARM64 | Already running (**verified**) |
| LID | Forced language token(s); dual-language confidence path exists; not free-form LID |
| Memory | Fits current ~1.4 GB PSS envelope (**verified device PSS includes more than ASR alone**) |
| Integration | Decoding/policy only: beam > 1, temperature fallback, prompts — **no hardcoded test-sentence corrections** |
| Accuracy / latency | **Estimate:** modest WER gains possible; latency may rise with beam/retries; will not alone fix severe Persian mismatch |
| Exynos 2100 | Feasible (**highest near-term feasibility**) |

## 2) Whisper Medium multilingual INT8

| Item | Notes |
| --- | --- |
| Exact variant | `openai/whisper-medium` multilingual; sherpa-onnx INT8 style encoder+decoder bundles (e.g. published INT8 encoder ~357 MB + decoder ~545 MB) |
| Source / license | OpenAI Whisper MIT; sherpa-onnx runtime Apache-2.0 |
| Coverage | Multilingual `fa`/`fi`/`en` |
| Size | 769M params; INT8 on-disk **~0.9 GB** class (**published bundle sizes**); FP16/FP32 much larger |
| Runtime | Needs re-export matching RTranslator split **or** sherpa-onnx JNI path |
| Android ARM64 | CPU ONNX realistic; NPU packs chipset-specific |
| LID | Language-conditioned decoder tokens (same Whisper family) |
| Memory | **Estimate:** +0.5–1.5 GB vs Small depending on quantization |
| Integration | High — not drop-in; retune RAM flags / token IDs |
| Accuracy / latency | Heavier/slower than Small; Persian spontaneous WER can remain high without fine-tuning (**external literature, not measured here**) |
| Exynos 2100 | Possible with INT8 and careful RAM budgeting (**estimate**) |

## 3) Whisper Large-v3-Turbo INT8

| Item | Notes |
| --- | --- |
| Exact variant | `openai/whisper-large-v3-turbo` (~809M); community/sherpa INT8 encoder+decoder |
| Source / license | MIT (OpenAI whisper) |
| Coverage | Multilingual; OpenAI notes turbo optimized for transcription speed vs full large |
| Size | Community INT8 ONNX often **~1.0–1.5 GB** total; FP16 data files can exceed that |
| Runtime | Qualcomm AI Hub QNN builds target Snapdragon — **not applicable to Exynos 2100**. CPU ONNX via sherpa-onnx/optimum possible |
| Android ARM64 | CPU yes; Exynos NPU for QNN packs **not verified** |
| LID | Whisper language tokens |
| Memory | **Estimate:** challenging beside current 1460 MB PSS |
| Integration | High — new decode-layer count / cache assumptions |
| Exynos 2100 | CPU-only feasibility uncertain without device benchmark (**estimate**) |

## 4) Meta Omnilingual ASR 300M CTC INT8

| Item | Notes |
| --- | --- |
| Exact variant | `omniASR_CTC_300M_v2` (Meta); verified package `sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05` from k2-fsa release |
| Source / license | Apache-2.0 ([facebookresearch/omnilingual-asr](https://github.com/facebookresearch/omnilingual-asr)) |
| Coverage | 1600+ languages with `{lang}_{script}` IDs (`eng_Latn`, `fas_Arab`, `fin_Latn` in Meta set). CTC does not take language IDs as decode inputs |
| Size | Verified on-disk `model.int8.onnx` **≈349 MiB** (365 841 453 bytes) |
| Runtime | **ORT-only experimental diagnostic** as of 8C.2 (`ExperimentalOmnilingualCtcRecognizer`) — no sherpa JNI |
| Android ARM64 | Same ORT CPU stack as Whisper (**device screening in 8C.2**) |
| Quantization | Official sherpa INT8 ONNX export |
| LID / language conditioning | None; diagnostics report `detected_language=null` |
| Memory / latency | See Phase 8C.2 device results (not estimates once measured) |
| Integration complexity | Moderate for diagnostics (single ONNX + CTC greedy); high for WalkieTalkie production (no forced-language dual path) |
| Docs | `docs/experimental-omnilingual-ctc-int8.md` |

## 5) Qwen3-ASR 0.6B INT8

| Item | Notes |
| --- | --- |
| Exact variant | `sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25` ([sherpa docs](https://k2-fsa.github.io/sherpa/onnx/qwen3-asr/pretrained.html)) |
| Source / license | Confirm Qwen3-ASR model card / sherpa redistribution terms before shipping (**do not assume MIT**) |
| Coverage | sherpa pretrained notes list many languages including **Persian (`fa`) and Finnish (`fi`)** plus English |
| On-disk size (**published sherpa listing**) | `conv_frontend.onnx` ~42 MB + `encoder.int8.onnx` ~174 MB + `decoder.int8.onnx` ~721 MB ≈ **~937 MB** (+ tokenizer) |
| Runtime | sherpa-onnx Qwen3-ASR API (`--qwen3-asr-conv-frontend/encoder/decoder/tokenizer`); optional VAD for long audio |
| Android ARM64 | sherpa-onnx supports Android; **not verified on this device** |
| LID | Model family supports multilingual ASR; exact forced-language vs auto-LID behavior must be validated in sherpa flags — **not the same as Whisper language tokens** |
| Memory | **Estimate:** ~1 GB weights alone; peak PSS higher under decode; risk beside NLLB+TTS |
| Integration complexity | **Very high** — new graph trio + tokenizer merges/vocab; replaces Whisper Recognizer path |
| Exynos 2100 | Storage OK on modern phones; latency/RAM **estimate only** until benchmarked |

## 6) Other notes

| Candidate | Persian | Finnish | English | Notes |
| --- | --- | --- | --- | --- |
| Whisper Tiny/Base | Yes (weak) | Yes | Yes | Likely worse FA than current Small |
| Vosk / Kaldi | Per-lang packs | Exists | Strong EN | Not one multilingual graph |
| Persian-only Whisper fine-tunes | Stronger FA (**external**) | No | No | Needs router for fi/en |

## Experimental status (Phase 8C.1)

An **isolated debug-only** sherpa-onnx Whisper Medium multilingual INT8 path is documented in `docs/experimental-whisper-medium-int8.md`. Production default remains Small. Medium weights are never committed to git and must not replace `Whisper_*.onnx`.

**Paired offline FLEURS on S21 Ultra (2026-12-01):** Medium cut FA WER ~58%→~37% and improved fi/en + auto LID, but total latency ~9–14× worse (~5 s→~40–75 s forced; auto ~106 s) and PSS ~1.7 GB. **Decision: do not promote Medium to production.** Details: `C:\RTranslatorTests\speech-benchmark\results\phase8c1_medium_decision_fa.md`.

**Phase 8C.2 device results (S21 Ultra, offline):** Omnilingual FA WER ~30% (vs Small ~58%, Medium ~37%) with median latency ~2.8 s and PSS ~0.56–0.76 GB. FI/EN WER worse than Small. LID unavailable. **Do not promote to production yet** — see `phase8c2_omnilingual_decision_fa.md`. Docs: `docs/experimental-omnilingual-ctc-int8.md`.

**Phase 8C.3:** experimental hybrid FA→Omni / else Small + Whisper-dual auto LID — see `docs/experimental-hybrid-asr-routing.md` (device decision after benchmark).

## Feasibility ranking for this project (estimates)

1. **Near-term:** Whisper Small + harness baseline + optional decoding policy experiments (no weight change).
2. **Whisper Medium multilingual INT8 (sherpa experimental):** accuracy win confirmed; **rejected as production default** due to latency/RAM on Exynos CPU (8C.1).
3. **Omnilingual CTC 300M v2 INT8 + hybrid routing (8C.2/8C.3/8C.4):** Persian win retained; ECAPA VoxLingua107 INT8 replaces Whisper-dual for **debug** auto LID (full-utt targets met; short-utt LID weak). Production hybrid still held.
4. **Accuracy-oriented alternative track:** Qwen3-ASR 0.6B INT8 via sherpa-onnx — large decoder INT8 (~721 MB), high integration cost; verify license. **Not downloaded in 8C.2.**
5. **Aspirational:** Large-v3-Turbo INT8 on CPU if needed later; avoid Snapdragon-only QNN on Exynos.
6. **Avoid as sole replacement:** Persian-only fine-tunes without a language router.

## Required before any upgrade

1. Device baseline with speech diagnostics (cold/warm, fa/fi/en, auto confidence pairs).
2. Choose runtime strategy: adapt RTranslator Whisper graph family vs adopt sherpa-onnx.
3. Confirm license of the exact artifacts.
4. Measure PSS and latency on Galaxy S21 Ultra; do not rely on desktop VRAM tables.
5. Explicit approval to download, build, and deploy alternative models.
