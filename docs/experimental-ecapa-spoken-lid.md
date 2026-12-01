# Experimental ECAPA-TDNN VoxLingua107 spoken LID (Phase 8C.4)

Debug-only. Production ASR / hybrid enablement unchanged.

## Provenance

| Item | Value |
| --- | --- |
| Upstream | [speechbrain/lang-id-voxlingua107-ecapa](https://huggingface.co/speechbrain/lang-id-voxlingua107-ecapa) (Apache-2.0) |
| Upstream revision cited by export | `0253049ae131d6a4be1c4f0d8b0ff483a0f8c8e9` |
| ONNX package | [krut42/voice-lid-ecapa-voxlingua107](https://huggingface.co/krut42/voice-lid-ecapa-voxlingua107) |
| File | `lid-ecapa-voxlingua107.int8.onnx` |
| Size / SHA-256 | 26 602 386 bytes / `3f1504000353f1da5015ae0df0bdae8d1fd7064680e45a8c9cb02740d78c4fa9` (**verified**) |
| Labels | `lid-labels.txt` (107 ISO codes; includes `fa`, `fi`, `en`) |
| I/O | `wav` float `[1,samples]` 16 kHz; `logp` float `[1,107]` log-softmax |
| Operators | Standard ONNX (Conv/MatMul/If/…); **no** custom ORT extensions |
| Runtime | Existing `onnxruntime-android` |

Weights outside git: `files/experimental-asr/ecapa-voxlingua107-int8/`.

## Diagnostics backends

- `experimental_ecapa_lid` — LID only (no ASR).
- `experimental_hybrid_auto_ecapa` — ECAPA pair LID → FA Omnilingual / else Small; abstain → Small.

## Untuned thresholds (a priori)

- Pair log-prob margin: `0.5`
- Out-of-pair linear probability gap: `0.15`
- Window: min 1 s (pad), max 10 s

Not fit on the evaluation set.
