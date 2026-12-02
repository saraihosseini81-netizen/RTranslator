# گزارش نهایی فاز 8D.2 — یکپارچگی MADLAD و تشخیص پیشرفته فارسی

**تاریخ اعتبارسنجی دستگاه:** ۲۰۲۶-۱۲-۰۲ · Galaxy S21 Ultra · APK امضاشده `aa8c71d` · `adb install -r` موفق · گواهی SHA-256 نرمال‌شده مطابق کلید شخصی.

## تصمیم‌های تولید (بدون تغییر)

- ترجمه پیش‌فرض: **Mozilla Performance**
- MADLAD: **رد به‌عنوان پیش‌فرض**
- ASR پیش‌فرض: **Whisper Small**
- Hybrid خودکار آزمایشی: **غیرفعال**
- گزینه جدید فارسی: **پیش‌فرض خاموش**

---

## ۱) یافته‌های یکپارچگی MADLAD

### علت

**نقص پیاده‌سازی پیشوند زبان** علت اصلی/محتمل توهم‌های ۸D.۱ («سیب→روغن»، آدرس جعلی) است:

- مسیر قبلی: `text = "<2"+tgt+"> " + text` سپس SentencePiece Encode.
- Encode واقعی: `[▁, <2fi>, …]` — **توکن زبان در موقعیت ۰ نیست**.
- قرارداد MADLAD/T5: `<2xx>` باید اولین توکن انکودر باشد.
- تگ‌های `<2fa>/<2fi>/<2en>` در `spiece.model` موجودند (PieceToId درست).

عوامل کمکی: کوانتیزه Int4Acc4؛ فایل‌ها با checksum zip سالم‌اند؛ KV cache هر جمله از `cacheInit` تازه است (شواهد stale state بین جهت‌ها دیده نشد). Decoder start `0` با pad/T5 سازگار است.

### اصلاح کد + غربال ۲ جمله‌ای پس از نصب

اصلاح: `PieceToID("<2"+tgt+">")` + encode(بدنه) + eos؛ و باگ `correctText` (استفاده از `text` خام).

غربال محدود پس از نصب `aa8c71d` (`engine=madlad`، بدون تغییر prefs تولید):

| ورودی | خروجی مشاهده‌شده |
|---|---|
| من می‌خواهم دو کیلو سیب بخرم. → fi | خروجی تباه‌شده عددی (`22 200 22…`) |
| آدرس من خیابان ولیعصر، پلاک ۱۲۳ است. → en | تقریباً فقط فاصله/ویرگول |

**نتیجه:** نقص پیشوند تأیید شد و اصلاح شد؛ ولی با این اصلاح محدود، خروجی هنوز قابل‌تولید نیست (حالت خطای متفاوت). **MADLAD همچنان برای تولید رد است.** بررسی بیشتر عمداً متوقف شد. Peak PSS diagnostics مادلد ≈ **۲٫۴۴ GB**.

جزئیات فنی: `docs/phase8d2_madlad_integrity_fa.md`.

---

## ۲) پیاده‌سازی تشخیص پیشرفته گفتار فارسی

| مورد | مقدار |
|---|---|
| کلید | `enhancedPersianSpeechRecognition` |
| EN | Enhanced Persian speech recognition |
| FA | تشخیص پیشرفته گفتار فارسی |
| پیش‌فرض | **false** (روی دستگاه: `PREF_ABSENT_DEFAULT_OFF`) |

- دستی `fa` → Omnilingual CTC v2 INT8 (مسیر نصب‌شده موجود)
- دستی fi/en و خودکار/dual → Whisper Small
- مدل غایب / init fail / خروجی خالی یا لاتین‌غالب → fallback Small
- Hybrid خودکار فعال نمی‌شود

کد: `OptionalOmnilingualCtcRecognizer`, `EnhancedPersianAsrPolicy`, `WalkieTalkieService`, `EnhancedPersianSpeechPreference`. رشته‌ها در APK تأیید شدند.

---

## ۳) اعتبارسنجی واقعی دستگاه

### نصب

- Cert SHA-256 نرمال‌شده: `2515f448…0e73` — مطابق
- `adb install -r` Success؛ مدل‌های Whisper / Omni / Mozilla / MADLAD از نظر اندازه قبل/بعد یکسان

