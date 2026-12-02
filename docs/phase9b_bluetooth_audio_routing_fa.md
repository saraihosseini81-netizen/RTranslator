# فاز 9B — مسیریابی صوتی بلوتوث و پایداری مکالمه WalkieTalkie

## تمایز مهم

| موضوع | نقش در RTranslator |
| --- | --- |
| `BluetoothCommunicator` / Conversation P2P | پیام‌رسانی بین دو گوشی — **نه** هدست |
| `ConversationAudioRouter` + Recorder SCO/HFP | میکروفون/بلندگوی هدست بلوتوث در مکالمه |

## وضعیت قبلی (code-level)

- WalkieTalkie: `Recorder(..., useBluetoothHeadset=false)` → **بدون** مسیر هدست.
- Conversation: `useBluetoothHeadset=true` با `startBluetoothSco` قدیمی + تشخیص `TYPE_BLUETOOTH_SCO`.
- `BluetoothHeadsetUtils` (legacy `startVoiceRecognition`) در Conversation **کامنت** بود و استارت نمی‌شد.
- مجوزها: `BLUETOOTH_CONNECT`، `MODIFY_AUDIO_SETTINGS`، FGS میکروفون؛ compile/target SDK 36.

## تغییرات 9B

1. `ConversationAudioRouter`: اولویت `setCommunicationDevice` (API 31+) سپس SCO قدیمی؛ `MODE_IN_COMMUNICATION`؛ `release` هنگام خروج از سرویس.
2. WalkieTalkie اکنون هدست را مانند Conversation فعال می‌کند.
3. Recorder: دیگر A2DP را به‌عنوان میک مکالمه قبول نمی‌کند؛ ترجیح communication-device برای SCO.
4. هنگام TTS روی مسیر BT، میک خاموش نمی‌شود (سیاست قبلی Conversation)؛ روی بلندگوی گوشی خاموش می‌شود تا فیدبک کم شود.
5. لاگ غیرمحتوایی `audio_route` روی voice_end / playback_start.

## ترکیبات پشتیبانی‌شده (وعدهٔ سخت‌افزاری محدود)

- میک + اسپیکر داخلی
- میک + گوشی هدست بلوتوث (HFP/SCO) وقتی هدست متصل و Android اجازه دهد

ترکیب مستقل «فقط A2DP خروجی + میک گوشی» یا «میک BT + اسپیکر گوشی» به‌صورت جداگانه انتخاب نمی‌شود.

## تأیید فیزیکی

بدون هدست متصل روی دستگاه فعلی تأیید فیزیکی انجام نمی‌شود؛ فقط dumpsys/کد/یونیت‌تست.
