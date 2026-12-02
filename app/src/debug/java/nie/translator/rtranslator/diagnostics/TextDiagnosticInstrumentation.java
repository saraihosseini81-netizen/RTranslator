package nie.translator.rtranslator.diagnostics;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.Debug;
import android.os.Process;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import nie.translator.rtranslator.BuildConfig;
import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.Translator;

/** Runs only user-supplied, non-private text in a separate debug process. */
public final class TextDiagnosticInstrumentation extends Instrumentation {
    private static final long TIMEOUT_SECONDS = 180;
    private static final Global.RTranslatorMode MODE = Global.RTranslatorMode.TEXT_TRANSLATION_MODE;

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle summary = new Bundle();
        int resultCode = Activity.RESULT_CANCELED;
        try {
            if (!BuildConfig.DEBUG || (getTargetContext().getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0
                    || !"nie.translator.rtranslator:diagnostic".equals(Application.getProcessName())) {
                throw new IllegalStateException("debug_process_required");
            }
            File directory = new File(getTargetContext().getFilesDir(), "text-diagnostics");
            if (!directory.isDirectory()) throw new IllegalStateException("request_directory_missing");
            try (RandomAccessFile lockFile = new RandomAccessFile(new File(directory, "lock"), "rw");
                 FileLock lock = lockFile.getChannel().tryLock()) {
                if (lock == null) throw new IllegalStateException("diagnostic_busy");
                File previousResult = new File(directory, "result.json");
                if (previousResult.exists() && !previousResult.delete()) throw new IllegalStateException("stale_result");
                File request = new File(directory, "request.json");
                if (!request.isFile() || request.length() > TextDiagnosticProtocol.MAX_BYTES) throw new IllegalArgumentException("invalid_request_file");
                byte[] bytes = Files.readAllBytes(request.toPath());
                String json = TextDiagnosticProtocol.decode(bytes);
                TextDiagnosticProtocol.Request parsed = TextDiagnosticProtocol.parse(json);
                List<TextDiagnosticProtocol.TestCase> cases = parsed.cases;
                String engineWire = parsed.engine.wire;
                int translatorMode = parsed.engine == TextDiagnosticProtocol.Engine.MADLAD
                        ? Translator.MADLAD_CACHE : Translator.MOZILLA;
                waitForIdleSync(); // Application.onCreate must finish before reading Global state.
                Global global = (Global) getTargetContext().getApplicationContext();
                long initStart = SystemClock.elapsedRealtime();
                WaitResult init = new WaitResult();
                // Disable Tatoeba/dictionaries so measured output is pure neural MT.
                // Do not persist preferences; diagnostics-only initializer.
                global.initializeTranslatorForDiagnostics(translatorMode, false, false, false, init.listener());
                String initialError = null;
                try { init.await(); }
                catch (DiagnosticTimeout e) { initialError = "initialization_timeout"; }
                catch (Exception e) { initialError = "initialization_failed"; }
                long initialMs = SystemClock.elapsedRealtime() - initStart;
                long peakPssKb = samplePssKb();
                Translator translator = global.getTranslator();
                List<TextDiagnosticProtocol.Result> results = new ArrayList<>();
                boolean abort = false;
                for (TextDiagnosticProtocol.TestCase c : cases) {
                    if (initialError != null) {
                        results.add(new TextDiagnosticProtocol.Result(c, engineWire, "error", null, initialError, null, initialMs, peakPssKb));
                        continue;
                    }
                    if (abort) {
                        results.add(new TextDiagnosticProtocol.Result(c, engineWire, "error", null, "skipped_after_timeout", null, null, peakPssKb));
                        continue;
                    }
                    try {
                        long loadingStart = SystemClock.elapsedRealtime();
                        WaitResult loaded = new WaitResult();
                        CustomLocale source = CustomLocale.getInstance(c.source);
                        CustomLocale target = CustomLocale.getInstance(c.target);
                        translator.loadLanguageResources(source, target, MODE, loaded.listener());
                        loaded.await();
                        long loadingMs = SystemClock.elapsedRealtime() - loadingStart + initialMs;
                        initialMs = 0;
                        peakPssKb = Math.max(peakPssKb, samplePssKb());
                        CountDownLatch done = new CountDownLatch(1);
                        AtomicReference<String> output = new AtomicReference<>();
                        AtomicReference<String> error = new AtomicReference<>();
                        AtomicLong inference = new AtomicLong(-1);
                        translator.translate(c.text, source, target, global.getBeamSize(), false, MODE, new Translator.TranslateListener() {
                            @Override public void onInferenceDuration(long ms) { inference.set(ms); }
                            @Override public void onTranslatedText(String input, String translated, String[] synonyms, long id,
                                    boolean isFinal, ResultType type, CustomLocale in, CustomLocale out) {
                                if (isFinal) { output.set(translated); done.countDown(); }
                            }
                            @Override public void onFailure(int[] reasons, long value) { error.set("translation_failed"); done.countDown(); }
                        });
                        if (!done.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) throw new DiagnosticTimeout();
                        peakPssKb = Math.max(peakPssKb, samplePssKb());
                        if (error.get() != null || output.get() == null) {
                            results.add(new TextDiagnosticProtocol.Result(c, engineWire, "error", null, "translation_failed", null, loadingMs, peakPssKb));
                        } else {
                            results.add(new TextDiagnosticProtocol.Result(c, engineWire, "success", output.get(), null,
                                    inference.get() < 0 ? null : inference.get(), loadingMs, peakPssKb));
                        }
                    } catch (DiagnosticTimeout e) {
                        abort = true;
                        peakPssKb = Math.max(peakPssKb, samplePssKb());
                        results.add(new TextDiagnosticProtocol.Result(c, engineWire, "error", null, "timeout", null, null, peakPssKb));
                    } catch (Exception e) {
                        peakPssKb = Math.max(peakPssKb, samplePssKb());
                        results.add(new TextDiagnosticProtocol.Result(c, engineWire, "error", null, "initialization_failed", null, null, peakPssKb));
                    }
                }
                File temp = new File(directory, "result.tmp");
                try (FileOutputStream stream = new FileOutputStream(temp)) {
                    stream.write(TextDiagnosticProtocol.encode(results).getBytes(StandardCharsets.UTF_8));
                    stream.getFD().sync();
                }
                if (!temp.renameTo(new File(directory, "result.json"))) throw new IllegalStateException("result_write_failed");
                summary.putString("status", "completed");
                summary.putString("engine", engineWire);
                summary.putLong("peak_pss_kb", peakPssKb);
                resultCode = Activity.RESULT_OK;
            }
        } catch (Exception e) {
            // Never put supplied input, output or exception details in logcat or the instrumentation status.
            summary.putString("status", "error");
            summary.putString("reason", e instanceof DiagnosticTimeout ? "initialization_timeout" : "request_or_initialization_failed");
        } finally {
            // Release ONNX MT graphs (esp. MADLAD) before process exit so a subsequent Mozilla
            // diagnostic / main-app session does not inherit closed-but-referenced native state.
            try {
                Global g = (Global) getTargetContext().getApplicationContext();
                if (g != null && g.getTranslator() != null) {
                    WaitResult restore = new WaitResult();
                    g.restoreMozillaTranslatorAfterDiagnostics(restore.listener());
                    try { restore.await(); } catch (Exception ignored) { }
                }
            } catch (Exception ignored) { }
            finish(resultCode, summary);
            if ("nie.translator.rtranslator:diagnostic".equals(Application.getProcessName())) Process.killProcess(Process.myPid());
        }
    }

    private long samplePssKb() {
        try {
            Debug.MemoryInfo info = new Debug.MemoryInfo();
            Debug.getMemoryInfo(info);
            return info.getTotalPss();
        } catch (Exception e) {
            try {
                ActivityManager am = (ActivityManager) getTargetContext().getSystemService(Context.ACTIVITY_SERVICE);
                if (am == null) return -1;
                Debug.MemoryInfo[] infos = am.getProcessMemoryInfo(new int[]{Process.myPid()});
                if (infos == null || infos.length == 0) return -1;
                return infos[0].getTotalPss();
            } catch (Exception ignored) {
                return -1;
            }
        }
    }

    private static final class DiagnosticTimeout extends Exception {}
    private static final class WaitResult {
        private final CountDownLatch done = new CountDownLatch(1);
        private volatile boolean failed;
        Translator.GeneralListener listener() {
            return new Translator.GeneralListener() {
                @Override public void onSuccess() { done.countDown(); }
                @Override public void onFailure(int[] reasons, long value) { failed = true; done.countDown(); }
            };
        }
        void await() throws Exception {
            if (!done.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) throw new DiagnosticTimeout();
            if (failed) throw new IllegalStateException("initialization_failed");
        }
    }
}