### WalkieTalkie UI (`ui-aa8c71d/report.json`)

| بررسی | نتیجه |
|---|---|
| باز شدن WT | بله |
| Swap زبان‌ها | selectors + prefs جابه‌جا شدند |
| میکروفون چپ/راست هم‌تراز با زبان | بله |
| Swap دوم (بازگشت) | بله |
| فشار کوتاه میکروفون چپ | بدون کرش مشهود |
| گزینه enhanced | خاموش ماند |
| ترجمه prefs | پیش‌فرض Mozilla |

### Diagnostics ASR فارسی (۶ کلیپ FLEURS — مسیر diagnostics، نه UI WT)

| موتور | WER میانگین | CER | میانه ms | P95 |
|---|---:|---:|---:|---:|
| Whisper Small | ۰٫۵۴۱ | ۰٫۱۴۹ | ۵۷۰۸ | ۶۳۲۰ |
| Omnilingual | **۰٫۳۱۰** | **۰٫۰۴۷** | **۴۲۵۸** | ۴۸۱۰ |

### Mozilla پس از نصب

- fa→en: «Hi, how's it going?» · fa→fi خرید سیب: «Haluan ostaa kaksi kiloa omenoita.» ✅
- Peak PSS Mozilla diagnostics ≈ ۶۲۶–۷۳۲ MB
- یک اجرای Mozilla بلافاصله بعد از مادلد ۲٫۴GB کرش کرد؛ پس از `force-stop` پایدار شد

### Tiny-Ava / TTS سیستم

- Tiny-Ava نصب است (`com.oncillaai.tinyava` v2.1.0)
- `tts_default_synth` تغییر داده نشد (`com.google.android.tts`)

---

## ۴) دقت و تأخیر

- Omni در diagnostics فارسی دقیق‌تر و سریع‌تر از Small روی ۶ نمونه.
- Mozilla مکالمه: ده‌ها–صدها ms؛ مادلد diagnostics: ثانیه‌ها + init سنگین + PSS بالا.
- تأخیر WT واقعی با Omni روشن در این فاز با گفتار زنده خصوصی اندازه‌گیری نشد (محدودیت حریم خصوصی).

## ۵) حافظه

| زمینه | PSS تقریبی |
|---|---|
| Mozilla text diagnostics | ≈۰٫۶–۰٫۷ GB |
| MADLAD integrity diagnostics | ≈۲٫۴ GB |
| WalkieTalkie پس از باز شدن/swap | TOTAL PSS ≈۱٫۴۸ GB |

## ۶) میکروفون و TTS

- Swap و هم‌ترازی mic چپ/راست تأیید شد.
- فشار کوتاه mic بدون کرش.
- تنظیمات سراسری TTS عوض نشد؛ Tiny-Ava موجود است.
- Bluetooth دست‌نخورده (بدون تست جفت‌سازی جدید در این فاز).

## ۷) آفلاین

- مدل‌ها محلی؛ diagnostics ترجمه‌ای بدون API.
- تغییر airplane از adb به‌خاطر SecurityException ممکن نشد؛ با این حال هیچ فراخوانی شبکه در مسیر ترجمه Mozilla استفاده نشد.

## ۸) محدودیت‌ها

- اصلاح پیشوند MADLAD کافی نبود؛ مادلد هنوز تولیدپذیر نیست.
- smoke گفتاری زنده با گزینه enhanced روشن (چرخه کامل ASR→ترجمه→Tiny-Ava + PSS) انجام نشد تا از ضبط خصوصی اجتناب شود.
- یک کرش diagnostics Mozilla بلافاصله پس از مادلد سنگین — نیاز به جداسازی حافظه بین آزمایش‌ها.

## ۹) پاکسازی پس از استقرار

- حذف APKهای امضاشده قدیمی‌تر از latest+rollback: `b276059`, `b5d415a` (+idsig) ≈ **۷۱۶ MB**
- حذف unsigned/aligned منسوخ `b5d415a`
- پاکسازی XML موقت UI از `/sdcard` و استیجینگ مادلد tmp
- **حفظ:** `aa8c71d` + rollback `4e6921a`، همه مدل‌های AI، دادهٔ اپ، Tiny-Ava

**گزینه تشخیص پیشرفته فارسی خاموش ماند.**
