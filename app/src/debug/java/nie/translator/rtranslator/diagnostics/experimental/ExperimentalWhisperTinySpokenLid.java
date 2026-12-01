package nie.translator.rtranslator.diagnostics.experimental;

import android.content.Context;
import android.os.SystemClock;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.extensions.OrtxPackage;
import java.io.File;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Debug-only Whisper Tiny multilingual spoken LID (sherpa-onnx INT8 export).
 * Language-token inference only: encoder + one decoder step after SOT; no transcription.
 * Uses existing ORT + production Whisper_initializer mel frontend. No sherpa JNI.
 */
public final class ExperimentalWhisperTinySpokenLid implements AutoCloseable {
    public static final String BACKEND_ID = "experimental_whisper_tiny_lid";
    public static final String RELATIVE_DIR = "experimental-asr/whisper-tiny-lid-int8";
    public static final String ENCODER_NAME = "tiny-encoder.int8.onnx";
    public static final String DECODER_NAME = "tiny-decoder.int8.onnx";
    /**
     * A priori untuned: if top-2 language-token logit margin within the pair is below this,
     * abstain. Not fit on the evaluation set.
     */
    public static final double PAIR_MARGIN_LOGIT = 0.15;

    public static final class Decision {
        public final String predictedLanguage;
        public final String globalTopLanguage;
        public final double pairMarginLogit;
        public final double predictedProbability;
        public final double globalTopProbability;
        public final boolean abstained;
        public final String abstainReason; // null | pair_margin | short_audio | missing_language
        public final long preprocessMs;
        public final long encoderMs;
        public final long decoderMs;
        public final Map<String, Double> pairLogits;

        public Decision(String predictedLanguage, String globalTopLanguage, double pairMarginLogit,
                double predictedProbability, double globalTopProbability, boolean abstained,
                String abstainReason, long preprocessMs, long encoderMs, long decoderMs,
                Map<String, Double> pairLogits) {
            this.predictedLanguage = predictedLanguage;
            this.globalTopLanguage = globalTopLanguage;
            this.pairMarginLogit = pairMarginLogit;
            this.predictedProbability = predictedProbability;
            this.globalTopProbability = globalTopProbability;
            this.abstained = abstained;
            this.abstainReason = abstainReason;
            this.preprocessMs = preprocessMs;
            this.encoderMs = encoderMs;
            this.decoderMs = decoderMs;
            this.pairLogits = pairLogits;
        }
    }

    private final Object lock = new Object();
    private OrtEnvironment env;
    private OrtSession initSession;
    private OrtSession encoderSession;
    private OrtSession decoderSession;
    private final Map<String, Integer> lang2id = new HashMap<>();
    private final Map<Integer, String> id2lang = new HashMap<>();
    private final List<Integer> allLanguageIds = new ArrayList<>();
    private int nTextLayer;
    private int nTextCtx;
    private int nTextState;
    private int sot;
    private boolean closed;

    public ExperimentalWhisperTinySpokenLid(Context context) throws Exception {
        File files = context.getFilesDir();
        File dir = new File(files, RELATIVE_DIR);
        File encoder = new File(dir, ENCODER_NAME);
        File decoder = new File(dir, DECODER_NAME);
        File initializer = new File(files, "Whisper_initializer.onnx");
        if (!encoder.isFile() || !decoder.isFile()) throw new IllegalStateException("tiny_lid_model_missing");
        if (!initializer.isFile()) throw new IllegalStateException("initializer_missing");

        env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions initOpts = new OrtSession.SessionOptions();
        initOpts.registerCustomOpLibrary(OrtxPackage.getLibraryPath());
        initOpts.setCPUArenaAllocator(false);
        initOpts.setMemoryPatternOptimization(false);
        initOpts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT);
        initSession = env.createSession(initializer.getAbsolutePath(), initOpts);

