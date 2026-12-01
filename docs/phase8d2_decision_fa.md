# گزارش نهایی فاز 8D.2

کد: `aa8c71d` · شاخه `v3.00` · دستگاه Galaxy S21 Ultra  
CI: موفق (`46674555086`). امضای شخصی/نصب `aa8c71d` در زمان این گزارش به‌خاطر نیاز به رمز keystore هنوز کامل نشده؛ اعتبارسنجی ASR فارسی روی diagnostics با APK فعلی انجام شد.

## ۱) یافته‌های یکپارچگی MADLAD

**علت غالب توهم‌های ۸D.۱: نقص پیاده‌سازی پیشوند زبان.**

- `SentencePiece.encode("<2fi> …")` عملاً `[▁, <2fi>, …]` می‌دهد؛ توکن زبان در موقعیت ۰ نیست.
- قرارداد MADLAD/T5: `<2xx>` باید اولین توکن انکودر باشد. تگ‌های `<2fa>/<2fi>/<2en>` در vocab موجودند.
- اصلاح: `PieceToID("<2"+tgt+">")` + `encode(body)` + eos. باگ `correctText` (استفاده از `text` خام) هم اصلاح شد.
- KV cache هر جمله تازه است؛ فایل Int4Acc4 با checksum zip هم‌خوان است. Quant Int4Acc4 ممکن است کیفیت را هنوز محدود کند.
- Mozilla پیش‌فرض تولید ماند؛ MADLAD پیش‌فرض نشد. تست کامل مجدد MADLAD عمداً محدود نگه داشته شد.

جزئیات: `docs/phase8d2_madlad_integrity_fa.md`.

## ۲) تشخیص پیشرفته گفتار فارسی (اختیاری)

| مورد | مقدار |
|---|---|
| برچسب EN | Enhanced Persian speech recognition |
| برچسب FA | تشخیص پیشرفته گفتار فارسی |
| کلید prefs | `enhancedPersianSpeechRecognition` |
| **پیش‌فرض** | **خاموش** |

رفتار وقتی روشن است:
- میکروفون **دستی** فارسی → Omnilingual CTC v2 INT8 (مدل نصب‌شده موجود)
- دستی fi/en → Whisper Small
- خودکار / dual → فقط Whisper Small (**بدون** hybrid خودکار آزمایشی)
- مدل غایب / خطای init / خروجی خالی یا لاتین غالب → fallback به Whisper Small

## ۳) اعتبارسنجی دستگاه

### Diagnostics (APK فعلی، ۶ کلیپ فارسی FLEURS — غیر WalkieTalkie)

| موتور | WER میانگین | CER میانگین | میانه total_ms | P95 |
|---|---:|---:|---:|---:|
| Whisper Small | ۰٫۵۴۱ | ۰٫۱۴۹ | ۵۷۰۸ | ۶۳۲۰ |
| Omnilingual CTC | **۰٫۳۱۰** | **۰٫۰۴۷** | **۴۲۵۸** | ۴۸۱۰ |

این نتایج مسیر diagnostics هستند، نه UI واکی‌تاکی. رفتار پیش‌فرض تولید (تنظیم خاموش) همچنان Whisper Small است.

### WalkieTalkie روی `aa8c71d`

نیاز به نصب APK امضاشده دارد. تا ورود رمز keystore در پنجره PowerShell، smoke میکروفون/swap روی بیلد جدید انجام نشده. CI unit tests (`EnhancedPersianAsrPolicyTest`) در Actions پاس شدند.

## ۴–۶) دقت، تأخیر، حافظه

- Omni در diagnostics فارسی دقیق‌تر و سریع‌تر از Small روی این ۶ نمونه.
- حافظهٔ قبلی Omni diagnostics ≈۵۶۰–۷۶۳ MB PSS در برابر Small ≈۱۰۳۶ MB (فاز ۸C.۲)؛ در این اجرا PSS جدید برای WT چرخه اندازه‌گیری نشد.
- Mozilla ترجمه تولید دست‌نخورده.

## ۷) آفلاین

diagnostics بدون شبکه؛ مدل‌ها محلی. Tiny-Ava/Bluetooth/مدل‌ها حذف نشدند.

## ۸) محدودیت‌ها

- نصب `aa8c71d` و تأیید WT واقعی (swap، recovery، Tiny-Ava، PSS چرخه) منتظر امضا.
- تأیید اثر اصلاح پیشوند MADLAD روی جملهٔ سیب/روغن پس از نصب بیلد جدید مانده.
- Omnilingual بدون LID گفتاری؛ فقط برای میکروفون دستی فارسی وقتی کاربر صریحاً فعال کند.

## ۹) پاکسازی

- فایل‌های موقت `fa_*.wav` از `/data/local/tmp` حذف شدند.
- مدل‌های Omnilingual / Whisper / Mozilla / MADLAD حفظ شدند.
- دادهٔ اپ پاک نشد.
