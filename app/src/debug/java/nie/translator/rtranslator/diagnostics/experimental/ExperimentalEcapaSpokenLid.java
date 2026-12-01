package nie.translator.rtranslator.diagnostics.experimental;

import android.content.Context;
import android.os.SystemClock;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Debug-only SpeechBrain VoxLingua107 ECAPA-TDNN INT8 spoken LID (krut42 ONNX export).
 * Input: 16 kHz mono float PCM in roughly [-1, 1]. Output: 107-way log-softmax.
 */
public final class ExperimentalEcapaSpokenLid implements AutoCloseable {
    public static final String BACKEND_ID = "experimental_ecapa_lid";
    public static final String RELATIVE_DIR = "experimental-asr/ecapa-voxlingua107-int8";
    public static final String MODEL_NAME = "lid-ecapa-voxlingua107.int8.onnx";
    public static final String LABELS_NAME = "lid-labels.txt";
    public static final int EXPECTED_LABELS = 107;
    public static final int SAMPLE_RATE = 16000;
    /** A priori untuned: prefer ~10 s window (export notes). */
    public static final int MAX_SAMPLES = 10 * SAMPLE_RATE;
    public static final int MIN_SAMPLES = SAMPLE_RATE; // 1 s
    /**
     * Utterances shorter than this use Phase 8C.5 short-adaptive abstention
     * (thresholds frozen on calibration split only; not refit on final eval).
     */
    public static final int SHORT_ADAPTIVE_SAMPLES = 3 * SAMPLE_RATE;
    /**
     * A priori untuned log-prob margin within the selected pair (full utterances).
     * Not fit on the evaluation set.
     */
    public static final double PAIR_MARGIN_LOGP = 0.5;
    /**
     * A priori untuned: if unrestricted top language is outside the pair and its
     * probability exceeds the pair-best by this linear gap, abstain as out-of-pair
     * (full utterances).
     */
    public static final double OUT_OF_PAIR_PROB_GAP = 0.15;
    /** Short-adaptive: RMS below this → abstain as silence (cal-frozen). */
    public static final double SHORT_SILENCE_RMS = 0.003;
    /** Short-adaptive pair margin (cal-frozen; same numeric value as a priori). */
    public static final double SHORT_PAIR_MARGIN_LOGP = 0.5;
    /**
     * Short-adaptive: if open-set top is outside the pair, require at least this
     * pair log-prob margin before accepting (cal-frozen for zero cal wrongs).
     */
    public static final double SHORT_OUT_OF_PAIR_MARGIN_LOGP = 1.0;

    public static final class Decision {
        public final String predictedLanguage; // null if abstained
        public final String globalTopLanguage;
        public final double pairMarginLogp;
        public final double predictedProbability;
        public final double globalTopProbability;
        public final boolean abstained;
        /** null | pair_margin | out_of_pair | short_audio | silence */
        public final String abstainReason;
        public final long preprocessMs;
        public final long inferMs;
        public final Map<String, Double> pairLogps;
        public final boolean shortAdaptive;
        public final double inputRms;

        public Decision(String predictedLanguage, String globalTopLanguage, double pairMarginLogp,
                double predictedProbability, double globalTopProbability, boolean abstained,
                String abstainReason, long preprocessMs, long inferMs, Map<String, Double> pairLogps) {
            this(predictedLanguage, globalTopLanguage, pairMarginLogp, predictedProbability,
                    globalTopProbability, abstained, abstainReason, preprocessMs, inferMs, pairLogps,
                    false, 0.0);
        }

        public Decision(String predictedLanguage, String globalTopLanguage, double pairMarginLogp,
                double predictedProbability, double globalTopProbability, boolean abstained,
                String abstainReason, long preprocessMs, long inferMs, Map<String, Double> pairLogps,
                boolean shortAdaptive, double inputRms) {
            this.predictedLanguage = predictedLanguage;
            this.globalTopLanguage = globalTopLanguage;
            this.pairMarginLogp = pairMarginLogp;
            this.predictedProbability = predictedProbability;
            this.globalTopProbability = globalTopProbability;
            this.abstained = abstained;
            this.abstainReason = abstainReason;
            this.preprocessMs = preprocessMs;
            this.inferMs = inferMs;
            this.pairLogps = pairLogps;
            this.shortAdaptive = shortAdaptive;
            this.inputRms = inputRms;
        }
    }

    private final Object lock = new Object();
    private OrtEnvironment env;
    private OrtSession session;
    private final List<String> labels = new ArrayList<>();
    private final Map<String, Integer> labelIndex = new HashMap<>();
    private String inputName;
    private String outputName;
    private boolean closed;