        OrtSession.SessionOptions modelOpts = new OrtSession.SessionOptions();
        modelOpts.setCPUArenaAllocator(false);
        modelOpts.setMemoryPatternOptimization(false);
        modelOpts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT);
        encoderSession = env.createSession(encoder.getAbsolutePath(), modelOpts);
        decoderSession = env.createSession(decoder.getAbsolutePath(), modelOpts);

        Map<String, String> meta = encoderSession.getMetadata().getCustomMetadata();
        if (!"1".equals(meta.get("is_multilingual")) || !"whisper-tiny".equals(meta.get("model_type"))) {
            throw new IllegalStateException("tiny_lid_model_invalid");
        }
        nTextLayer = Integer.parseInt(meta.get("n_text_layer"));
        nTextCtx = Integer.parseInt(meta.get("n_text_ctx"));
        nTextState = Integer.parseInt(meta.get("n_text_state"));
        sot = Integer.parseInt(meta.get("sot"));
        String[] codes = meta.get("all_language_codes").split(",");
        String[] langTokens = meta.get("all_language_tokens").split(",");
        for (int i = 0; i < codes.length && i < langTokens.length; i++) {
            String code = codes[i].trim().toLowerCase(Locale.ROOT);
            int id = Integer.parseInt(langTokens[i].trim());
            lang2id.put(code, id);
            id2lang.put(id, code);
            allLanguageIds.add(id);
        }
        for (String need : new String[]{"fa", "fi", "en"}) {
            if (!lang2id.containsKey(need)) throw new IllegalStateException("tiny_lid_language_missing");
        }
    }

    public Decision classifyOpen(float[] pcm16kMono) throws Exception {
        synchronized (lock) {
            ensureOpen();
            return classifyInternal(pcm16kMono, null, null);
        }
    }

    public Decision classifyPair(float[] pcm16kMono, String language1, String language2) throws Exception {
        synchronized (lock) {
            ensureOpen();
            if (language1 == null || language2 == null || language1.equals(language2)) {
                throw new IllegalArgumentException("invalid_languages");
            }
            if (!lang2id.containsKey(language1) || !lang2id.containsKey(language2)) {
                throw new IllegalArgumentException("invalid_languages");
            }
            return classifyInternal(pcm16kMono, language1, language2);
        }
    }

    private Decision classifyInternal(float[] pcm, String language1, String language2) throws Exception {
        if (pcm == null || pcm.length < 16000) {
            return new Decision(null, null, 0, 0, 0, true, "short_audio", 0, 0, 0, new LinkedHashMap<>());
        }
        long preStart = SystemClock.elapsedRealtime();
        OnnxTensor audio = OnnxTensor.createTensor(env, FloatBuffer.wrap(pcm), new long[]{1, pcm.length});
        OrtSession.Result initOut = null;
        OrtSession.Result encOut = null;
        OrtSession.Result decOut = null;
        OnnxTensor selfK = null;
        OnnxTensor selfV = null;
        OnnxTensor tokensTensor = null;
        OnnxTensor offsetTensor = null;
        try {
            Map<String, OnnxTensor> initIn = new LinkedHashMap<>();
            initIn.put("audio_pcm", audio);
            initOut = initSession.run(initIn);
            audio.close();
            audio = null;
            OnnxTensor mel = (OnnxTensor) initOut.get(0);
            long preprocessMs = SystemClock.elapsedRealtime() - preStart;

            long encStart = SystemClock.elapsedRealtime();
            Map<String, OnnxTensor> encIn = new LinkedHashMap<>();
            encIn.put(encoderSession.getInputNames().iterator().next(), mel);
            encOut = encoderSession.run(encIn);
            OnnxTensor crossK = (OnnxTensor) encOut.get(0);
            OnnxTensor crossV = (OnnxTensor) encOut.get(1);
            long encoderMs = SystemClock.elapsedRealtime() - encStart;

            long decStart = SystemClock.elapsedRealtime();
            selfK = OnnxTensor.createTensor(env, zerosCache());
            selfV = OnnxTensor.createTensor(env, zerosCache());
            tokensTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[]{sot}), new long[]{1, 1});
            offsetTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[]{0}), new long[]{1});
            List<String> names = new ArrayList<>(decoderSession.getInputNames());
            Map<String, OnnxTensor> decIn = new LinkedHashMap<>();
            decIn.put(names.get(0), tokensTensor);
            decIn.put(names.get(1), selfK);
            decIn.put(names.get(2), selfV);
            decIn.put(names.get(3), crossK);
            decIn.put(names.get(4), crossV);
            decIn.put(names.get(5), offsetTensor);
            decOut = decoderSession.run(decIn);
            float[] logits = lastLogits(decOut);
            long decoderMs = SystemClock.elapsedRealtime() - decStart;

            int globalId = bestLanguageId(logits, null, null);
            String globalLang = id2lang.get(globalId);
            double[] probs = languageSoftmax(logits);
            double globalProb = probs[indexOfLangId(globalId)];

            if (language1 == null) {
                return new Decision(globalLang, globalLang, 0, globalProb, globalProb, false, null,
                        preprocessMs, encoderMs, decoderMs, new LinkedHashMap<>());
            }

            int id1 = lang2id.get(language1);
            int id2 = lang2id.get(language2);
            Map<String, Double> pairLogits = new LinkedHashMap<>();
            pairLogits.put(language1, (double) logits[id1]);
            pairLogits.put(language2, (double) logits[id2]);
            boolean firstBetter = logits[id1] >= logits[id2];
            String pairBest = firstBetter ? language1 : language2;
            double margin = Math.abs(logits[id1] - logits[id2]);
            int pairBestId = firstBetter ? id1 : id2;
            double pairProb = languageSoftmaxPair(logits[id1], logits[id2], firstBetter);

            if (margin < PAIR_MARGIN_LOGIT) {
                return new Decision(null, globalLang, margin, pairProb, globalProb, true, "pair_margin",
                        preprocessMs, encoderMs, decoderMs, pairLogits);
            }
            return new Decision(pairBest, globalLang, margin, pairProb, globalProb, false, null,
                    preprocessMs, encoderMs, decoderMs, pairLogits);
        } finally {
            if (audio != null) try { audio.close(); } catch (Exception ignored) { }
            if (tokensTensor != null) try { tokensTensor.close(); } catch (Exception ignored) { }
            if (offsetTensor != null) try { offsetTensor.close(); } catch (Exception ignored) { }
            if (selfK != null) try { selfK.close(); } catch (Exception ignored) { }
            if (selfV != null) try { selfV.close(); } catch (Exception ignored) { }
            if (decOut != null) try { decOut.close(); } catch (Exception ignored) { }
            if (encOut != null) try { encOut.close(); } catch (Exception ignored) { }
            if (initOut != null) try { initOut.close(); } catch (Exception ignored) { }
        }
    }

    private int bestLanguageId(float[] logits, String only1, String only2) {
        if (only1 != null && only2 != null) {
            int id1 = lang2id.get(only1);
            int id2 = lang2id.get(only2);
            return logits[id1] >= logits[id2] ? id1 : id2;
        }
        int best = allLanguageIds.get(0);
        float bestVal = logits[best];
        for (int i = 1; i < allLanguageIds.size(); i++) {
            int id = allLanguageIds.get(i);
            if (logits[id] > bestVal) {
                bestVal = logits[id];
                best = id;
            }
        }
        return best;
    }

    private int indexOfLangId(int id) {
        for (int i = 0; i < allLanguageIds.size(); i++) {
            if (allLanguageIds.get(i) == id) return i;
        }
        return 0;
    }

    private double[] languageSoftmax(float[] logits) {
        double max = Double.NEGATIVE_INFINITY;
        for (int id : allLanguageIds) if (logits[id] > max) max = logits[id];
        double[] p = new double[allLanguageIds.size()];
        double sum = 0;
        for (int i = 0; i < allLanguageIds.size(); i++) {
            p[i] = Math.exp(logits[allLanguageIds.get(i)] - max);
            sum += p[i];
        }
        for (int i = 0; i < p.length; i++) p[i] /= sum;
        return p;
    }

    private static double languageSoftmaxPair(float a, float b, boolean preferA) {
        double max = Math.max(a, b);
        double ea = Math.exp(a - max);
        double eb = Math.exp(b - max);
        double sum = ea + eb;
        return preferA ? ea / sum : eb / sum;
    }

    private float[] lastLogits(OrtSession.Result decResult) throws Exception {
        OnnxTensor logitsTensor = (OnnxTensor) decResult.get(0);
        float[][][] logits = (float[][][]) logitsTensor.getValue();
        return logits[0][logits[0].length - 1];
    }

    private float[][][][] zerosCache() {
        return new float[nTextLayer][1][nTextCtx][nTextState];
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("recognizer_closed");
    }

    @Override public void close() {
        synchronized (lock) {
            closed = true;
            closeQuietly(initSession);
            closeQuietly(encoderSession);
            closeQuietly(decoderSession);
            initSession = null;
            encoderSession = null;
            decoderSession = null;
        }
    }

    private static void closeQuietly(OrtSession session) {
        if (session == null) return;
        try { session.close(); } catch (Exception ignored) { }
    }
}
