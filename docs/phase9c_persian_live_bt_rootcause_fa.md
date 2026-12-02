# فاز 9C — ریشه‌یابی خطای فارسی زنده / بلوتوث (با Enhanced فعال)

**Pref تأییدشده روی دستگاه:** `enhancedPersianSpeechRecognition=true`  
**زبان‌ها هنگام بررسی:** `firstLanguage=fa`, `secondLanguage=fi`  
**هدست:** JBL TUNE235NC TWS متصل  
**Commit پایه قبل از اصلاحات 9C:** `96a09a7`  
**Commit نصب‌شده پس از اصلاحات 9C:** `fd6516f` (`adb install -r`، cert `2515f448…0e73`، Enhanced همچنان `true`، مدل‌ها intact)  
**پاکسازی:** آخرین APK `fd6516f` + rollback `96a09a7`؛ حدود ۱۳۶۸ MB آزاد شد.

## یافتهٔ کلیدی (تفکیک شواهد)

| ادعا | نوع شواهد |
| --- | --- |
| Enhanced روشن است | prefs دستگاه |
| مسیر Automatic حتی با Enhanced فقط Whisper Small است | code-level + لاگ زنده `asr` dual `candidates=2` و `recognition_mode=automatic` |
| Omnilingual فقط روی میک دستی تک‌زبانهٔ `fa` اجرا می‌شود | `EnhancedPersianAsrPolicy` |
| مسیر بلوتوث هنگام WalkieTalkie واقعاً HFP/SCO است | dumpsys + لاگ `audio_route=BLUETOOTH_SCO` |
| Omnilingual روی WAV تمیز فارسی خوب کار می‌کند | diagnostic `experimental_omnilingual_ctc_int8` برای `fa_00..02` |
| خطای زنده را نمی‌توان فقط به Whisper Small نسبت داد | Enhanced روشن بود؛ Automatic از Omni استفاده نمی‌کند |
| تأخیر نهایی‌سازی دستی | Omni سپس در fallback به‌صورت سریالی Whisper |

---

## ۱. آیا میک دستی فارسی واقعاً Omnilingual CTC v2 را زد؟

**شرط کد:** فقط اگر `enhanced && manualSingle && languageCode=="fa"`.

- میک Automatic یا manual dual → **همیشه** Whisper Small (حتی با Enhanced).
- میک دستی سمت فارسی (`fa`) → Omni، مگر مدل/init شکست بخورد.

**تأیید فیزیکی در این دور برای Automatic:** لاگ‌های زنده با هدست SCO، `recognition_mode=automatic` و موتور dual Whisper بودند — نه Omni.

**نتیجه:** اگر کاربر در تست هدست از Automatic استفاده کرده باشد، Omni اجرا نشده حتی با Enhanced روشن. برای تأیید Omni باید میک دستی فارسی فشرده شود و لاگ `asr_engine=experimental_omnilingual_ctc_int8` دیده شود (پس از بیلد 9C).

---

## ۲. Fallback پنهان به Whisper Small

Fallbackهای کد (بدون لاگ متن خصوصی):

| علت | قبل از 9C | پس از 9C |
| --- | --- | --- |
| مدل/init در دسترس نیست | fallback | `fallback_reason=omni_unavailable` |
| خروجی خالی | fallback | `fallback_reason=omni_empty` |
| خروجی لاتین‌محور بدون عربی | fallback | `fallback_reason=omni_latin_dump` |
| Exception | fallback | `fallback_reason=omni_exception` |

سپس Whisper روی **همان** بافر اجرا می‌شود → تأخیر دوبل.

---

## ۳. مسیر ورودی میکروفون بلوتوث

با WalkieTalkie باز و JBL متصل:

- `Active communication device = bt_sco_hs` (JBL)
- `mScoAudioState = SCO_STATE_ACTIVE_INTERNAL`
- لاگ اپ: `audio_route=BLUETOOTH_SCO`

خارج از WalkieTalkie اغلب A2DP فعال است؛ SCO با ورود به مکالمه فعال می‌شود.

---

## ۴. کیفیت HFP/SCO در برابر میک داخلی

- HFP/SCO پهنای باند محدود (کلاسیک ~۸ kHz؛ روی این دستگاه پروفایل خروجی SCO تا ۴۸ kHz گزارش شد، ولی کیفیت مکالمه همچنان محدودتر از WAV استودیویی است).
- AudioRecord قبلاً `AudioSource.MIC` بود؛ برای مسیر هدست به `VOICE_COMMUNICATION` تغییر کرد تا با communication-device سازگارتر باشد.
- نرخ هدف اپ همچنان ۱۶ kHz mono float؛ resample سیستم از SCO به ۱۶ kHz در لایهٔ Android انجام می‌شود (نه مثل `WavPcmReader` صریح).

