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
import nie.translator.rtranslator.diagnostics.experimental.ExperimentalOmnilingualCtcRecognizer;
import nie.translator.rtranslator.diagnostics.experimental.ExperimentalWhisperMediumRecognizer;
import nie.translator.rtranslator.voice_translation._walkie_talkie_mode._walkie_talkie.WalkieTalkieService;
import nie.translator.rtranslator.voice_translation.neural_networks.NeuralNetworkApi;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.Recognizer;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.RecognizerListener;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.RecognizerMultiListener;

/**
 * Runs only user-supplied, non-private WAV samples in a separate debug process.
 * Supports production Whisper Small (default), experimental Medium INT8, or Omnilingual CTC INT8
 * via asr_backend. Never loads more than one ASR backend at once.
 */
public final class SpeechDiagnosticInstrumentation extends Instrumentation {
    private static final long INIT_TIMEOUT_SECONDS = 180;
    private static final long CASE_TIMEOUT_SECONDS = 300;

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle summary = new Bundle();
        int resultCode = Activity.RESULT_CANCELED;
        Recognizer smallRecognizer = null;
        RecognizerListener singleListener = null;
        RecognizerMultiListener multiListener = null;
        ExperimentalWhisperMediumRecognizer mediumRecognizer = null;
        ExperimentalOmnilingualCtcRecognizer omnilingualRecognizer = null;
        String asrBackend = SpeechDiagnosticProtocol.BACKEND_PRODUCTION_SMALL;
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
                SpeechDiagnosticProtocol.Request parsed = SpeechDiagnosticProtocol.parseRequest(json);
                asrBackend = parsed.asrBackend;
                List<SpeechDiagnosticProtocol.TestCase> cases = parsed.cases;
                waitForIdleSync();
                Global global = (Global) getTargetContext().getApplicationContext();

                AtomicReference<TimingSample> timingRef = new AtomicReference<>();
                AtomicReference<RecognitionSample> recognitionRef = new AtomicReference<>();
                CountDownLatch[] doneHolder = new CountDownLatch[1];
                String initialError = null;
                long initializationMs;

