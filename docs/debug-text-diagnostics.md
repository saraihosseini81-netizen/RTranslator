# Debug-only text diagnostics

This interface exists only in the debug APK. Run it only with synthetic, non-private test sentences. Starting Android instrumentation stops the target application and its ongoing translation; finish any conversation first. The runner executes sequentially in a dedicated process, reads only its fixed app-private request, and writes a fixed app-private result. Do not launch multiple runs or use RTranslator simultaneously while testing. No model is downloaded.

Optional top-level `"engine":"mozilla"` (default) or `"engine":"madlad"` selects the neural translation backend for this debug run only. The diagnostic process initializes that engine without writing the production `selectedTranslationModel` preference, and disables Tatoeba/dictionaries for the run so measured output is pure neural MT. The selected model files must already be installed under app-private storage. Do not load Mozilla and MADLAD in the same diagnostic process.

In Windows PowerShell, create a local UTF-8 file without a BOM:

```powershell
New-Item -ItemType Directory -Force 'C:\RTranslatorTests' | Out-Null
$request = @'
{"non_private":true,"cases":[
 {"id":"fa-good-en","source":"fa","target":"en","text":"سلام، حال شما چطور است؟"},
 {"id":"fa-auto-en","source":"fa","target":"en","text":"سلام. حال شما چی تور هست؟"},
 {"id":"fa-manual-en","source":"fa","target":"en","text":"سلام. حال شما چتور است؟"},
 {"id":"fa-good-fi","source":"fa","target":"fi","text":"سلام، حال شما چطور است؟"},
 {"id":"fa-auto-fi","source":"fa","target":"fi","text":"سلام. حال شما چی تور هست؟"},
 {"id":"fa-manual-fi","source":"fa","target":"fi","text":"سلام. حال شما چتور است؟"},
 {"id":"fa-station-en","source":"fa","target":"en","text":"نزدیک‌ترین ایستگاه قطار کجاست؟"},
 {"id":"fa-station-fi","source":"fa","target":"fi","text":"نزدیک‌ترین ایستگاه قطار کجاست؟"},
 {"id":"fi-greeting-fa","source":"fi","target":"fa","text":"Hei, mitä sinulle kuuluu?"},
 {"id":"en-station-fi","source":"en","target":"fi","text":"Where is the nearest railway station?"}
]}
'@
[System.IO.File]::WriteAllText('C:\RTranslatorTests\request.json', $request, [System.Text.UTF8Encoding]::new($false))
```

Transfer bytes without PowerShell's text redirection, then execute and retrieve the result:

```powershell
$adb = 'C:\Users\artin\AppData\Local\Android\Sdk\platform-tools\adb.exe'
& $adb shell run-as nie.translator.rtranslator mkdir -p files/text-diagnostics
cmd /c 'C:\Users\artin\AppData\Local\Android\Sdk\platform-tools\adb.exe shell -T "run-as nie.translator.rtranslator sh -c ''cat > files/text-diagnostics/request.json''" < C:\RTranslatorTests\request.json'
& $adb shell am instrument -w nie.translator.rtranslator/nie.translator.rtranslator.diagnostics.TextDiagnosticInstrumentation
cmd /c 'C:\Users\artin\AppData\Local\Android\Sdk\platform-tools\adb.exe exec-out run-as nie.translator.rtranslator cat files/text-diagnostics/result.json > C:\RTranslatorTests\result.json'
[System.IO.File]::ReadAllText('C:\RTranslatorTests\result.json', [System.Text.Encoding]::UTF8)
```

Only retrieve the result if instrumentation reports `status=completed`; otherwise a result is not guaranteed. Maximum 50 cases and 256 KiB per request; IDs use ASCII letters, digits, `_`, or `-`. Supported codes are `fa`, `fi`, and `en`. The diagnostic process cannot determine whether the operator's declaration `non_private=true` is truthful; never submit private content. Both files remain in app-private storage until deliberately removed by the operator.

`initialization_ms` is translator setup plus language-resource loading for the first case and per-case resource loading thereafter. `inference_ms` measures the existing translation pipeline (including its preprocessing/dictionary lookup), not only model execution. Errors and timeouts are reported without logging input or output. Timing and process isolation require verification on the actual device.
