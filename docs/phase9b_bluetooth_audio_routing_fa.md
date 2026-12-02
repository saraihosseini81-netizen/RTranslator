# فاز 9B — مسیریابی صوتی بلوتوث و پایداری مکالمه WalkieTalkie

**Commit نصب‌شده و تأییدشده روی دستگاه:** `96a09a7`  
**Rollback نگه داشته‌شده:** `dd59028` (آخرین known-good قبل از باگ NPE در `ebcfe04`)  
**گزارش مرجع Phase 9A:** `77d77c8` / پیاده‌سازی `dd59028`  
**CI:** workflow `46841451530` موفقیت‌آمیز؛ امضا با اثرانگشت SHA-256 شخصی `2515f448…0e73`؛ `adb install -r` بدون پاک‌کردن داده.

## تمایز مهم

| موضوع | نقش در RTranslator |
| --- | --- |
| `BluetoothCommunicator` / Conversation P2P | پیام‌رسانی بین دو گوشی — **نه** هدست |
| `ConversationAudioRouter` + Recorder SCO/HFP | میکروفون/بلندگوی هدست بلوتوث در مکالمه |

---

## ۱. پشتیبانی بلوتوث موجود و محدودیت‌ها

### یافتهٔ code-level (قبل از 9B)
- WalkieTalkie قبلاً `Recorder(..., useBluetoothHeadset=false)` داشت → مسیر هدست عملاً غیرفعال بود.
- Conversation مسیر SCO قدیمی داشت؛ `BluetoothHeadsetUtils` legacy عمدتاً کامنت بود.
- مجوزها شامل `BLUETOOTH_CONNECT` و `MODIFY_AUDIO_SETTINGS`؛ targetSdk 36 (Android 15 APIها در دسترس).

### محدودیت Android (فرض مستند، نه تأیید هدست)
- HFP/SCO معمولاً ورودی/خروجی را **با هم** جفت می‌کند.
- A2DP رسانه است نه میک مکالمه.
- انتخاب مستقل «میک گوشی + فقط A2DP» یا «میک BT + اسپیکر گوشی» وعده داده نمی‌شود.

---

## ۲. بهبودهای مسیریابی پیاده‌سازی‌شده

1. `ConversationAudioRouter`: اولویت `setCommunicationDevice` (API 31+) سپس SCO قدیمی؛ `MODE_IN_COMMUNICATION`؛ `release` در `onDestroy`.
2. WalkieTalkie: `Recorder(..., true)` + refresh مسیر.
3. Conversation: refresh روی رویدادهای SCO.
4. سیاست TTS: روی BT میک خاموش نمی‌شود؛ روی builtin هنگام TTS برای کاهش فیدبک خاموش می‌شود.
5. لاگ غیرمحتوایی `RTranslatorAudioRoute` / `audio_route`.
6. **رفع crash حیاتی:** ساخت روتر فقط در `onCreate` سرویس — روی `ebcfe04` فیلد initializer قبل از attach باعث `NullPointerException` و Force finish می‌شد؛ با `96a09a7` رفع شد.

---

## ۳. ترکیبات پشتیبانی‌شده

| ترکیب | وضعیت |
| --- | --- |
| میک + اسپیکر/ایس‌پیس داخلی | **تأیید فیزیکی روی دستگاه** (`route=builtin`) |
| میک + گوشی هدست HFP/SCO | پیاده‌سازی شده؛ **بدون هدست متصل تأیید فیزیکی نشده** |
| میک گوشی + فقط A2DP | مستقل انتخاب نمی‌شود |
| میک BT + فقط اسپیکر گوشی | مستقل انتخاب نمی‌شود |

Fallback بدون SCO: `BUILTIN` + `MODE_IN_COMMUNICATION`.

---

## ۴. پایداری مکالمهٔ پیوسته

### تأیید فیزیکی روی دستگاه (مسیر builtin)
- ورود به WalkieTalkie: `route=builtin`، `recorder started`، مالک حالت صوت `MODE_IN_COMMUNICATION` = pid اپ.
- Mute مرکزی: `recorder stopped`؛ Unmute: `recorder started` — بدون حلقهٔ بی‌پایان.
- دکمهٔ تعویض زبان در UI باقی و بدون FATAL.
- خروج: `route=released`، حالت صوت به `MODE_NORMAL` برگشت؛ مالک حالت صفر شد.
- چرخهٔ دوم ورود/خروج: همان رفتار؛ بدون FATAL.