---

## ۵. Sample rate / clip / VAD / segmentation

| مورد | زنده | WAV تشخیصی |
| --- | --- | --- |
| نرخ | AudioRecord ۱۶ kHz | هر ۸–۴۸ kHz → resample خطی به ۱۶ kHz |
| منبع | MIC (قدیم) / VOICE_COMMUNICATION (جدید روی BT) | فایل |
| VAD | فقط Automatic (Silero + آستانه دامنه) | ندارد؛ کل فایل |
| Manual | بدون VAD؛ تا رها کردن دکمه ضبط می‌کند | — |
| حداکثر | ۲۹ s | حداکثر ۳۰ s پس از تبدیل |
| نرمال‌سازی Omni | mean/var | همان |
| برش سکوت | قبلاً نبود | فایل‌ها از قبل trim شده‌اند |

---

## ۶–۷. تفاوت pipeline و مقایسه دقت

- WAV Omni (`fa_00..02` با مرجع‌های شناخته‌شدهٔ قبلی): CER ≈ ۰٫۰۰۰–۰٫۰۶۲، WER ≈ ۰٫۲۷–۰٫۳۹، total میانه ≈ ۴٫۴ s — مدل روی صوت تمیز قابل قبول است (هم‌راستا با فاز 9A، میانه Omni ≈ ۳۹۳۵ ms / WER ≈ ۰٫۲۹).
- موارد `fa_03..05` در این دور با مرجع‌های احتمالاً ناهماهنگ WER≈۱ دادند و برای نتیجه‌گیری مدل استفاده نشدند.
- خطای زنده روی هدست با احتمال زیاد ترکیبی است از: (الف) Automatic→Whisper به‌جای Omni، (ب) بافر دستی با سکوت ابتدا/انتها، (ج) کیفیت SCO، (د) fallback سریالی Omni→Whisper، (ه) مسابقهٔ utterance-id در callbackهای ASR.

---

## ۸. تأخیر نهایی‌سازی میک دستی

علل تأییدشدهٔ code-level:

1. تشخیص فقط پس از `stopRecording()` / رها کردن دکمه شروع می‌شود.
2. Omni روی ترد جداگانه کل بافر را می‌خورد.
3. در fallback، Whisper **بعد از** Omni اجرا می‌شود (جمع تأخیر).
4. قبل از 9C، پرچم manual قبل از `stopRecording` پاک می‌شد (routing هنوز از session فریزشده استفاده می‌کرد؛ ترتیب اصلاح شد).

رفتار Automatic حفظ شده است (همچنان Whisper Small، بدون auto-hybrid).

---

## ۹–۱۰. منشأ خطا: مدل یا pipeline؟

- روی WAV تمیز، Omnilingual CTC v2 برای فارسی قابل استفاده است → خطاهای شدید زنده را نمی‌توان «فقط ضعف مدل» نامید.
- با Enhanced روشن، Automatic همچنان Whisper است → نسبت دادن خطا به «Whisper چون Enhanced خاموش بود» نادرست است؛ اما نسبت دادن به «Omni خراب است» هم بدون لاگ `asr_engine` نادرست است.
- محتمل‌ترین ریشه برای تجربهٔ کاربر روی هدست: **pipeline زنده** (مسیر Automatic، SCO، سکوت دستی، fallback دوبل، همبستگی utterance) نه جایگزین کردن مدل.

---

## اصلاحات هدفمند پیاده‌سازی‌شده

1. لاگ غیرمحتوایی `asr_engine` / `fallback_reason` / `audio_ms` / `peak` / `rms` / `clips` / trim.
2. Trim سکوت ابتدا/انتها قبل از Omni (آستانهٔ پیش‌فرض Recorder، بدون تغییر حساسیت تنظیمات).
3. عبور `utteranceId` واقعی از Recognizer به callbackها (رفع نسبت‌دهی غلط ASR_DONE).
4. `AudioSource.VOICE_COMMUNICATION` وقتی مسیر هدست فعال است.
5. نهایی‌سازی ضبط قبل از پاک‌کردن پرچم manual.

بدون دانلود مدل، بدون تصحیح واژه‌ای هاردکد، بدون تغییر حساسیت تنظیمات کاربر.
