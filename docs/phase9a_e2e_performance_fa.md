# فاز 9A — عملکرد، پایداری و بهینه‌سازی منبع مکالمه آفلاین

## محدوده

ابزار دقیق زمان‌بندی سرتاسری با شناسهٔ غیرمحتوایی utterance، رفع نشت نشست‌های ترجمهٔ سنگین پس از تشخیصی MADLAD، کش کردن موتور TTS، کاهش تأخیرهای ثابت بی‌کار، و بنچمارک کنترل‌شدهٔ قبل/بعد روی دستگاه. بدون دانلود مدل جدید، بدون فعال‌سازی hybrid خودکار، بدون جایگزینی دائمی ASR/MT.

**نصب تأییدشده:** `dd59028` (امضای شخصی، `adb install -r`). مدل‌های Whisper/Omnilingual روی دستگاه حفظ شدند. گزینهٔ Enhanced Persian به پیش‌فرض خاموش بازگردانده شد.

## ۱) گلوگاه‌های اندازه‌گیری‌شده

### تشخیصی WAV (verified — نه میکروفون واقعی)

پایهٔ 8D.2 (`small_fa6_8d2` / `omni_fa6_8d2`) و پس از بهینه‌سازی (`results/phase9a/*`):

| مسیر | median total_ms | P95 | median WER | توضیح |
| --- | ---: | ---: | ---: | --- |
| Small fa پایه | 5877 | 6074 | 0.523 | انکودر≈۲٫۹s + دیکودر≈۲٫۴s |
| Small fa پس از 9A | 4874 | 5303 | 0.523 | همان WER؛ ~۱٫۰s سریع‌تر روی دستگاه |
| Omni fa پایه | 4362 | 4555 | 0.291 | |
| Omni fa پس از 9A | 3935 | 4278 | 0.291 | همان WER؛ ~۰٫۴s سریع‌تر |
| Small fi×۳ | 4666 | 4666 | 0.222 | فقط پس از 9A |
| Small en×۳ | 4642 | 4642 | 0.121 | فقط پس از 9A |
| Auto fa/fi×۳ (dual) | 8045 | 8045 | 0.400 | سربار dual-decode تأیید شد |

**برداشت:** بخش عمدهٔ تأخیر «پایان گفتار → متن» داخل Whisper است. مسیر تشخیصی TTS را اجرا نمی‌کند؛ بهبود ~۱s روی Small ممکن است تا حدی واریانس دستگاه/گرمایی باشد، ولی روی همین سخت‌افزار تکرار شد و WER ثابت ماند.

### تأخیرهای ثابت و TTS (evidence از کد + لاگ قبلی)

- `TIME_BEFORE_REACTIVATING_MIC_AFTER_TTS` و resume TTS پس از voice-end: انتظار خالص ۵۰۰ms → **۲۰۰ms**.
- `LanguageAwareTts` قبلاً هر utterance را با `new TextToSpeech` + `shutdown` می‌ساخت (`RTranslatorTtsTiming init_ms`)؛ اکنون کش Tiny-Ava/سیستم.

## ۲) بهینه‌سازی‌های پیاده‌سازی‌شده

1. `UtteranceTimingCoordinator` + عبور `utterance_id` در Recognizer/WalkieTalkie/Conversation/Omni/TTS/mic recovery (بدون لاگ متن/صوت).
2. کش موتور TTS؛ `shutdown` فقط هنگام بستن سرویس.
3. کاهش تأخیرهای ثابت ۵۰۰→۲۰۰ms.
4. پاکسازی MADLAD/NLLB: null کردن `OrtSession`، `restoreMozillaTranslatorAfterDiagnostics` در پایان text instrumentation، همگام‌سازی پرچم‌های in-memory.
5. Unload Omnilingual وقتی enhanced خاموش است.

## ۳) مقایسهٔ قبل/بعد تأخیر (تشخیصی)

- Small fa median: **5877 → 4874 ms** (Δ −1003 ms) — verified diagnostic.
- Omni fa median: **4362 → 3935 ms** (Δ −428 ms) — verified diagnostic.
- زمان واقعی میکروفون→بلندگو (شامل speech timeout کاربر، VAD، ترجمهٔ Mozilla، TTS) در این فاز به‌صورت خودکار کامل اندازه‌گیری نشد؛ ابزار همبستگی utterance برای اندازه‌گیری بعدی آماده است.

## ۴) رگرسیون دقت

- WER/CER فارسی Small و Omni نسبت به پایهٔ 8D.2: **بدون تغییر** (verified).
- fi/en/auto: موفقیت ۱۰۰٪ روی نمونه‌های غیرخصوصی؛ پایهٔ عددی هم‌تراز 8D.2 برای fi/en در این دسته ذخیره نشد.

## ۵) حافظه و کرش

- Mozilla `mozilla_screen6` پس از نصب 9A: `status=completed`، ۲/۲ موفق، peak PSS instrumentation ≈ **۸۸۱ MB**؛ بدون FATAL.
- پاکسازی نشست ONNX پس از تشخیصی متنی پیاده شد؛ آزمایش کیفیت MADLAD تکرار نشد.
- راه‌اندازی اپ پس از نصب: بدون `FATAL EXCEPTION` در logcat نمونه‌برداری‌شده؛ مدل‌ها intact.

## ۶) میکروفون و TTS

- بازیابی میک و pause/resume TTS حفظ شد؛ فقط تأخیر ثابت کوتاه‌تر شد.
- کش TTS باید cold-init تکراری را حذف کند (لاگ `cached=1`)؛ تأیید کامل پخش چندجمله‌ای واقعی WalkieTalkie در این اجرا خودکار انجام نشد.

## ۷) تأیید آفلاین

- `airplane_mode_on=1`، `wifi_on=0`، `mobile_data=0` هنگام بنچمارک (broadcast هواپیما SecurityException داشت؛ با `settings`/`svc data disable` اعمال شد).
- تشخیصی‌ها در حالت بدون شبکه اجرا شدند.

## ۸) محدودیت‌ها

- هدف مطلوب ۳–۵s تا شروع پخش تضمین نیست؛ با Small فارسی، فقط ASR تشخیصی هنوز حدود ۴٫۹s میانه است.
- زمان‌های speech-diagnostic دیوارساعتی روی WAV‌اند؛ speech timeout / anticipation کاربر جداست.
- بهبود ASR نسبت به 8D.2 ممکن است بخشی واریانس دستگاه باشد؛ دقت ثابت ماند.
- dual automatic همچنان تقریباً دو برابر تک‌زبانه است (by design).

## ۹) پاکسازی

- APKهای قدیمی فراتر از latest (`dd59028`) + rollback (`aa8c71d`) حذف شدند.
- فضای آزادشده ≈ **۱۷۰۹ MB** (فایل/پوشه‌های obsolete در `RTranslator-Builds` + staging tmp دستگاه).
- مدل‌های AI و دادهٔ اپ حذف نشدند.
