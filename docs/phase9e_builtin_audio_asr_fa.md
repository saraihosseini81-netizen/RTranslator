# فاز 9E — کیفیت صدای داخلی، کامل بودن گفتار، دقت ASR

**پایه نصب‌شده قبل از بیلد:** `df9edbe`  
**هدف بیلد بعدی Codemagic:** commit این فاز روی `v3.00`  
**اولویت:** بلندگوی داخلی گوشی (نه توسعهٔ بیشتر بلوتوث)

## ۱. صدای بسیار کم بلندگو — علت تأییدشده

در فاز ۹B مسیر built-in همیشه `AudioManager.MODE_IN_COMMUNICATION` می‌گرفت. روی دستگاه واقعی خروجی فعال اغلب **earpiece** بود (نه اسپیکر) و پخش TTS در مسیر VOIP/کم‌حجم انجام می‌شد؛ رسانه‌های دیگر نیز duck می‌شدند.

### اصلاح
- `ConversationAudioRouter`: built-in → `MODE_NORMAL`؛ SCO فقط برای بلوتوث.
- `LanguageAwareTts`: `USAGE_MEDIA` در حالت عادی، `USAGE_VOICE_COMMUNICATION` فقط وقتی mode ارتباطی است.
- Tiny-Ava و صدای فارسی دست‌نخورده.

## ۲. جملات ناقص — علل محتمل با شواهد

| عامل | شواهد | اقدام |
| --- | --- | --- |
| `DEFAULT_SPEECH_TIMEOUT_MILLIS=1300` | قطع زودهنگام مکث طبیعی | افزایش به **۱۸۰۰** ms |
| trim سکوت بدون padding | بریدن لبهٔ نرم کلمات | pad لبه **۲۵۰** ms |
| Whisper بدون trim (فقط Omni trim داشت) | پد سکوت → hallucination انگلیسی | trim برای همهٔ مسیرهای دستی/اتوماتیک |

## ۳. دقت ASR و انگلیسی ناخواسته در فنلاندی

- مسیریابی حفظ شد: Enhanced فارسی دستی → Omni؛ fi/en دستی → Whisper Small؛ Automatic → Whisper dual.
- `SPEECH_BEAM_SIZE` در API پاس داده می‌شود ولی دیکودر Whisper فعلی **greedy argmax** است و beam را مصرف نمی‌کند → مقدار **۱** (بدون ادعای beam=2).
- `ForcedLanguageAsrGuard`: فقط سیگنال‌های قوی hallucination انگلیسی (و الگوهای hall/scene)؛ وام‌واژه‌هایی مثل OK/Hello و نام‌هایی مثل Helsinki رد نمی‌شوند.
- `speechTimeout`: کلید غایب → ۱۸۰۰؛ مقدار ذخیره‌شدهٔ دقیق ۱۳۰۰ (پیش‌فرض کارخانهٔ قبلی) یک‌بار به ۱۸۰۰ مهاجرت می‌کند.

## پیش‌بیلد (بازبینی ایستا)

- `MODE_NORMAL` + `USAGE_MEDIA` حجم سیستم را تغییر نمی‌دهند.
- رد ASR → `recoverMicIfIdle()` بدون `translate`.
- Continuous manual / Automatic / Tiny-Ava / Mozilla / swap زبان بدون تغییر معماری.

## ۴. فیدبک TTS

- سیاست قبلی حفظ: روی built-in، میک هنگام TTS غیرفعال می‌شود؛ روی SCO بلوتوث نه.
- mute نرم‌افزاری Recorder هنگام speaking سیستم حفظ شد.

## ۵. ترجمه

- موتور تولید: Mozilla (بدون MADLAD، بدون hybrid).
- خطاهای ترجمهٔ ناشی از ASR ناقص از خود موتور جدا می‌شوند.

## ۶. اعتبارسنجی پس از بیلد (دستی کاربر + لاگ)

- صدای TTS روی بلندگو در WalkieTalkie (تأیید شنیداری).
- ≥۵ جملهٔ کامل فارسی/فنلاندی/انگلیسی بدون ضربهٔ دوباره.
- لاگ: `audio_route=BUILTIN`، `detail=builtin_mode_normal`، `audio_usage=media`، `asr_reject=…` در صورت hallucination.
- حالت هواپیما برای offline.
- PSS اوج.

## ۷. محدودیت‌های باقی‌مانده

- Omni/Whisper Small همچنان WER محدود دارند؛ بهبود کامل بدون مدل جدید تضمین نیست.
- فیلتر انگلیسی ممکن است بعضی hallucinationهای بدون marker را رد نکند.
- SCO بلوتوث عمداً در این فاز توسعه داده نشد (فقط حفظ شد).
