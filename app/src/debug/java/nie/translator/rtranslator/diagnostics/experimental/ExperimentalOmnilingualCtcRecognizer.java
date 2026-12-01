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
import java.util.Map;
import java.util.UUID;

/**
 * Debug/experimental Meta Omnilingual ASR CTC 300M v2 INT8 (sherpa-onnx export).
 * Uses existing ONNX Runtime only — no sherpa native library.
 * CTC has no Whisper-style language conditioning; detected language is unavailable.
 */
public final class ExperimentalOmnilingualCtcRecognizer implements AutoCloseable {
    public static final String BACKEND_ID = "experimental_omnilingual_ctc_int8";
    public static final String RELATIVE_DIR = "experimental-asr/omnilingual-ctc-300m-v2-int8";
    public static final String MODEL_NAME = "model.int8.onnx";
    public static final String TOKENS_NAME = "tokens.txt";
    private static final int BLANK_ID = 0;
    private static final float NORM_EPS = 1e-5f;
    private static final int EXPECTED_VOCAB = 10288;

    public static final class Timing {
        public final String utteranceId;
        public final long preprocessMs;
        public final long encoderMs;
        public final long decoderMs;

        public Timing(String utteranceId, long preprocessMs, long encoderMs, long decoderMs) {
            this.utteranceId = utteranceId;
            this.preprocessMs = preprocessMs;
            this.encoderMs = encoderMs;
            this.decoderMs = decoderMs;
        }
    }

    public static final class Hypothesis {
        /** Always null: Omnilingual CTC does not expose speech LID / language conditioning. */
        public final String language;
        public final String text;
        public final Timing timing;

        public Hypothesis(String text, Timing timing) {
            this.text = text;
            this.language = null;
            this.timing = timing;
        }
    }

    private final Object lock = new Object();
    private OrtEnvironment env;
    private OrtSession session;
    private final Map<Integer, String> tokenTable = new HashMap<>();
    private String inputName;
    private String outputName;
    private boolean closed;

    public ExperimentalOmnilingualCtcRecognizer(Context context) throws Exception {
        File dir = new File(context.getFilesDir(), RELATIVE_DIR);
        File model = new File(dir, MODEL_NAME);
        File tokens = new File(dir, TOKENS_NAME);
        if (!model.isFile() || !tokens.isFile()) {
            throw new IllegalStateException("omnilingual_model_missing");
        }
        env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
        opts.setCPUArenaAllocator(false);
        opts.setMemoryPatternOptimization(false);
        opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT);
        session = env.createSession(model.getAbsolutePath(), opts);
        inputName = session.getInputNames().iterator().next();
        outputName = session.getOutputNames().iterator().next();
        loadTokens(tokens);
        if (tokenTable.size() != EXPECTED_VOCAB || !tokenTable.containsKey(BLANK_ID)) {
            throw new IllegalStateException("omnilingual_tokens_invalid");
        }
    }

    /**
     * Language code is ignored for decoding (no conditioning). Kept for call-site symmetry.
     */
    public Hypothesis recognize(float[] pcm16kMono, String ignoredLanguageCode) throws Exception {
        synchronized (lock) {
            ensureOpen();
            return decode(pcm16kMono);
        }
    }

    /** Same as {@link #recognize}; auto dual-language Whisper path does not apply. */
    public Hypothesis recognizeAuto(float[] pcm16kMono, String ignoredLanguage1, String ignoredLanguage2)
            throws Exception {
        return recognize(pcm16kMono, null);
    }

    private Hypothesis decode(float[] pcm16kMono) throws Exception {
        if (pcm16kMono == null || pcm16kMono.length == 0) {
            throw new IllegalArgumentException("empty_audio");
        }
        String utteranceId = UUID.randomUUID().toString();
        long preStart = SystemClock.elapsedRealtime();
        float[] normalized = normalize(pcm16kMono);
        long preprocessMs = SystemClock.elapsedRealtime() - preStart;

        OnnxTensor input = OnnxTensor.createTensor(env, FloatBuffer.wrap(normalized),
                new long[]{1, normalized.length});
        OrtSession.Result result = null;
        try {
            long encStart = SystemClock.elapsedRealtime();
            Map<String, OnnxTensor> feeds = new LinkedHashMap<>();
            feeds.put(inputName, input);
            result = session.run(feeds);
            long encoderMs = SystemClock.elapsedRealtime() - encStart;

            long decStart = SystemClock.elapsedRealtime();
            OnnxTensor logitsTensor = (OnnxTensor) result.get(0);
            String text = ctcGreedyDecode(logitsTensor).trim();
            long decoderMs = SystemClock.elapsedRealtime() - decStart;
            return new Hypothesis(text, new Timing(utteranceId, preprocessMs, encoderMs, decoderMs));
        } finally {
            if (result != null) {
                try { result.close(); } catch (Exception ignored) { }
            }
            try { input.close(); } catch (Exception ignored) { }
        }
    }

    private static float[] normalize(float[] samples) {
        double sum = 0;
        for (float sample : samples) sum += sample;
        double mean = sum / samples.length;
        double varSum = 0;
        for (float sample : samples) {
            double d = sample - mean;
            varSum += d * d;
        }
        double inv = 1.0 / Math.sqrt((varSum / samples.length) + NORM_EPS);
        float[] out = new float[samples.length];
        for (int i = 0; i < samples.length; i++) {
            out[i] = (float) ((samples[i] - mean) * inv);
        }
        return out;
    }

    private String ctcGreedyDecode(OnnxTensor logitsTensor) throws Exception {
        long[] shape = logitsTensor.getInfo().getShape();
        if (shape.length != 3 || shape[0] != 1) {
            throw new IllegalStateException("omnilingual_logits_shape");
        }
        int frames = (int) shape[1];
        int vocab = (int) shape[2];
        if (vocab != EXPECTED_VOCAB || frames <= 0) {
            throw new IllegalStateException("omnilingual_logits_shape");
        }
        FloatBuffer buffer = logitsTensor.getFloatBuffer();
        buffer.rewind();
        List<Integer> ids = new ArrayList<>();
        int prev = -1;
        float[] frame = new float[vocab];
        for (int t = 0; t < frames; t++) {
            buffer.get(frame);
            int best = 0;
            float bestVal = frame[0];
            for (int i = 1; i < vocab; i++) {
                float v = frame[i];
                if (v > bestVal) {
                    bestVal = v;
                    best = i;
                }
            }
            if (best != BLANK_ID && best != prev) {
                ids.add(best);
            }
            prev = best;
        }
        StringBuilder sb = new StringBuilder();
        for (int id : ids) {
            String piece = tokenTable.get(id);
            if (piece != null) sb.append(piece);
        }
        return sb.toString();
    }

    private void loadTokens(File tokensFile) throws Exception {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(tokensFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) continue;
                int split = line.lastIndexOf(' ');
                if (split < 0) {
                    int id = Integer.parseInt(line.trim());
                    tokenTable.put(id, " ");
                    continue;
                }
                String token = line.substring(0, split);
                int id = Integer.parseInt(line.substring(split + 1).trim());
                if (token.isEmpty()) token = " ";
                tokenTable.put(id, token);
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
