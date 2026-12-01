# Debug-only speech recognition diagnostics

This interface exists only in the debug APK. Run it only with synthetic, non-private WAV samples and reference transcripts that you own. Starting Android instrumentation stops the target application and its ongoing translation; finish any conversation first. The runner executes sequentially in a dedicated `:diagnostic` process, reads only its fixed app-private request and WAV files, and writes a fixed app-private result. Do not launch multiple runs or use RTranslator simultaneously while testing. No model is downloaded or replaced.

## Security and privacy

- Requires `non_private: true` in the request JSON (operator declaration; the app cannot verify truthfulness).
- Debug + debuggable + `:diagnostic` process gates.
- Instrumentation is not an exported activity; it is launched only via `am instrument`.
- WAV paths are basename-only under `files/speech-diagnostics/audio/` (`[A-Za-z0-9._-]{1,128}.wav`).
- Input/output text and exception details are not written to logcat by the instrumentation summary.
- Maximum 100 cases per batch, 256 KiB request JSON, 15 MiB per WAV, 30 s audio after conversion.

## WAV requirements

- RIFF/WAVE PCM (`audioFormat=1`, 16-bit) or IEEE float (`audioFormat=3`, 32-bit).
- Mono or stereo (stereo averaged to mono).
- Float32 samples must be finite.
- Source sample rate 8–48 kHz; converted to mono float PCM at 16 kHz for the production Whisper pipeline.
- Production recognition uses `WalkieTalkieService.SPEECH_BEAM_SIZE` (1) and `Recognizer.recognize(...)`.

## Request schema

```json
{
  "non_private": true,
  "cases": [
    {
      "id": "fa-single-1",
      "mode": "single",
      "language": "fa",
      "reference_language": "fa",
      "reference_text": "سلام، حال شما چطور است؟",
      "wav": "fa_hello.wav"
    },
    {
      "id": "fa-auto-1",
      "mode": "auto",
      "languages": ["fa", "fi"],
      "reference_language": "fa",
      "reference_text": "سلام، حال شما چطور است؟",
      "wav": "fa_hello.wav"
    }
  ]
}
```

Supported language codes: `fa`, `fi`, `en`.

Optional root field `asr_backend`:

| Value | Meaning |
| --- | --- |
| `production_small` (default) | Production Whisper Small graphs |
| `experimental_medium_int8` | Debug Medium INT8 (private model dir); see `docs/experimental-whisper-medium-int8.md` |
| `experimental_omnilingual_ctc_int8` | Debug Omnilingual CTC 300M v2 INT8 (private model dir); see `docs/experimental-omnilingual-ctc-int8.md` |
| `experimental_hybrid_manual` | FA→Omni, else Small; `mode=single` only; see `docs/experimental-hybrid-asr-routing.md` |
| `experimental_hybrid_auto` | Whisper dual LID then FA→Omni else Small; `mode=auto` only |
| `experimental_ecapa_lid` | Spoken LID only (ECAPA VoxLingua107 INT8); see `docs/experimental-ecapa-spoken-lid.md` |
| `experimental_hybrid_auto_ecapa` | ECAPA LID then FA→Omni else Small; abstain→Small |

Hybrid keeps Small loaded and lazy-caches Omnilingual. Omnilingual-only ignores language codes and reports `detected_language` as null.

### Automatic mode scope (important)

For Whisper backends, `mode=auto` exercises the **Whisper dual-language confidence path** only: both language codes are passed to `Recognizer.recognize(...)` (or Medium sequential dual), and the higher confidence candidate is selected.

This is **not** the complete production WalkieTalkie automatic path, which additionally may call Mozilla `detectLanguage` and then translation routing. Diagnostic timings must not be attributed to translation/TTS events.

## Result fields

Root JSON may include:

- `initialization_ms` — cold speech-recognizer load/init wall time for this diagnostic process.
- `methodology` — explicit note that auto mode is confidence-only.

Each result includes: `id`, `status`, `reference_language`, `detected_language`, `recognized_text` (raw, uncorrected), `audio_duration_ms`, `preprocess_ms`, `encoder_ms`, `decoder_ms`, `total_ms`, `wer`, `cer`, `phase`, `utterance_id`, `error`, `mode`.

