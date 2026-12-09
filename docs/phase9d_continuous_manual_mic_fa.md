# فاز 9D — میکروفون دستی پیوسته، نهایی‌سازی خودکار گفتار، کیفیت بلوتوث

**پیاده‌سازی هدف:** `40e684d` (شاخه `v3.00`)  
**پیکربندی ابر (Codemagic):** `df9edbe`  
**APK نصب‌شده:** `RTranslator-personal-signed-df9edbe.apk` (`adb install -r`، ۱۴۰۴/۰۹/۱۸)  
**پایه قبلی / rollback:** `fd6516f` (فاز 9C)

## استقرار ابر

- GitHub Actions همچنان مخزن‌محور با HTTP 422 مسدود است؛ workflow نگه داشته شده است.
- بیلد موفق Codemagic #2 روی `mac_mini_m2` (سطح رایگان Personal)، commit پیکربندی `df9edbe` (شامل `40e684d`).
- آرتیفکت‌ها: `C:\Users\artin\RTranslator-Builds\Codemagic-build-2\`
- تست واحد ابری: **۵۴/۵۴ موفق** (۰ failure / ۰ error)، شامل `ContinuousListeningPolicyTest`.
- امضای شخصی محلی با گواهی نرمال‌شده  
  `2515f4481719de8dd5d6bab2766da2d75e45ff9af322c63f444d9a9f3dd40e73` — مطابق نصب قبلی.
- داده/مدل‌ها حفظ شدند (`files` ≈ ۳.۸GB قبل و بعد از نصب).

## ۱. پیاده‌سازی VAD برای میک دستی *(code-level)*

- مسیر قبلی «manual mode» در `Recorder` برابر push-to-talk بود و `isHearingVoice` همیشه `true` می‌ماند → نهایی‌سازی فقط با ضربهٔ دوباره.
- اکنون میک‌های دستی زبان‌محور از **همان Silero VAD + speech timeout** مسیر Automatic استفاده می‌کنند.
- `Recorder.setManualMode(false, autoStart)` اجازه می‌دهد VAD آماده بماند بدون شروع ضبط، یا ضبط پیوسته شروع شود.
- ضربه روی میک چپ/راست فقط **toggle** است؛ رها کردن دکمه دیگر گفتار را قطع نمی‌کند.

## ۲. رفتار میکروفون پیوسته *(تأیید دستگاه روی df9edbe)*

| عمل | نتیجهٔ زنده |
| --- | --- |
| یک ضربه میک فارسی | `capture_mode=manual_first vad=continuous` |
| ≥۴ گفتهٔ پیاپی بدون ضربهٔ دوباره | `recognition_mode=manual_single_continuous` |
| ASR Enhanced فارسی | `asr_engine=experimental_omnilingual_ctc_int8` |
| ترجمه + TTS بدون ضربهٔ دوم | `stage=translation_done` سپس `playback_start` / `playback_done` |
| مسیر صدا در این نشست | `audio_route=BUILTIN` |
| میک فنلاندی | `capture_mode=manual_second vad=continuous` (آماده‌سازی تأیید شد؛ گفتهٔ زندهٔ جدا ثبت نشد) |
| Automatic | `capture_mode=automatic` پس از ضربهٔ وسط |
| تعویض زبان | UI: Persia↔Suomi با `invertLanguages` |

نمونهٔ تأخیر (از پایان گفتار، ms) روی builtin:

| utterance | asr_done | omni_wall | translation | playback_start | playback_done |
| --- | ---: | ---: | ---: | ---: | ---: |
| 4c0f6f7c | 4100 | 2594 | 179 | 4617 | 10920 |
| 936b51d3 | 1773 | 1772 | 93 | 2117 | 4818 |
| 75ab5101 | 522 | 521 | 479 | 887 | (در پنجرهٔ لاگ کامل نشد) |

حافظه هنگام تست پیوسته: TOTAL PSS ≈ ۲.۱–۲.۲ GB. کرش اپ در لاگ دیده نشد.

## ۳. مسیریابی Omni / Whisper *(حفظ‌شده + لاگ)*

- Enhanced روشن + میک دستی `fa` → Omnilingual CTC v2 (لاگ زنده تأیید کرد).
- Enhanced روشن + fi/en دستی → Whisper Small (مسیر کد؛ fi در این نشست فقط arm شد).
- Automatic → Whisper dual (بدون auto-hybrid).
- لاگ غیرمحتوایی: `asr_engine`، `fallback_reason`، `capture_mode`، `audio_route`.

## ۴. کیفیت بلوتوث در برابر داخلی

- در این نشست استقرار، هدست JBL **متصل فعال نبود** (`mBluetoothHeadsetDevice=null`) → SCO زنده تکرار نشد.
- مسیر builtin با `MODE_IN_COMMUNICATION` و `audio_route=BUILTIN` تأیید شد.
- برای تأیید مجدد SCO: اتصال JBL سپس همان سناریوی ≥۵ گفته؛ انتظار `audio_route=BLUETOOTH_SCO`.

## ۵–۷. دقت/تأخیر زنده، مکالمهٔ hands-free، پایداری

- hands-free فارسی روی builtin با VAD و بازیابی پس از TTS تأیید شد.
- متن نمونه در UI (غیرخصوصی کوتاه): ورودی فارسی شناسایی و به فنلاندی ترجمه شد.
- تأیید شنیداری Tiny-Ava و کیفیت دقیق واژه‌به‌واژه نیاز به تأیید کاربر دارد؛ `walkieTalkieAutoTTS=true` و مدل‌های Mozilla/Whisper/Omni روی دستگاه intact هستند.

## ۸. محدودیت‌های باقی‌مانده

- SCO بلوتوث در این چرخهٔ استقرار دوباره اندازه‌گیری نشد (هدست قطع بود).
- میک دستی انگلیسی در این نشست جداگانه تست زنده نشد (جفت زبان UI روی Persia/Suomi بود).
- بعضی گفته‌های کوتاه/همپوشان ممکن است صف ترجمه/TTS را به هم بریزند (در لاگ یک utterance بدون `playback_done` مانده).
- HFP/SCO همچنان پهنای باند محدودتری از WAV استودیویی دارد.

## ۹. پاکسازی

پس از استقرار موفق: آخرین APK = `df9edbe`؛ rollback = `fd6516f`. جزئیات فضای آزادشده در گزارش نهایی همین فاز.
