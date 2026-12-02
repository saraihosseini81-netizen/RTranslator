# فاز 9A — عملکرد، پایداری و بهینه‌سازی منبع مکالمه آفلاین

## محدوده

ابزار دقیق زمان‌بندی سرتاسری با شناسهٔ غیرمحتوایی utterance، رفع نشت نشست‌های ترجمهٔ سنگین پس از تشخیصی MADLAD، کش کردن موتور TTS، کاهش تأخیرهای ثابت بی‌کار، و بنچمارک کنترل‌شدهٔ قبل/بعد روی دستگاه. بدون دانلود مدل جدید، بدون فعال‌سازی hybrid خودکار، بدون جایگزینی دائمی ASR/MT.

## گلوگاه‌های اندازه‌گیری‌شده (پایه، فاز 8D.2 — تشخیصی WAV، نه میکروفون واقعی)

منبع: `C:\RTranslatorTests\speech-benchmark\results\small_fa6_8d2.json` و `omni_fa6_8d2.json` (۶ نمونهٔ فارسی غیرخصوصی).

| مسیر | median total_ms | P95 total_ms | median WER | پیش‌پردازش / انکودر / دیکودر (تقریبی) |
| --- | ---: | ---: | ---: | --- |
| Whisper Small دستی fa | 5877 | 6074 | 0.52 | ~0.25s / ~2.9s / ~2.4s |
| Omnilingual CTC اختیاری fa | 4362 | 4555 | 0.29 | ~0 / ~4.3s / ~0.04s |

**نتیجهٔ مهندسی (verified diagnostic):** برای Small، تقریباً تمام تأخیر «پایان گفتار → متن» داخل انکودر+دیکودر Whisper است؛ هدف ۳–۵ ثانیهٔ E2E تا پخش برای Small روی این دستگاه با همین مدل معمولاً غیرواقعی است مگر مسیر اختیاری Omni یا کوتاه‌تر شدن گفتار. تأخیرهای ثابت ۵۰۰ms (ازسرگیری TTS / بازیابی میک) و **ساخت مجدد TextToSpeech در هر utterance** تأخیر پس از ترجمه را اضافه می‌کردند (لاگ‌های `RTranslatorTtsTiming init_ms`).

## بهینه‌سازی‌های پیاده‌سازی‌شده

1. **`UtteranceTimingCoordinator`** — شناسهٔ یکتا از VAD start تا mic recovery؛ callbackهای ناهمگام با id نامطابق نادیده گرفته می‌شوند؛ بدون لاگ متن/صوت.
2. **عبور utterance id** در `Recognizer.recognizeWithUtteranceId`، WalkieTalkie، Conversation، Omnilingual اختیاری، و پیوند `resultID` → پخش TTS.
3. **کش موتور TTS** در `LanguageAwareTts` (Tiny-Ava / سیستم) تا init سرد هر بار تکرار نشود؛ `shutdown` فقط هنگام بستن سرویس.
4. **کاهش تأخیر ثابت** mic-after-TTS و resume-TTS-after-voice از ۵۰۰ms به ۲۰۰ms (انتظار خالص).
5. **پاکسازی MADLAD/NLLB:** null کردن `OrtSession` پس از `close`، `System.gc()` راهنما، `restoreMozillaTranslatorAfterDiagnostics` در پایان instrumentation متنی، همگام‌سازی پرچم‌های in-memory در `initializeTranslatorForDiagnostics`.
6. **Unload Omnilingual** وقتی گزینهٔ enhanced خاموش است.

## محدودیت‌ها

- زمان‌های speech-diagnostic دیوارساعتی روی WAV هستند؛ با مسیر واقعی میکروفون+بلندگو (شامل speech timeout کاربر و VAD) یکی نیستند.
- هدف ۳–۵ ثانیه «مطلوب» است نه تضمین؛ با Small فارسی روی این سخت‌افزار پایهٔ ASR به‌تنهایی ~۵٫۹s میانه است.
- بهینه‌سازی ORT thread/graph بدون A/B دستگاه اعمال نشد تا رگرسیون دقت اجتناب شود.

## وضعیت تأیید دستگاه

پس از build/sign/deploy در همین فاز تکمیل و در انتهای همین سند به‌روز می‌شود.