Stage timings share the same `utterance_id` emitted by `Recognizer` for that recognition request. `total_ms` is wall-clock wait in the diagnostic runner for that case only.

### Cold / warm phases

| Phase value | Meaning |
| --- | --- |
| *(root)* `initialization_ms` | Cold model/session initialization before any inference |
| `cold_first_attempt` | First recognition attempt after init (errors/timeouts may use this) |
| `cold_first_success` | First successful inference when it is also the first attempt |
| `warm_first_success` | First successful inference after earlier failed attempts |
| `warm` | Subsequent successful inferences after the first success |

Invalid WAV / path errors before `recognize()` do **not** consume the first-attempt slot.

### WER / CER normalization

Used only for scoring; raw `recognized_text` is preserved:

- Unicode NFC; collapse whitespace.
- `en` / default: lower-case with `Locale.ROOT`.
- `fi`: lower-case with Finnish locale.
- `fa`: Arabic yeh/kaf → Persian forms; remove tatweel and harakat; ZWNJ → space; then lower-case.
- Strip punctuation for scoring.
- WER: token Levenshtein / reference tokens.
- CER: character Levenshtein on space-stripped normalized strings / reference characters.

## Windows PowerShell ADB workflow

Create UTF-8 request without BOM and stage WAVs locally:

```powershell
New-Item -ItemType Directory -Force 'C:\RTranslatorTests\speech\audio' | Out-Null
$request = @'
{"non_private":true,"cases":[
 {"id":"fa-single-1","mode":"single","language":"fa","reference_language":"fa","reference_text":"سلام، حال شما چطور است؟","wav":"fa_hello.wav"},
 {"id":"en-single-1","mode":"single","language":"en","reference_language":"en","reference_text":"Where is the nearest railway station?","wav":"en_station.wav"},
 {"id":"fi-single-1","mode":"single","language":"fi","reference_language":"fi","reference_text":"Hei, mitä sinulle kuuluu?","wav":"fi_hello.wav"},
 {"id":"fa-auto-1","mode":"auto","languages":["fa","fi"],"reference_language":"fa","reference_text":"سلام، حال شما چطور است؟","wav":"fa_hello.wav"}
]}
'@
[System.IO.File]::WriteAllText('C:\RTranslatorTests\speech\request.json', $request, [System.Text.UTF8Encoding]::new($false))
# Place non-private PCM WAV files into C:\RTranslatorTests\speech\audio\ with the names above.
```

Push into app-private storage via `run-as`, then instrument and pull the result:

```powershell
$adb = 'C:\Users\artin\AppData\Local\Android\Sdk\platform-tools\adb.exe'
& $adb shell run-as nie.translator.rtranslator mkdir -p files/speech-diagnostics/audio
cmd /c 'C:\Users\artin\AppData\Local\Android\Sdk\platform-tools\adb.exe shell -T "run-as nie.translator.rtranslator sh -c ''cat > files/speech-diagnostics/request.json''" < C:\RTranslatorTests\speech\request.json'
foreach ($wav in @('fa_hello.wav','en_station.wav','fi_hello.wav')) {
  cmd /c ("C:\Users\artin\AppData\Local\Android\Sdk\platform-tools\adb.exe shell -T `"run-as nie.translator.rtranslator sh -c 'cat > files/speech-diagnostics/audio/{0}'`" < C:\RTranslatorTests\speech\audio\{0}" -f $wav)
}
& $adb shell am instrument -w nie.translator.rtranslator/nie.translator.rtranslator.diagnostics.SpeechDiagnosticInstrumentation
cmd /c 'C:\Users\artin\AppData\Local\Android\Sdk\platform-tools\adb.exe exec-out run-as nie.translator.rtranslator cat files/speech-diagnostics/result.json > C:\RTranslatorTests\speech\result.json'
[System.IO.File]::ReadAllText('C:\RTranslatorTests\speech\result.json', [System.Text.Encoding]::UTF8)
```

Only trust results when instrumentation reports `status=completed`. Per-case timeout is 180 seconds; a timeout aborts remaining cases as `skipped_after_timeout`. Files remain in app-private storage until the operator removes them.

For large language baselines, split into multiple batches of ≤100 cases and merge JSON results offline outside the public repository.
