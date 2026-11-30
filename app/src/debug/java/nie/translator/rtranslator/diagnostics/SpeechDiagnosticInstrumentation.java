package nie.translator.rtranslator.diagnostics;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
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
import java.util.concurrent.atomic.AtomicReference;
import nie.translator.rtranslator.BuildConfig;
import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.voice_translation._walkie_talkie_mode._walkie_talkie.WalkieTalkieService;
import nie.translator.rtranslator.voice_translation.neural_networks.NeuralNetworkApi;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.Recognizer;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.RecognizerListener;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.RecognizerMultiListener;

/**
 * Runs only user-supplied, non-private WAV samples through production Recognizer in a separate debug process.
 * Starting instrumentation stops the target application; finish conversations first.
 */
public final class SpeechDiagnosticInstrumentation extends Instrumentation {
    private static final long INIT_TIMEOUT_SECONDS = 180;
    private static final long CASE_TIMEOUT_SECONDS = 180;

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle summary = new Bundle();
        int resultCode = Activity.RESULT_CANCELED;
        Recognizer recognizer = null;
        RecognizerListener singleListener = null;
        RecognizerMultiListener multiListener = null;
        try {
            if (!BuildConfig.DEBUG || (getTargetContext().getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0
                    || !"nie.translator.rtranslator:diagnostic".equals(Application.getProcessName())) {
                throw new IllegalStateException("debug_process_required");
            }
            File directory = new File(getTargetContext().getFilesDir(), "speech-diagnostics");
            File audioDirectory = new File(directory, "audio");
            if (!directory.isDirectory()) throw new IllegalStateException("request_directory_missing");
            try (RandomAccessFile lockFile = new RandomAccessFile(new File(directory, "lock"), "rw");
                 FileLock lock = lockFile.getChannel().tryLock()) {
                if (lock == null) throw new IllegalStateException("diagnostic_busy");
                File previousResult = new File(directory, "result.json");
                if (previousResult.exists() && !previousResult.delete()) throw new IllegalStateException("stale_result");
                File request = new File(directory, "request.json");
                if (!request.isFile() || request.length() > SpeechDiagnosticProtocol.MAX_BYTES) {
                    throw new IllegalArgumentException("invalid_request_file");
                }
                byte[] bytes = Files.readAllBytes(request.toPath());
                String json = SpeechDiagnosticProtocol.decode(bytes);
                List<SpeechDiagnosticProtocol.TestCase> cases = SpeechDiagnosticProtocol.parse(json);
                waitForIdleSync();
                Global global = (Global) getTargetContext().getApplicationContext();
                WaitInit init = new WaitInit();
                long initStart = SystemClock.elapsedRealtime();
                global.initializeSpeechRecognizer(init.listener());
                String initialError = null;
                try { init.await(); }
                catch (DiagnosticTimeout e) { initialError = "initialization_timeout"; }
                catch (Exception e) { initialError = "initialization_failed"; }
                long initializationMs = SystemClock.elapsedRealtime() - initStart;
                recognizer = global.getSpeechRecognizer();
                AtomicReference<TimingSample> timingRef = new AtomicReference<>();
                AtomicReference<RecognitionSample> recognitionRef = new AtomicReference<>();
                CountDownLatch[] doneHolder = new CountDownLatch[1];
                if (recognizer != null && initialError == null) {
                    recognizer.setUtteranceTimingListener((utteranceId, preprocessMs, encoderMs, decoderMs) ->
                            timingRef.set(new TimingSample(utteranceId, preprocessMs, encoderMs, decoderMs)));
                    singleListener = new RecognizerListener() {
                        @Override public void onSpeechRecognizedResult(String text, String languageCode,
                                double confidenceScore, boolean isFinal) {
                            if (!isFinal) return;
                            recognitionRef.set(new RecognitionSample(text, languageCode));
                            if (doneHolder[0] != null) doneHolder[0].countDown();
                        }
                        @Override public void onError(int[] reasons, long value) {
                            recognitionRef.set(RecognitionSample.error("recognition_failed"));
                            if (doneHolder[0] != null) doneHolder[0].countDown();
                        }
                    };
                    multiListener = new RecognizerMultiListener() {
                        @Override public void onSpeechRecognizedResult(String text1, String languageCode1,
                                double confidenceScore1, String text2, String languageCode2, double confidenceScore2) {
                            boolean preferFirst = confidenceScore1 >= confidenceScore2;
                            recognitionRef.set(new RecognitionSample(
                                    preferFirst ? text1 : text2,
                                    preferFirst ? languageCode1 : languageCode2));
                            if (doneHolder[0] != null) doneHolder[0].countDown();
                        }
                        @Override public void onError(int[] reasons, long value) {
                            recognitionRef.set(RecognitionSample.error("recognition_failed"));
                            if (doneHolder[0] != null) doneHolder[0].countDown();
                        }
                    };
                    recognizer.addCallback(singleListener);
                    recognizer.addMultiCallback(multiListener);
                } else if (initialError == null) {
                    initialError = "initialization_failed";
                }

                List<SpeechDiagnosticProtocol.Result> results = new ArrayList<>();
                boolean abort = false;
                // cold_first_attempt = first recognition attempt after init (success or model failure).
                // warm = every subsequent recognition attempt. Initialization is reported separately.
                boolean firstAttemptDone = false;
                boolean firstSuccessRecorded = false;
                for (SpeechDiagnosticProtocol.TestCase c : cases) {
                    if (initialError != null) {
                        results.add(errorResult(c, initialError, null));
                        continue;
                    }
                    if (abort) {
                        results.add(errorResult(c, "skipped_after_timeout", null));
                        continue;
                    }
                    String phase = firstAttemptDone ? "warm" : "cold_first_attempt";
                    try {
                        File wavFile = new File(audioDirectory, c.wav);
                        File parent = wavFile.getCanonicalFile().getParentFile();
                        if (parent == null || !parent.equals(audioDirectory.getCanonicalFile())) {
                            throw new IllegalArgumentException("invalid_wav_path");
                        }
                        WavPcmReader.Audio audio = WavPcmReader.read(wavFile);
                        timingRef.set(null);
                        recognitionRef.set(null);
                        CountDownLatch done = new CountDownLatch(1);
                        doneHolder[0] = done;
                        recognizer.stop();
                        long totalStart = SystemClock.elapsedRealtime();
                        if ("auto".equals(c.mode)) {
                            // Dual-language Whisper confidence path only — not full WalkieTalkie
                            // detectLanguage + translate automatic routing.
                            recognizer.recognize(audio.samples, WalkieTalkieService.SPEECH_BEAM_SIZE, c.language1, c.language2);
                        } else {
                            recognizer.recognize(audio.samples, WalkieTalkieService.SPEECH_BEAM_SIZE, c.language);
                        }
                        if (!done.await(CASE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) throw new DiagnosticTimeout();
                        long totalMs = SystemClock.elapsedRealtime() - totalStart;
                        firstAttemptDone = true;
                        RecognitionSample recognition = recognitionRef.get();
                        TimingSample timing = timingRef.get();
                        if (recognition == null || recognition.failed) {
                            results.add(new SpeechDiagnosticProtocol.Result(c, "error", null, null,
                                    audio.durationSeconds * 1000.0, timing == null ? null : timing.preprocessMs,
                                    timing == null ? null : timing.encoderMs, timing == null ? null : timing.decoderMs,
                                    totalMs, null, null, phase, timing == null ? null : timing.utteranceId,
                                    recognition == null ? "recognition_failed" : recognition.error));
                        } else {
                            SpeechErrorMetrics.Scores scores = SpeechErrorMetrics.score(
                                    c.referenceLanguage, c.referenceText, recognition.text);
                            // Distinguish first successful inference from later warm successes.
                            String successPhase;
                            if (!firstSuccessRecorded) {
                                successPhase = "cold_first_attempt".equals(phase)
                                        ? "cold_first_success" : "warm_first_success";
                                firstSuccessRecorded = true;
                            } else {
                                successPhase = "warm";
                            }
                            results.add(new SpeechDiagnosticProtocol.Result(c, "success", recognition.language,
                                    recognition.text, audio.durationSeconds * 1000.0,
                                    timing == null ? null : timing.preprocessMs,
                                    timing == null ? null : timing.encoderMs,
                                    timing == null ? null : timing.decoderMs,
                                    totalMs, scores.wer, scores.cer, successPhase,
                                    timing == null ? null : timing.utteranceId, null));
                        }
                    } catch (DiagnosticTimeout e) {
                        abort = true;
                        firstAttemptDone = true;
                        recognizer.stop();
                        results.add(errorResult(c, "timeout", phase));
                    } catch (IllegalArgumentException e) {
                        String reason = e.getMessage() == null ? "invalid_wav" : e.getMessage();
                        results.add(errorResult(c, reason, phase));
                    } catch (Exception e) {
                        firstAttemptDone = true;
                        results.add(errorResult(c, "recognition_failed", phase));
                    } finally {
                        doneHolder[0] = null;
                    }
                }

                File temp = new File(directory, "result.tmp");
                try (FileOutputStream stream = new FileOutputStream(temp)) {
                    stream.write(SpeechDiagnosticProtocol.encode(results,
                            initialError == null ? initializationMs : null).getBytes(StandardCharsets.UTF_8));
                    stream.getFD().sync();
                }
                if (!temp.renameTo(new File(directory, "result.json"))) throw new IllegalStateException("result_write_failed");
                summary.putString("status", "completed");
                resultCode = Activity.RESULT_OK;
            }
        } catch (Exception e) {
            summary.putString("status", "error");
            summary.putString("reason", e instanceof DiagnosticTimeout ? "initialization_timeout" : "request_or_initialization_failed");
        } finally {
            if (recognizer != null) {
                try {
                    recognizer.stop();
                    if (singleListener != null) recognizer.removeCallback(singleListener);
                    if (multiListener != null) recognizer.removeMultiCallback(multiListener);
                    recognizer.setUtteranceTimingListener(null);
                } catch (Exception ignored) { }
            }
            finish(resultCode, summary);
            if ("nie.translator.rtranslator:diagnostic".equals(Application.getProcessName())) Process.killProcess(Process.myPid());
        }
    }

    private static SpeechDiagnosticProtocol.Result errorResult(SpeechDiagnosticProtocol.TestCase c, String error, String phase) {
        return new SpeechDiagnosticProtocol.Result(c, "error", null, null, null, null, null, null, null,
                null, null, phase, null, error);
    }

    private static final class DiagnosticTimeout extends Exception {}

    private static final class WaitInit {
        private final CountDownLatch done = new CountDownLatch(1);
        private volatile boolean failed;
        NeuralNetworkApi.InitListener listener() {
            return new NeuralNetworkApi.InitListener() {
                @Override public void onInitializationFinished() { done.countDown(); }
                @Override public void onError(int[] reasons, long value) { failed = true; done.countDown(); }
            };
        }
        void await() throws Exception {
            if (!done.await(INIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) throw new DiagnosticTimeout();
            if (failed) throw new IllegalStateException("initialization_failed");
        }
    }

    private static final class TimingSample {
        final String utteranceId;
        final long preprocessMs;
        final long encoderMs;
        final long decoderMs;
        TimingSample(String utteranceId, long preprocessMs, long encoderMs, long decoderMs) {
            this.utteranceId = utteranceId;
            this.preprocessMs = preprocessMs;
            this.encoderMs = encoderMs;
            this.decoderMs = decoderMs;
        }
    }

    private static final class RecognitionSample {
        final String text;
        final String language;
        final boolean failed;
        final String error;

        RecognitionSample(String text, String language) {
            this.text = text;
            this.language = language;
            this.failed = false;
            this.error = null;
        }

        private RecognitionSample(String error) {
            this.text = null;
            this.language = null;
            this.failed = true;
            this.error = error;
        }

        static RecognitionSample error(String error) { return new RecognitionSample(error); }
    }
}
