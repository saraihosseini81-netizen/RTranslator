# Phase 8D.2 — Optional Enhanced Persian speech recognition

## Behavior

| Setting | Default |
| --- | --- |
| `enhancedPersianSpeechRecognition` | **false** |

When **enabled**:
- WalkieTalkie **manual** mic for language `fa` → Omnilingual CTC v2 INT8 (installed path `files/experimental-asr/omnilingual-ctc-300m-v2-int8/`).
- Manual `fi` / `en` → Whisper Small.
- Automatic / manual dual → Whisper Small only (**no** experimental auto hybrid).

When **disabled** or model missing / init fails / empty / Latin-only dump: Whisper Small fallback.

## UI

- EN: Enhanced Persian speech recognition  
- FA: تشخیص پیشرفته گفتار فارسی  

## Code

- `OptionalOmnilingualCtcRecognizer` (main)
- `EnhancedPersianAsrPolicy`
- `WalkieTalkieService` routing + lazy init/close
- Preference wired through `EnhancedPersianSpeechPreference` → SharedPreferences `default`
