package nie.translator.rtranslator.diagnostics;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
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
import nie.translator.rtranslator.diagnostics.experimental.ExperimentalEcapaSpokenLid;
import nie.translator.rtranslator.diagnostics.experimental.ExperimentalOmnilingualCtcRecognizer;
import nie.translator.rtranslator.diagnostics.experimental.ExperimentalWhisperMediumRecognizer;
import nie.translator.rtranslator.diagnostics.experimental.ExperimentalWhisperTinySpokenLid;
import nie.translator.rtranslator.diagnostics.experimental.HybridRoutingPolicy;
import nie.translator.rtranslator.voice_translation._walkie_talkie_mode._walkie_talkie.WalkieTalkieService;
import nie.translator.rtranslator.voice_translation.neural_networks.NeuralNetworkApi;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.Recognizer;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.RecognizerListener;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.RecognizerMultiListener;

/**
 * Debug WAV diagnostics. Hybrid backends keep Whisper Small loaded and lazy-cache Omnilingual.
 * Medium is never co-loaded with hybrid. Production WalkieTalkie path is untouched.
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
        ExperimentalEcapaSpokenLid ecapaLid = null;
        ExperimentalWhisperTinySpokenLid tinyLid = null;
        boolean closeOmniInFinally = false;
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
                boolean hybridMode = SpeechDiagnosticProtocol.isHybridBackend(asrBackend);
                boolean ecapaLidOnly = SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_ECAPA_LID.equals(asrBackend);
                boolean tinyLidOnly = SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_WHISPER_TINY_LID.equals(asrBackend);
                boolean hybridEcapa = SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA.equals(asrBackend);
                boolean hybridEcapaTiny = SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA_TINY.equals(asrBackend);
                ExperimentalOmnilingualCtcRecognizer[] omniSlot = new ExperimentalOmnilingualCtcRecognizer[1];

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
                        closeOmniInFinally = true;
                    } catch (Exception e) {
                        initialError = "initialization_failed";
                    }
                    initializationMs = SystemClock.elapsedRealtime() - initStart;
                } else if (ecapaLidOnly) {
                    long initStart = SystemClock.elapsedRealtime();
                    try {
                        ecapaLid = new ExperimentalEcapaSpokenLid(getTargetContext());
                    } catch (Exception e) {
                        initialError = "initialization_failed";
                    }
                    initializationMs = SystemClock.elapsedRealtime() - initStart;
                } else if (tinyLidOnly) {
                    long initStart = SystemClock.elapsedRealtime();
                    try {
                        tinyLid = new ExperimentalWhisperTinySpokenLid(getTargetContext());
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
                    if ((hybridEcapa || hybridEcapaTiny) && initialError == null) {
                        try {
                            ecapaLid = new ExperimentalEcapaSpokenLid(getTargetContext());
                        } catch (Exception e) {
                            initialError = "initialization_failed";
                        }
                    }
                    if (hybridEcapaTiny && initialError == null) {
                        try {
                            tinyLid = new ExperimentalWhisperTinySpokenLid(getTargetContext());
                        } catch (Exception e) {
                            initialError = "initialization_failed";
                        }
                    }
                    smallRecognizer = global.getSpeechRecognizer();
                    if (smallRecognizer != null && initialError == null) {
                        smallRecognizer.setUtteranceTimingListener((utteranceId, preprocessMs, encoderMs, decoderMs) ->
                                timingRef.set(new TimingSample(utteranceId, preprocessMs, encoderMs, decoderMs)));
                        singleListener = new RecognizerListener() {
                            @Override public void onSpeechRecognizedResult(String text, String languageCode,
                                    double confidenceScore, boolean isFinal) {
                                if (!isFinal) return;
                                recognitionRef.set(new RecognitionSample(text, languageCode, confidenceScore));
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
                                        preferFirst ? languageCode1 : languageCode2,
                                        preferFirst ? confidenceScore1 : confidenceScore2,
                                        languageCode1, confidenceScore1, languageCode2, confidenceScore2));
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

                        if (ecapaLidOnly) {
                            ExperimentalEcapaSpokenLid.Decision lid =
                                    "auto".equals(c.mode)
                                            ? ecapaLid.classifyPair(audio.samples, c.language1, c.language2)
                                            : ecapaLid.classifyOpen(audio.samples);
                            long totalMs = SystemClock.elapsedRealtime() - totalStart;
                            firstAttemptDone = true;
                            String successPhase = successPhase(phase, firstSuccessRecorded);
                            if (!firstSuccessRecorded) firstSuccessRecorded = true;
                            results.add(new SpeechDiagnosticProtocol.Result(c, "success",
                                    lid.predictedLanguage, null, audio.durationSeconds * 1000.0,
                                    lid.preprocessMs, lid.inferMs, 0L, totalMs,
                                    null, null, successPhase, null, null, asrBackend,
                                    null, HybridRoutingPolicy.LID_ECAPA, totalMs, lid.abstainReason,
                                    null, lid.pairMarginLogp, lid.predictedProbability, lid.globalTopLanguage,
                                    lid.abstained));
                        } else if (tinyLidOnly) {
                            ExperimentalWhisperTinySpokenLid.Decision lid =
                                    "auto".equals(c.mode)
                                            ? tinyLid.classifyPair(audio.samples, c.language1, c.language2)
                                            : tinyLid.classifyOpen(audio.samples);
                            long totalMs = SystemClock.elapsedRealtime() - totalStart;
                            firstAttemptDone = true;
                            String successPhase = successPhase(phase, firstSuccessRecorded);
                            if (!firstSuccessRecorded) firstSuccessRecorded = true;
                            long decoderMs = lid.decoderMs;
                            results.add(new SpeechDiagnosticProtocol.Result(c, "success",
                                    lid.predictedLanguage, null, audio.durationSeconds * 1000.0,
                                    lid.preprocessMs, lid.encoderMs, decoderMs, totalMs,
                                    null, null, successPhase, null, null, asrBackend,
                                    null, HybridRoutingPolicy.LID_WHISPER_TINY, totalMs, lid.abstainReason,
                                    null, lid.pairMarginLogit, lid.predictedProbability, lid.globalTopLanguage,
                                    lid.abstained));
                        } else if (hybridMode) {
                            HybridCaseOutcome outcome = runHybrid(c, audio, asrBackend, smallRecognizer,
                                    timingRef, recognitionRef, doneHolder, getTargetContext(), omniSlot,
                                    ecapaLid, tinyLid);
                            if (omniSlot[0] != null) {
                                omnilingualRecognizer = omniSlot[0];
                                closeOmniInFinally = true;
                            }
                            long totalMs = SystemClock.elapsedRealtime() - totalStart;
                            firstAttemptDone = true;
                            if (outcome.error != null) {
                                results.add(new SpeechDiagnosticProtocol.Result(c, "error", outcome.detectedLanguage,
                                        outcome.text, audio.durationSeconds * 1000.0,
                                        outcome.preprocessMs, outcome.encoderMs, outcome.decoderMs, totalMs,
                                        null, null, phase, outcome.utteranceId, outcome.error, asrBackend,
                                        outcome.routedEngine, outcome.lidMethod, outcome.lidMs,
                                        outcome.routingFallback, outcome.engineSwitchMs, outcome.confidenceMargin,
                                        outcome.lidConfidence, outcome.lidGlobalTop, outcome.lidAbstained));
                            } else {
                                SpeechErrorMetrics.Scores scores = SpeechErrorMetrics.score(
                                        c.referenceLanguage, c.referenceText, outcome.text);
                                String successPhase = successPhase(phase, firstSuccessRecorded);
                                if (!firstSuccessRecorded) firstSuccessRecorded = true;
                                results.add(new SpeechDiagnosticProtocol.Result(c, "success", outcome.detectedLanguage,
                                        outcome.text, audio.durationSeconds * 1000.0,
                                        outcome.preprocessMs, outcome.encoderMs, outcome.decoderMs, totalMs,
                                        scores.wer, scores.cer, successPhase, outcome.utteranceId, null, asrBackend,
                                        outcome.routedEngine, outcome.lidMethod, outcome.lidMs,
                                        outcome.routingFallback, outcome.engineSwitchMs, outcome.confidenceMargin,
                                        outcome.lidConfidence, outcome.lidGlobalTop, outcome.lidAbstained));
                            }
                        } else if (SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_OMNILINGUAL.equals(asrBackend)
                                && omnilingualRecognizer != null) {
                            ExperimentalOmnilingualCtcRecognizer.Hypothesis hyp =
                                    "auto".equals(c.mode)
                                            ? omnilingualRecognizer.recognizeAuto(audio.samples, c.language1, c.language2)
                                            : omnilingualRecognizer.recognize(audio.samples, c.language);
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
                        } else if (mediumRecognizer != null) {
                            ExperimentalWhisperMediumRecognizer.Hypothesis hyp =
                                    "auto".equals(c.mode)
                                            ? mediumRecognizer.recognizeAuto(audio.samples, c.language1, c.language2)
                                            : mediumRecognizer.recognize(audio.samples, c.language);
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
                            RecognitionSample recognition = runSmall(smallRecognizer, audio.samples,
                                    "auto".equals(c.mode), c.language, c.language1, c.language2,
                                    timingRef, recognitionRef, doneHolder);
                            TimingSample timing = timingRef.get();
                            long totalMs = SystemClock.elapsedRealtime() - totalStart;
                            firstAttemptDone = true;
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
            if (closeOmniInFinally && omnilingualRecognizer != null) {
                try { omnilingualRecognizer.close(); } catch (Exception ignored) { }
            }
            if (ecapaLid != null) {
                try { ecapaLid.close(); } catch (Exception ignored) { }
            }
            if (tinyLid != null) {
                try { tinyLid.close(); } catch (Exception ignored) { }
            }
            finish(resultCode, summary);
            if ("nie.translator.rtranslator:diagnostic".equals(Application.getProcessName())) Process.killProcess(Process.myPid());
        }
    }

    private static HybridCaseOutcome runHybrid(SpeechDiagnosticProtocol.TestCase c, WavPcmReader.Audio audio,
            String asrBackend, Recognizer smallRecognizer,
            AtomicReference<TimingSample> timingRef, AtomicReference<RecognitionSample> recognitionRef,
            CountDownLatch[] doneHolder, Context context,
            ExperimentalOmnilingualCtcRecognizer[] omniSlot,
            ExperimentalEcapaSpokenLid ecapaLid,
            ExperimentalWhisperTinySpokenLid tinyLid) throws Exception {

        String detected;
        String lidMethod;
        Long lidMs = null;
        Double margin = null;
        Double lidConfidence = null;
        String lidGlobalTop = null;
        Boolean lidAbstained = null;
        String lidRoutingFallback = null;
        RecognitionSample dualSample = null;
        TimingSample dualTiming = null;

        if (SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_HYBRID_MANUAL.equals(asrBackend)) {
            detected = c.language;
            lidMethod = HybridRoutingPolicy.LID_MANUAL;
        } else if (SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA_TINY.equals(asrBackend)) {
            lidMethod = HybridRoutingPolicy.LID_ECAPA_TINY_CASCADE;
            long lidStart = SystemClock.elapsedRealtime();
            ExperimentalEcapaSpokenLid.Decision ecapa;
            try {
                ecapa = ecapaLid.classifyPair(audio.samples, c.language1, c.language2);
            } catch (Exception e) {
                HybridCaseOutcome fb = runSmallEngine(c.language1, lidMethod,
                        SystemClock.elapsedRealtime() - lidStart, null,
                        HybridRoutingPolicy.FALLBACK_LID_ERROR_SMALL, null,
                        smallRecognizer, audio, timingRef, recognitionRef, doneHolder);
                fb.lidAbstained = true;
                return fb;
            }
            lidGlobalTop = ecapa.globalTopLanguage;
            lidConfidence = ecapa.predictedProbability;
            margin = ecapa.pairMarginLogp;
            if (!ecapa.abstained && ecapa.predictedLanguage != null) {
                detected = ecapa.predictedLanguage;
                lidAbstained = false;
                lidMethod = HybridRoutingPolicy.LID_ECAPA;
                lidMs = SystemClock.elapsedRealtime() - lidStart;
            } else {
                ExperimentalWhisperTinySpokenLid.Decision tiny;
                try {
                    tiny = tinyLid.classifyPair(audio.samples, c.language1, c.language2);
                } catch (Exception e) {
                    HybridCaseOutcome fb = runSmallEngine(
                            HybridRoutingPolicy.prefersOmnilingual(c.language1) ? c.language2 : c.language1,
                            HybridRoutingPolicy.LID_ECAPA_TINY_CASCADE,
                            SystemClock.elapsedRealtime() - lidStart, margin,
                            HybridRoutingPolicy.FALLBACK_LID_ERROR_SMALL, null,
                            smallRecognizer, audio, timingRef, recognitionRef, doneHolder);
                    fb.lidConfidence = lidConfidence;
                    fb.lidGlobalTop = lidGlobalTop;
                    fb.lidAbstained = true;
                    return fb;
                }
                lidMs = SystemClock.elapsedRealtime() - lidStart;
                lidGlobalTop = tiny.globalTopLanguage != null ? tiny.globalTopLanguage : lidGlobalTop;
                lidConfidence = tiny.predictedProbability;
                margin = tiny.pairMarginLogit;
                if (tiny.abstained || tiny.predictedLanguage == null) {
                    String safeLang = HybridRoutingPolicy.prefersOmnilingual(c.language1) ? c.language2 : c.language1;
                    HybridCaseOutcome fb = runSmallEngine(safeLang, HybridRoutingPolicy.LID_ECAPA_TINY_CASCADE,
                            lidMs, margin, HybridRoutingPolicy.FALLBACK_LID_ABSTAIN_TINY, null,
                            smallRecognizer, audio, timingRef, recognitionRef, doneHolder);
                    fb.lidConfidence = lidConfidence;
                    fb.lidGlobalTop = lidGlobalTop;
                    fb.lidAbstained = true;
                    fb.detectedLanguage = null;
                    return fb;
                }
                detected = tiny.predictedLanguage;
                lidAbstained = true; // ECAPA abstained; Tiny decided
                lidMethod = HybridRoutingPolicy.LID_ECAPA_TINY_CASCADE;
                lidRoutingFallback = HybridRoutingPolicy.FALLBACK_ECAPA_ABSTAIN_TINY_DECIDE;
            }
        } else if (SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA.equals(asrBackend)) {
            lidMethod = HybridRoutingPolicy.LID_ECAPA;
            long lidStart = SystemClock.elapsedRealtime();
            ExperimentalEcapaSpokenLid.Decision lid;
            try {
                lid = ecapaLid.classifyPair(audio.samples, c.language1, c.language2);
            } catch (Exception e) {
                HybridCaseOutcome fb = runSmallEngine("en".equals(c.language1) || "en".equals(c.language2)
                                ? ("en".equals(c.language1) ? c.language1 : c.language2)
                                : c.language1,
                        lidMethod, SystemClock.elapsedRealtime() - lidStart, null,
                        HybridRoutingPolicy.FALLBACK_LID_ERROR_SMALL, null,
                        smallRecognizer, audio, timingRef, recognitionRef, doneHolder);
                fb.lidAbstained = true;
                return fb;
            }
            lidMs = SystemClock.elapsedRealtime() - lidStart;
            margin = lid.pairMarginLogp;
            lidConfidence = lid.predictedProbability;
            lidGlobalTop = lid.globalTopLanguage;
            lidAbstained = lid.abstained;
            if (lid.abstained || lid.predictedLanguage == null) {
                // Phase 8C.5: ECAPA abstain → Whisper dual LID for coverage (still experimental).
                long dualStart = SystemClock.elapsedRealtime();
                dualSample = runSmall(smallRecognizer, audio.samples, true, null, c.language1, c.language2,
                        timingRef, recognitionRef, doneHolder);
                long dualMs = SystemClock.elapsedRealtime() - dualStart;
                lidMs = lidMs + dualMs;
                dualTiming = timingRef.get();
                if (dualSample == null || dualSample.failed) {
                    String safeLang = HybridRoutingPolicy.prefersOmnilingual(c.language1) ? c.language2 : c.language1;
                    HybridCaseOutcome fb = runSmallEngine(safeLang, HybridRoutingPolicy.LID_ECAPA_WHISPER_FALLBACK,
                            lidMs, margin, HybridRoutingPolicy.FALLBACK_LID_ABSTAIN_SMALL, null,
                            smallRecognizer, audio, timingRef, recognitionRef, doneHolder);
                    fb.lidConfidence = lidConfidence;
                    fb.lidGlobalTop = lidGlobalTop;
                    fb.lidAbstained = true;
                    fb.detectedLanguage = null;
                    return fb;
                }
                detected = HybridRoutingPolicy.pickDualLanguage(
                        dualSample.language1, dualSample.confidence1, dualSample.language2, dualSample.confidence2);
                margin = Math.abs(dualSample.confidence1 - dualSample.confidence2);
                lidMethod = HybridRoutingPolicy.LID_ECAPA_WHISPER_FALLBACK;
                lidRoutingFallback = HybridRoutingPolicy.FALLBACK_LID_ABSTAIN_WHISPER_DUAL;
                // Continue into FA→Omni / else Small routing below; reuse dual text for non-FA.
                if (!HybridRoutingPolicy.prefersOmnilingual(detected)) {
                    HybridCaseOutcome out = new HybridCaseOutcome();
                    out.detectedLanguage = detected;
                    out.lidMethod = lidMethod;
                    out.lidMs = lidMs;
                    out.routedEngine = HybridRoutingPolicy.ENGINE_SMALL;
                    out.confidenceMargin = margin;
                    out.routingFallback = lidRoutingFallback;
                    out.text = dualSample.text;
                    out.utteranceId = dualTiming == null ? null : dualTiming.utteranceId;
                    out.preprocessMs = dualTiming == null ? null : dualTiming.preprocessMs;
                    out.encoderMs = dualTiming == null ? null : dualTiming.encoderMs;
                    out.decoderMs = dualTiming == null ? null : dualTiming.decoderMs;
                    out.lidConfidence = lidConfidence;
                    out.lidGlobalTop = lidGlobalTop;
                    out.lidAbstained = true;
                    return out;
                }
                // Persian via Whisper dual: still route to Omnilingual below.
            } else {
                detected = lid.predictedLanguage;
            }
        } else {
            long lidStart = SystemClock.elapsedRealtime();
            dualSample = runSmall(smallRecognizer, audio.samples, true, null, c.language1, c.language2,
                    timingRef, recognitionRef, doneHolder);
            lidMs = SystemClock.elapsedRealtime() - lidStart;
            dualTiming = timingRef.get();
            if (dualSample == null || dualSample.failed) {
                HybridCaseOutcome err = new HybridCaseOutcome();
                err.error = dualSample == null ? "recognition_failed" : dualSample.error;
                err.lidMethod = HybridRoutingPolicy.LID_WHISPER_DUAL;
                err.lidMs = lidMs;
                return err;
            }
            detected = HybridRoutingPolicy.pickDualLanguage(
                    dualSample.language1, dualSample.confidence1, dualSample.language2, dualSample.confidence2);
            margin = Math.abs(dualSample.confidence1 - dualSample.confidence2);
            lidMethod = HybridRoutingPolicy.LID_WHISPER_DUAL;
        }

        if (!HybridRoutingPolicy.prefersOmnilingual(detected)) {
            if (SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_HYBRID_AUTO.equals(asrBackend) && dualSample != null) {
                HybridCaseOutcome out = new HybridCaseOutcome();
                out.detectedLanguage = detected;
                out.lidMethod = lidMethod;
                out.lidMs = lidMs;
                out.routedEngine = HybridRoutingPolicy.ENGINE_SMALL;
                out.confidenceMargin = margin;
                out.text = dualSample.text;
                out.utteranceId = dualTiming == null ? null : dualTiming.utteranceId;
                out.preprocessMs = dualTiming == null ? null : dualTiming.preprocessMs;
                out.encoderMs = dualTiming == null ? null : dualTiming.encoderMs;
                out.decoderMs = dualTiming == null ? null : dualTiming.decoderMs;
                return out;
            }
            HybridCaseOutcome out = runSmallEngine(detected, lidMethod, lidMs, margin, null, null,
                    smallRecognizer, audio, timingRef, recognitionRef, doneHolder);
            out.lidConfidence = lidConfidence;
            out.lidGlobalTop = lidGlobalTop;
            out.lidAbstained = lidAbstained;
            return out;
        }

        Long switchMs = null;
        if (omniSlot[0] == null) {
            long sw = SystemClock.elapsedRealtime();
            try {
                omniSlot[0] = new ExperimentalOmnilingualCtcRecognizer(context);
            } catch (Exception e) {
                HybridCaseOutcome fb = runSmallEngine(detected, lidMethod, lidMs, margin,
                        HybridRoutingPolicy.FALLBACK_OMNI_MISSING, null,
                        smallRecognizer, audio, timingRef, recognitionRef, doneHolder);
                fb.lidConfidence = lidConfidence;
                fb.lidGlobalTop = lidGlobalTop;
                fb.lidAbstained = lidAbstained;
                return fb;
            }
            switchMs = SystemClock.elapsedRealtime() - sw;
        }

        try {
            ExperimentalOmnilingualCtcRecognizer.Hypothesis hyp =
                    omniSlot[0].recognize(audio.samples, "fa");
            String fallback = null;
            if (HybridRoutingPolicy.isBlankTranscript(hyp.text)) {
                fallback = HybridRoutingPolicy.FALLBACK_OMNI_EMPTY;
            } else if (HybridRoutingPolicy.unexpectedPersianOmniTranscript(hyp.text)) {
                fallback = HybridRoutingPolicy.FALLBACK_OMNI_UNEXPECTED_SCRIPT;
            }
            if (fallback != null) {
                HybridCaseOutcome fb = runSmallEngine(detected, lidMethod, lidMs, margin, fallback, switchMs,
                        smallRecognizer, audio, timingRef, recognitionRef, doneHolder);
                fb.lidConfidence = lidConfidence;
                fb.lidGlobalTop = lidGlobalTop;
                fb.lidAbstained = lidAbstained;
                return fb;
            }
            HybridCaseOutcome out = new HybridCaseOutcome();
            out.detectedLanguage = detected;
            out.lidMethod = lidMethod;
            out.lidMs = lidMs;
            out.routedEngine = HybridRoutingPolicy.ENGINE_OMNI;
            out.engineSwitchMs = switchMs;
            out.confidenceMargin = margin;
            out.routingFallback = lidRoutingFallback;
            out.lidConfidence = lidConfidence;
            out.lidGlobalTop = lidGlobalTop;
            out.lidAbstained = lidAbstained;
            out.text = hyp.text;
            out.utteranceId = hyp.timing.utteranceId;
            out.preprocessMs = hyp.timing.preprocessMs;
            out.encoderMs = hyp.timing.encoderMs;
            out.decoderMs = hyp.timing.decoderMs;
            return out;
        } catch (Exception e) {
            HybridCaseOutcome fb = runSmallEngine(detected, lidMethod, lidMs, margin,
                    HybridRoutingPolicy.FALLBACK_OMNI_ERROR, switchMs,
                    smallRecognizer, audio, timingRef, recognitionRef, doneHolder);
            fb.lidConfidence = lidConfidence;
            fb.lidGlobalTop = lidGlobalTop;
            fb.lidAbstained = lidAbstained;
            return fb;
        }
    }

    private static HybridCaseOutcome runSmallEngine(String detected, String lidMethod, Long lidMs,
            Double margin, String fallback, Long switchMs, Recognizer smallRecognizer, WavPcmReader.Audio audio,
            AtomicReference<TimingSample> timingRef, AtomicReference<RecognitionSample> recognitionRef,
            CountDownLatch[] doneHolder) throws Exception {
        RecognitionSample recognition = runSmall(smallRecognizer, audio.samples, false, detected, null, null,
                timingRef, recognitionRef, doneHolder);
        TimingSample timing = timingRef.get();
        HybridCaseOutcome out = new HybridCaseOutcome();
        out.detectedLanguage = detected;
        out.lidMethod = lidMethod;
        out.lidMs = lidMs;
        out.routedEngine = HybridRoutingPolicy.ENGINE_SMALL;
        out.routingFallback = fallback;
        out.engineSwitchMs = switchMs;
        out.confidenceMargin = margin;
        if (recognition == null || recognition.failed) {
            out.error = recognition == null ? "recognition_failed" : recognition.error;
        } else {
            out.text = recognition.text;
            out.utteranceId = timing == null ? null : timing.utteranceId;
            out.preprocessMs = timing == null ? null : timing.preprocessMs;
            out.encoderMs = timing == null ? null : timing.encoderMs;
            out.decoderMs = timing == null ? null : timing.decoderMs;
        }
        return out;
    }

    private static RecognitionSample runSmall(Recognizer smallRecognizer, float[] samples, boolean auto,
            String language, String language1, String language2,
            AtomicReference<TimingSample> timingRef, AtomicReference<RecognitionSample> recognitionRef,
            CountDownLatch[] doneHolder) throws Exception {
        timingRef.set(null);
        recognitionRef.set(null);
        CountDownLatch done = new CountDownLatch(1);
        doneHolder[0] = done;
        smallRecognizer.stop();
        if (auto) {
            smallRecognizer.recognize(samples, WalkieTalkieService.SPEECH_BEAM_SIZE, language1, language2);
        } else {
            smallRecognizer.recognize(samples, WalkieTalkieService.SPEECH_BEAM_SIZE, language);
        }
        if (!done.await(CASE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) throw new DiagnosticTimeout();
        return recognitionRef.get();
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
        final double confidence;
        final String language1;
        final double confidence1;
        final String language2;
        final double confidence2;
        final boolean failed;
        final String error;

        RecognitionSample(String text, String language, double confidence) {
            this(text, language, confidence, language, confidence, null, Double.NEGATIVE_INFINITY);
        }

        RecognitionSample(String text, String language, double confidence,
                String language1, double confidence1, String language2, double confidence2) {
            this.text = text;
            this.language = language;
            this.confidence = confidence;
            this.language1 = language1;
            this.confidence1 = confidence1;
            this.language2 = language2;
            this.confidence2 = confidence2;
            this.failed = false;
            this.error = null;
        }

        private RecognitionSample(String error) {
            this.text = null;
            this.language = null;
            this.confidence = Double.NEGATIVE_INFINITY;
            this.language1 = null;
            this.confidence1 = Double.NEGATIVE_INFINITY;
            this.language2 = null;
            this.confidence2 = Double.NEGATIVE_INFINITY;
            this.failed = true;
            this.error = error;
        }

        static RecognitionSample error(String error) { return new RecognitionSample(error); }
    }

    private static final class HybridCaseOutcome {
        String text;
        String detectedLanguage;
        String routedEngine;
        String lidMethod;
        Long lidMs;
        String routingFallback;
        Long engineSwitchMs;
        Double confidenceMargin;
        Double lidConfidence;
        String lidGlobalTop;
        Boolean lidAbstained;
        Long preprocessMs;
        Long encoderMs;
        Long decoderMs;
        String utteranceId;
        String error;
    }
}