### code-level
- بازیابی میک پس از TTS با `MicRecoveryPolicy` (mute / manual / `serviceStopping`).
- بدون فعال‌سازی میک پس از خروج سرویس.
- Tiny-Ava و ترجیحات سراسری TTS سیستم تغییر نکرده‌اند.

---

## ۵. تأخیر end-to-end واقعی

- شناسه‌های utterance فاز 9A حفظ شده‌اند؛ فیلد `audio_route` به لاگ timing اضافه شد.
- **زمان‌های WAV تشخیصی 9A** (مثلاً میانه Whisper Small فارسی ≈ ۴۸۷۴ ms) **معادل زمان فیزیکی میک→بلندگو نیستند.**
- در این فاز بدون گفتار واقعی کاربر، اندازه‌گیری زندهٔ `voice_end → recognized/translated/playback` / `playback → mic_ready` ثبت نشد.
- مقایسهٔ phone در برابر Bluetooth: فقط مسیر phone/builtin قابل مشاهده بود (BT خاموش).

---

## ۶. وضعیت تأیید فیزیکی بلوتوث

- آداپتر بلوتوث: **OFF** (airplane mode).
- `mBluetoothHeadsetDevice=null`، `SCO_STATE_INACTIVE`، preferred BT communication device ندارد.
- **مسیریابی هدست بلوتوث تأیید فیزیکی/شنیداری نشده است.** فقط کد + یونیت‌تست نام انواع دستگاه + dumpsys بدون هدست.

---

## ۷. حافظه و کرش

| مورد | نتیجه |
| --- | --- |
| کرش `ebcfe04` | تأییدشده: NPE در `ConversationAudioRouter.<init>` هنگام ساخت WalkieTalkieService |
| پس از `96a09a7` | بدون FATAL در باز/بستن WalkieTalkie، mute/unmute، تعویض زبان |
| PSS تقریبی در WalkieTalkie | حدود ۱۰۱۰–۱۰۵۶ MB TOTAL PSS (مدل‌ها از قبل بارگذاری‌شده؛ داده پاک نشد) |

---

## ۸. تأیید آفلاین

- `airplane_mode_on=1`، Wi‑Fi خاموش در تنظیمات تست.
- مدل‌های محلی (Whisper و …) پس از `install -r` موجود ماندند.
- prefs: `enhancedPersianSpeechRecognition=false`؛ `walkieTalkieAutoTTS=true`.
- بدون دانلود مدل جدید؛ Mozilla پیش‌فرض ترجمه و Whisper Small پیش‌فرض ASR حفظ شدند؛ hybrid خودکار خاموش.

---

## ۹. محدودیت‌های باقی‌مانده

- نیاز به هدست فیزیکی متصل برای تأیید HFP/SCO و مقایسهٔ تأخیر BT.
- نیاز به گفتار واقعی کاربر برای اعداد E2E زندهٔ مکالمه.
- ترکیب I/O مستقل فراتر از جفت HFP/SCO پشتیبانی نمی‌شود.
- در حالت airplane، تأیید شنیداری TTS به همکاری کاربر وابسته است.

---

## ۱۰. پاکسازی پس از استقرار

- نگه داشته شد: `RTranslator-personal-signed-96a09a7.apk` (+idsig) و rollback `…-dd59028.apk` (+idsig) + اسکریپت‌های امضا.
- حذف شد: unsigned/aligned/extract/ci قدیمی، APK امضاشدهٔ `ebcfe04` و `aa8c71d`، اسکریپت‌ها و dumpهای UI موقت منسوخ.
- **فضای آزادشده ≈ ۳۷۵۹ MB** در `C:\Users\artin\RTranslator-Builds`.
- دادهٔ اپ و مدل‌های روی گوشی پاک نشدند.

---

## خلاصهٔ تفکیک شواهد

| ادعا | نوع شواهد |
| --- | --- |
| WalkieTalkie روی builtin کار می‌کند و مسیر را آزاد می‌کند | فیزیکی دستگاه |
| Mute/unmute و نبود کرش پس از NPE-fix | فیزیکی دستگاه |
| پشتیبانی هدست HFP در کد WalkieTalkie | code-level |
| عملکرد واقعی هدست بلوتوث | **تأیید نشده** |
| تأخیر کامل مکالمه زنده | **اندازه‌گیری نشده** (بدون گفتار واقعی در این دور) |
