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
- `experimental_hybrid_auto_ecapa` — ECAPA pair LID → FA Omnilingual / else Small; abstain → Whisper dual LID then route (Phase 8C.5).

## Thresholds

### Full utterances (a priori, untuned)

- Pair log-prob margin: `0.5`
- Out-of-pair linear probability gap: `0.15`
- Window: min 1 s (pad), max 10 s

### Short adaptive (&lt; 3 s PCM; Phase 8C.5, frozen on calibration only)

- Silence RMS: `0.003`
- Pair log-prob margin: `0.5`
- Out-of-pair pair-margin gate: `1.0` (open-set top outside pair + margin below gate → abstain)
- Not refit on the held-out evaluation split (idx 5–19)

## Device results (Phase 8C.4)

APK `3335d74`, Galaxy S21 Ultra offline. Metrics: `C:\RTranslatorTests\speech-benchmark\results\ecapa_phase8c4_final_metrics.json`. Persian decision: `phase8c4_ecapa_lid_decision_fa.md`.

| Suite | Result |
| --- | --- |
| Early screen (15) | LID **100%**; med **251 ms** |
| Full open FLEURS (60) | LID **100%**; med **250 ms**; PSS ≈350 MB |
| Short 2 s open (15, device) | LID **40%** (report separately) |
| Out-of-pair EN on fa–fi + silence/noise | **Abstain** `out_of_pair` (safe) |
| Hybrid auto ECAPA (32 combined) | LID **100%**; total med **3.3 s**; P95 **≈4.6 s**; FA med **3.3 s**; PSS ≈0.95–1.05 GB |

Vs Whisper-dual auto (8C.3): LID 90%→100% on this full-utt set; total med ≈12 s→≈3.3 s; P95 ≈32 s→≈4.6 s.

### Decision

**Keep production ASR / hybrid disabled.** ECAPA is the preferred **debug** spoken LID for hybrid auto. Do not ship until short-utterance LID is fixed and broader held-out coverage is measured.

## Phase 8C.5 adaptive short LID

APK `b276059`. Metrics: `C:\RTranslatorTests\speech-benchmark\results\phase8c5_final_metrics.json`. Persian decision: `phase8c5_adaptive_lid_decision_fa.md`.

| Suite | Result |
| --- | --- |
| Short pair adaptive (60) | Coverage **55%**; acc among decided **97%** (cal 100% / eval 95.8%); med **45 ms**; 1 residual wrong (`fa_13`) |
| Hybrid short + Whisper dual fallback (30) | Combined LID **73%**; ECAPA-direct 16/16; Whisper fallback 6/14 (**43%**); fallback lid med ≈4.4 s |
| Hybrid switch full (24) | LID **100%**; total med ≈4.4 s |
| Hybrid pairs full (20) | LID **100%**; total med ≈5.1 s |

**Production hybrid remains disabled.**
