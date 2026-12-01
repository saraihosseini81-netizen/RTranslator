# Experimental hybrid ASR routing (Phase 8C.3)

Debug-only. **Production WalkieTalkie ASR remains Whisper Small.**

## Architecture

| User / mode language | Engine |
| --- | --- |
| Persian (`fa`) | Omnilingual CTC 300M v2 INT8 |
| Finnish (`fi`), English (`en`), other | Whisper Small (production graphs) |

Backends:

- `experimental_hybrid_manual` — `mode=single` only; uses request `language` (not reference labels for scoring routing).
- `experimental_hybrid_auto` — `mode=auto` only; audio LID via **Whisper Small dual-language confidence** on the pair, then routes FA→Omni else Small text (8C.3 baseline; superseded for new experiments by ECAPA).
- `experimental_hybrid_auto_ecapa` — same routing table; spoken LID via **ECAPA VoxLingua107 INT8** (Phase 8C.4; see `docs/experimental-ecapa-spoken-lid.md`).

## Memory policy

1. Initialize Whisper Small first (required for fi/en and for auto LID).
2. Lazy-load Omnilingual on first Persian route; **cache** for later FA utterances in the same diagnostic process.
3. Never co-load Whisper Medium with hybrid.
4. Peak PSS may include Small + Omni when FA was used; fi/en-only batches never load Omni.

## Automatic LID evaluation (existing models only)

| Approach | Status in 8C.3 |
| --- | --- |
| Whisper dual confidence (installed Small) | **Used** for hybrid auto |
| Omni transcript → FastText/Lingua text LID | Evaluated; **not used for routing** (needs Translator/Lingua init; post-ASR text LID ≠ speech LID; short utterances weak) |
| Script-only Persian detection | **Rejected** as sole LID; used only as Omni safety fallback |
| Whisper Tiny INT8 spoken-LID package | Documented candidate ([sherpa spoken LID](https://k2-fsa.github.io/sherpa/onnx/spoken-language-identification/pretrained_models.html)); **not downloaded** |

Threshold: confidence margin `0` (same as WalkieTalkie higher-or-equal). **No held-out threshold tuning set** — report this limitation with auto LID metrics.

## Safety fallbacks (after Omni chosen for FA)

- Empty / tag-only Omni text → Small FA decode (`omni_empty_output`)
- Latin-dominant Omni text without Arabic letters → Small FA (`omni_unexpected_script`)
- Omni init/infer error → Small FA (`omni_error` / `omni_unavailable_use_small`)

## Result extras

`routed_engine`, `lid_method`, `lid_ms`, `routing_fallback`, `engine_switch_ms`, `whisper_confidence_margin`.

## Device results (Phase 8C.3)

APK `22f2b07`, S21 Ultra offline. Full dump: `C:\RTranslatorTests\speech-benchmark\results\hybrid_phase8c3_summary.json`. Persian decision: `phase8c3_hybrid_decision_fa.md`.

| Mode | FA WER / med latency | FI / EN | Auto LID | Notes |
| --- | --- | --- | --- | --- |
| Hybrid manual | 30.0% / 2.8 s | matches Small | n/a | Engines 20/20 correct; no Omni fallbacks |
| Hybrid auto | mixed; med total ~12 s | pair-dependent | **90%** | P95 ~32 s; fa→fi confusions; peak PSS ~1.7 GB |

### Decision (8C.3)

**Do not enable hybrid in production.** Manual hybrid is promising when the UI language is known. Keep production automatic path on Whisper Small until spoken LID ≥~95% without large dual+Omni latency spikes.

## Phase 8C.4 update (ECAPA LID)

Dedicated ECAPA spoken LID meets full-utterance auto LID/latency targets on device (100% / ~0.25–0.33 s LID; hybrid total med ~3.3 s; P95 ~4.6 s) and cuts memory vs Whisper-dual auto. **Short 2 s speech remains ~40% LID** — production hybrid still **held**. Details: `docs/experimental-ecapa-spoken-lid.md`, `phase8c4_ecapa_lid_decision_fa.md`.