                if (SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_MEDIUM.equals(asrBackend)) {
                    long initStart = SystemClock.elapsedRealtime();
                    try {
                        mediumRecognizer = new ExperimentalWhisperMediumRecognizer(getTargetContext());
                    } catch (Exception e) {
                        initialError = "initialization_failed";
                    }
                    initializationMs = SystemClock.elapsedRealtime() - initStart;
                } else if (SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_OMNILINGUAL.equals(asrBackend)) {
                    long initStart = SystemClock.elapsedRealtime();
                    try {
                        omnilingualRecognizer = new ExperimentalOmnilingualCtcRecognizer(getTargetContext());
                    } catch (Exception e) {
                        initialError = "initialization_failed";
                    }
                    initializationMs = SystemClock.elapsedRealtime() - initStart;
                } else {
                    WaitInit init = new WaitInit();
                    long initStart = SystemClock.elapsedRealtime();
                    global.initializeSpeechRecognizer(init.listener());
                    try { init.await(); }
                    catch (DiagnosticTimeout e) { initialError = "initialization_timeout"; }
                    catch (Exception e) { initialError = "initialization_failed"; }
                    initializationMs = SystemClock.elapsedRealtime() - initStart;
                    smallRecognizer = global.getSpeechRecognizer();
                    if (smallRecognizer != null && initialError == null) {
                        smallRecognizer.setUtteranceTimingListener((utteranceId, preprocessMs, encoderMs, decoderMs) ->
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
                        smallRecognizer.addCallback(singleListener);
                        smallRecognizer.addMultiCallback(multiListener);
                    } else if (initialError == null) {
                        initialError = "initialization_failed";
                    }
                }

                List<SpeechDiagnosticProtocol.Result> results = new ArrayList<>();
                boolean abort = false;
                boolean firstAttemptDone = false;
                boolean firstSuccessRecorded = false;
                for (SpeechDiagnosticProtocol.TestCase c : cases) {
                    if (initialError != null) {
                        results.add(errorResult(c, initialError, null, asrBackend));
                        continue;
                    }
                    if (abort) {
                        results.add(errorResult(c, "skipped_after_timeout", null, asrBackend));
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
                        long totalStart = SystemClock.elapsedRealtime();
                        if (omnilingualRecognizer != null) {
                            ExperimentalOmnilingualCtcRecognizer.Hypothesis hyp;
                            if ("auto".equals(c.mode)) {
                                hyp = omnilingualRecognizer.recognizeAuto(audio.samples, c.language1, c.language2);
                            } else {
                                hyp = omnilingualRecognizer.recognize(audio.samples, c.language);
                            }
                            long totalMs = SystemClock.elapsedRealtime() - totalStart;
                            firstAttemptDone = true;
                            SpeechErrorMetrics.Scores scores = SpeechErrorMetrics.score(
                                    c.referenceLanguage, c.referenceText, hyp.text);
                            String successPhase = successPhase(phase, firstSuccessRecorded);
                            if (!firstSuccessRecorded) firstSuccessRecorded = true;
                            // detected_language intentionally null — CTC has no language conditioning / LID.
                            results.add(new SpeechDiagnosticProtocol.Result(c, "success", hyp.language, hyp.text,
                                    audio.durationSeconds * 1000.0, hyp.timing.preprocessMs, hyp.timing.encoderMs,
                                    hyp.timing.decoderMs, totalMs, scores.wer, scores.cer, successPhase,
                                    hyp.timing.utteranceId, null, asrBackend));
                        } else if (mediumRecognizer != null) {
                            ExperimentalWhisperMediumRecognizer.Hypothesis hyp;
                            if ("auto".equals(c.mode)) {
                                hyp = mediumRecognizer.recognizeAuto(audio.samples, c.language1, c.language2);
                            } else {
                                hyp = mediumRecognizer.recognize(audio.samples, c.language);
                            }
                            long totalMs = SystemClock.elapsedRealtime() - totalStart;
                            firstAttemptDone = true;
                            SpeechErrorMetrics.Scores scores = SpeechErrorMetrics.score(
                                    c.referenceLanguage, c.referenceText, hyp.text);
                            String successPhase = successPhase(phase, firstSuccessRecorded);
                            if (!firstSuccessRecorded) firstSuccessRecorded = true;
                            results.add(new SpeechDiagnosticProtocol.Result(c, "success", hyp.language, hyp.text,
                                    audio.durationSeconds * 1000.0, hyp.timing.preprocessMs, hyp.timing.encoderMs,
                                    hyp.timing.decoderMs, totalMs, scores.wer, scores.cer, successPhase,
                                    hyp.timing.utteranceId, null, asrBackend));
                        } else {
                            timingRef.set(null);
                            recognitionRef.set(null);
                            CountDownLatch done = new CountDownLatch(1);
                            doneHolder[0] = done;
                            smallRecognizer.stop();
                            if ("auto".equals(c.mode)) {
                                smallRecognizer.recognize(audio.samples, WalkieTalkieService.SPEECH_BEAM_SIZE,
                                        c.language1, c.language2);
                            } else {
                                smallRecognizer.recognize(audio.samples, WalkieTalkieService.SPEECH_BEAM_SIZE, c.language);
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
                                        recognition == null ? "recognition_failed" : recognition.error, asrBackend));
                            } else {
                                SpeechErrorMetrics.Scores scores = SpeechErrorMetrics.score(
                                        c.referenceLanguage, c.referenceText, recognition.text);
                                String successPhase = successPhase(phase, firstSuccessRecorded);
                                if (!firstSuccessRecorded) firstSuccessRecorded = true;
                                results.add(new SpeechDiagnosticProtocol.Result(c, "success", recognition.language,
                                        recognition.text, audio.durationSeconds * 1000.0,
                                        timing == null ? null : timing.preprocessMs,
                                        timing == null ? null : timing.encoderMs,
                                        timing == null ? null : timing.decoderMs,
                                        totalMs, scores.wer, scores.cer, successPhase,
                                        timing == null ? null : timing.utteranceId, null, asrBackend));
                            }
                        }
                    } catch (DiagnosticTimeout e) {
                        abort = true;
                        firstAttemptDone = true;
                        if (smallRecognizer != null) smallRecognizer.stop();
                        results.add(errorResult(c, "timeout", phase, asrBackend));
                    } catch (IllegalArgumentException e) {
                        String reason = e.getMessage() == null ? "invalid_wav" : e.getMessage();
                        results.add(errorResult(c, reason, phase, asrBackend));
                    } catch (Exception e) {
                        firstAttemptDone = true;
                        results.add(errorResult(c, "recognition_failed", phase, asrBackend));
                    } finally {
                        doneHolder[0] = null;
                    }
                }

                File temp = new File(directory, "result.tmp");
                try (FileOutputStream stream = new FileOutputStream(temp)) {
                    stream.write(SpeechDiagnosticProtocol.encode(results,
                            initialError == null ? initializationMs : null, asrBackend)
                            .getBytes(StandardCharsets.UTF_8));
                    stream.getFD().sync();
                }
                if (!temp.renameTo(new File(directory, "result.json"))) throw new IllegalStateException("result_write_failed");
                summary.putString("status", "completed");
                summary.putString("asr_backend", asrBackend);
                resultCode = Activity.RESULT_OK;
            }
        } catch (Exception e) {
            summary.putString("status", "error");
            summary.putString("reason", e instanceof DiagnosticTimeout ? "initialization_timeout" : "request_or_initialization_failed");
        } finally {
            if (smallRecognizer != null) {
                try {
                    smallRecognizer.stop();
                    if (singleListener != null) smallRecognizer.removeCallback(singleListener);
                    if (multiListener != null) smallRecognizer.removeMultiCallback(multiListener);
                    smallRecognizer.setUtteranceTimingListener(null);
                } catch (Exception ignored) { }
            }
            if (mediumRecognizer != null) {
                try { mediumRecognizer.close(); } catch (Exception ignored) { }
            }
            if (omnilingualRecognizer != null) {
                try { omnilingualRecognizer.close(); } catch (Exception ignored) { }
            }
            finish(resultCode, summary);
            if ("nie.translator.rtranslator:diagnostic".equals(Application.getProcessName())) Process.killProcess(Process.myPid());
        }
    }

    private static String successPhase(String attemptPhase, boolean firstSuccessRecorded) {
        if (firstSuccessRecorded) return "warm";
        return "cold_first_attempt".equals(attemptPhase) ? "cold_first_success" : "warm_first_success";
    }

    private static SpeechDiagnosticProtocol.Result errorResult(SpeechDiagnosticProtocol.TestCase c, String error,
            String phase, String asrBackend) {
        return new SpeechDiagnosticProtocol.Result(c, "error", null, null, null, null, null, null, null,
                null, null, phase, null, error, asrBackend);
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