    public ExperimentalEcapaSpokenLid(Context context) throws Exception {
        File dir = new File(context.getFilesDir(), RELATIVE_DIR);
        File model = new File(dir, MODEL_NAME);
        File labelsFile = new File(dir, LABELS_NAME);
        if (!model.isFile() || !labelsFile.isFile()) {
            throw new IllegalStateException("ecapa_lid_model_missing");
        }
        loadLabels(labelsFile);
        if (labels.size() != EXPECTED_LABELS) {
            throw new IllegalStateException("ecapa_lid_labels_invalid");
        }
        for (String need : new String[]{"fa", "fi", "en"}) {
            if (!labelIndex.containsKey(need)) throw new IllegalStateException("ecapa_lid_language_missing");
        }
        env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
        opts.setCPUArenaAllocator(false);
        opts.setMemoryPatternOptimization(false);
        opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT);
        session = env.createSession(model.getAbsolutePath(), opts);
        inputName = session.getInputNames().iterator().next();
        outputName = session.getOutputNames().iterator().next();
    }

    public Decision classifyPair(float[] pcm16kMono, String language1, String language2) throws Exception {
        synchronized (lock) {
            ensureOpen();
            if (language1 == null || language2 == null || language1.equals(language2)) {
                throw new IllegalArgumentException("invalid_languages");
            }
            if (!labelIndex.containsKey(language1) || !labelIndex.containsKey(language2)) {
                throw new IllegalArgumentException("invalid_languages");
            }
            long preStart = SystemClock.elapsedRealtime();
            float[] window = prepareWindow(pcm16kMono);
            boolean shortAudio = pcm16kMono == null || pcm16kMono.length < MIN_SAMPLES;
            boolean shortAdaptive = pcm16kMono != null && pcm16kMono.length < SHORT_ADAPTIVE_SAMPLES;
            double inputRms = rms(pcm16kMono);
            long preprocessMs = SystemClock.elapsedRealtime() - preStart;

            OnnxTensor input = OnnxTensor.createTensor(env, FloatBuffer.wrap(window),
                    new long[]{1, window.length});
            OrtSession.Result result = null;
            try {
                long inferStart = SystemClock.elapsedRealtime();
                Map<String, OnnxTensor> feeds = new LinkedHashMap<>();
                feeds.put(inputName, input);
                result = session.run(feeds);
                long inferMs = SystemClock.elapsedRealtime() - inferStart;
                OnnxTensor out = (OnnxTensor) result.get(0);
                float[] logp = readLogp(out);

                int globalTop = argmax(logp);
                double[] probs = softmax(logp);
                String globalLabel = labels.get(globalTop);
                double globalProb = probs[globalTop];

                int i1 = labelIndex.get(language1);
                int i2 = labelIndex.get(language2);
                Map<String, Double> pairLogps = new LinkedHashMap<>();
                pairLogps.put(language1, (double) logp[i1]);
                pairLogps.put(language2, (double) logp[i2]);
                boolean firstBetter = logp[i1] >= logp[i2];
                String pairBest = firstBetter ? language1 : language2;
                double margin = Math.abs(logp[i1] - logp[i2]);
                double pairBestProb = probs[labelIndex.get(pairBest)];
                boolean openOutsidePair = !globalLabel.equals(language1) && !globalLabel.equals(language2);

                if (shortAudio) {
                    return new Decision(null, globalLabel, margin, pairBestProb, globalProb, true,
                            "short_audio", preprocessMs, inferMs, pairLogps, shortAdaptive, inputRms);
                }
                if (shortAdaptive) {
                    if (inputRms < SHORT_SILENCE_RMS) {
                        return new Decision(null, globalLabel, margin, pairBestProb, globalProb, true,
                                "silence", preprocessMs, inferMs, pairLogps, true, inputRms);
                    }
                    if (openOutsidePair && margin < SHORT_OUT_OF_PAIR_MARGIN_LOGP) {
                        return new Decision(null, globalLabel, margin, pairBestProb, globalProb, true,
                                "out_of_pair", preprocessMs, inferMs, pairLogps, true, inputRms);
                    }
                    if (margin < SHORT_PAIR_MARGIN_LOGP) {
                        return new Decision(null, globalLabel, margin, pairBestProb, globalProb, true,
                                "pair_margin", preprocessMs, inferMs, pairLogps, true, inputRms);
                    }
                    return new Decision(pairBest, globalLabel, margin, pairBestProb, globalProb, false,
                            null, preprocessMs, inferMs, pairLogps, true, inputRms);
                }
                if (openOutsidePair && (globalProb - pairBestProb) > OUT_OF_PAIR_PROB_GAP) {
                    return new Decision(null, globalLabel, margin, pairBestProb, globalProb, true,
                            "out_of_pair", preprocessMs, inferMs, pairLogps, false, inputRms);
                }
                if (margin < PAIR_MARGIN_LOGP) {
                    return new Decision(null, globalLabel, margin, pairBestProb, globalProb, true,
                            "pair_margin", preprocessMs, inferMs, pairLogps, false, inputRms);
                }
                return new Decision(pairBest, globalLabel, margin, pairBestProb, globalProb, false,
                        null, preprocessMs, inferMs, pairLogps, false, inputRms);
            } finally {
                if (result != null) try { result.close(); } catch (Exception ignored) { }
                try { input.close(); } catch (Exception ignored) { }
            }
        }
    }

    /** Unrestricted top-1 among 107 languages (for diagnostics / out-of-pair analysis). */
    public Decision classifyOpen(float[] pcm16kMono) throws Exception {
        // Reuse pair API with fa/en as dummy pair but report open-set via global fields;
        // prefer dedicated path:
        synchronized (lock) {
            ensureOpen();
            long preStart = SystemClock.elapsedRealtime();
            float[] window = prepareWindow(pcm16kMono);
            boolean shortAudio = pcm16kMono == null || pcm16kMono.length < MIN_SAMPLES;
            long preprocessMs = SystemClock.elapsedRealtime() - preStart;
            OnnxTensor input = OnnxTensor.createTensor(env, FloatBuffer.wrap(window),
                    new long[]{1, window.length});
            OrtSession.Result result = null;
            try {
                long inferStart = SystemClock.elapsedRealtime();
                Map<String, OnnxTensor> feeds = new LinkedHashMap<>();
                feeds.put(inputName, input);
                result = session.run(feeds);
                long inferMs = SystemClock.elapsedRealtime() - inferStart;
                float[] logp = readLogp((OnnxTensor) result.get(0));
                double[] probs = softmax(logp);
                int top = argmax(logp);
                String label = labels.get(top);
                Map<String, Double> empty = new LinkedHashMap<>();
                if (shortAudio) {
                    return new Decision(null, label, 0, probs[top], probs[top], true, "short_audio",
                            preprocessMs, inferMs, empty);
                }
                return new Decision(label, label, 0, probs[top], probs[top], false, null,
                        preprocessMs, inferMs, empty);
            } finally {
                if (result != null) try { result.close(); } catch (Exception ignored) { }
                try { input.close(); } catch (Exception ignored) { }
            }
        }
    }

    private static float[] prepareWindow(float[] pcm) {
        if (pcm == null || pcm.length == 0) {
            return new float[MIN_SAMPLES];
        }
        int n = Math.min(pcm.length, MAX_SAMPLES);
        if (n >= MIN_SAMPLES) {
            float[] out = new float[n];
            System.arraycopy(pcm, 0, out, 0, n);
            return out;
        }
        float[] padded = new float[MIN_SAMPLES];
        System.arraycopy(pcm, 0, padded, 0, n);
        return padded;
    }

    static double rms(float[] pcm) {
        if (pcm == null || pcm.length == 0) return 0.0;
        double sum = 0.0;
        for (float v : pcm) sum += (double) v * (double) v;
        return Math.sqrt(sum / pcm.length);
    }

    private float[] readLogp(OnnxTensor tensor) throws Exception {
        long[] shape = tensor.getInfo().getShape();
        if (shape.length != 2 || shape[0] != 1 || shape[1] != EXPECTED_LABELS) {
            throw new IllegalStateException("ecapa_lid_output_shape");
        }
        FloatBuffer buf = tensor.getFloatBuffer();
        buf.rewind();
        float[] logp = new float[EXPECTED_LABELS];
        buf.get(logp);
        return logp;
    }

    private static int argmax(float[] values) {
        int best = 0;
        float bestVal = values[0];
        for (int i = 1; i < values.length; i++) {
            if (values[i] > bestVal) {
                bestVal = values[i];
                best = i;
            }
        }
        return best;
    }

    private static double[] softmax(float[] logp) {
        // outputs are already log-softmax; convert carefully
        double max = logp[0];
        for (float v : logp) if (v > max) max = v;
        double[] p = new double[logp.length];
        double sum = 0;
        for (int i = 0; i < logp.length; i++) {
            p[i] = Math.exp(logp[i] - max);
            sum += p[i];
        }
        for (int i = 0; i < p.length; i++) p[i] /= sum;
        return p;
    }

    private void loadLabels(File file) throws Exception {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            int idx = 0;
            while ((line = reader.readLine()) != null) {
                line = line.trim().toLowerCase(Locale.ROOT);
                if (line.isEmpty()) continue;
                // formats: "fa" or "fa: Persian"
                String code = line.contains(":") ? line.substring(0, line.indexOf(':')).trim() : line;
                labels.add(code);
                labelIndex.put(code, idx++);
            }
        }
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("recognizer_closed");
    }

    @Override public void close() {
        synchronized (lock) {
            closed = true;
            if (session != null) {
                try { session.close(); } catch (Exception ignored) { }
                session = null;
            }
        }
    }
}
