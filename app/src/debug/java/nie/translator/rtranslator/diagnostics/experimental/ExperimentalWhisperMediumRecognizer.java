package nie.translator.rtranslator.diagnostics.experimental;

import android.content.Context;
import android.os.SystemClock;
import android.util.Base64;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.extensions.OrtxPackage;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import nie.translator.rtranslator.tools.nn.Utils;

/**
 * Debug/experimental Whisper Medium multilingual INT8 path (sherpa-onnx export).
 * Not a drop-in replacement for production Whisper Small graphs.
 * Mel frontend reuses the existing tiny production Whisper_initializer.onnx (Ortx).
 * Encoder/decoder come from a separate private directory and must be closed after use.
 *
 * Decoding differences vs production Small (documented):
 * - Greedy decode with sherpa-style KV cache tensors (beam size 1, same as WalkieTalkie).
 * - Dual/auto mode runs two sequential forced-language decodes and compares mean token log-prob
 *   (Small uses a batched dual decoder in one encoder pass).
 */
public final class ExperimentalWhisperMediumRecognizer implements AutoCloseable {
    public static final String BACKEND_ID = "experimental_medium_int8";
    public static final String RELATIVE_DIR = "experimental-asr/whisper-medium-int8";
    public static final String ENCODER_NAME = "medium-encoder.int8.onnx";
    public static final String DECODER_NAME = "medium-decoder.int8.onnx";
    public static final String TOKENS_NAME = "medium-tokens.txt";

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
        public final String text;
        public final String language;
        public final double confidence;
        public final Timing timing;
        public Hypothesis(String text, String language, double confidence, Timing timing) {
            this.text = text;
            this.language = language;
            this.confidence = confidence;
            this.timing = timing;
        }
    }

    private final Object lock = new Object();
    private OrtEnvironment env;
    private OrtSession initSession;
    private OrtSession encoderSession;
    private OrtSession decoderSession;
    private final Map<Integer, String> tokenTable = new HashMap<>();
    private final Map<String, Integer> lang2id = new HashMap<>();
    private int nTextLayer;
    private int nTextCtx;
    private int nTextState;
    private int sot;
    private int eot;
    private int transcribe;
    private int noTimestamps;
    private int translate;
    private int noSpeech;
    private int blank;
    private boolean closed;

    public ExperimentalWhisperMediumRecognizer(Context context) throws Exception {
        File files = context.getFilesDir();
        File mediumDir = new File(files, RELATIVE_DIR);
        File encoder = new File(mediumDir, ENCODER_NAME);
        File decoder = new File(mediumDir, DECODER_NAME);
        File tokens = new File(mediumDir, TOKENS_NAME);
        File initializer = new File(files, "Whisper_initializer.onnx");
        if (!encoder.isFile() || !decoder.isFile() || !tokens.isFile()) {
            throw new IllegalStateException("medium_model_missing");
        }
        if (!initializer.isFile()) {
            throw new IllegalStateException("initializer_missing");
        }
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
        if (!"1".equals(meta.get("is_multilingual")) || !"whisper-medium".equals(meta.get("model_type"))) {
            throw new IllegalStateException("medium_model_invalid");
        }
        nTextLayer = Integer.parseInt(meta.get("n_text_layer"));
        nTextCtx = Integer.parseInt(meta.get("n_text_ctx"));
        nTextState = Integer.parseInt(meta.get("n_text_state"));
        sot = Integer.parseInt(meta.get("sot"));
        eot = Integer.parseInt(meta.get("eot"));
        transcribe = Integer.parseInt(meta.get("transcribe"));
        noTimestamps = Integer.parseInt(meta.get("no_timestamps"));
        translate = Integer.parseInt(meta.get("translate"));
        noSpeech = Integer.parseInt(meta.get("no_speech"));
        blank = Integer.parseInt(meta.get("blank_id"));
        String[] codes = meta.get("all_language_codes").split(",");
        String[] langTokens = meta.get("all_language_tokens").split(",");
        for (int i = 0; i < codes.length && i < langTokens.length; i++) {
            lang2id.put(codes[i], Integer.parseInt(langTokens[i]));
        }
        if (!lang2id.containsKey("fa") || !lang2id.containsKey("fi") || !lang2id.containsKey("en")) {
            throw new IllegalStateException("medium_languages_missing");
        }
        loadTokens(tokens);
    }

    public Hypothesis recognize(float[] pcm16kMono, String languageCode) throws Exception {
        synchronized (lock) {
            ensureOpen();
            if (!lang2id.containsKey(languageCode)) throw new IllegalArgumentException("invalid_language");
            return decodeOne(pcm16kMono, languageCode);
        }
    }

    public Hypothesis recognizeAuto(float[] pcm16kMono, String language1, String language2) throws Exception {
        synchronized (lock) {
            ensureOpen();
            Hypothesis a = decodeOne(pcm16kMono, language1);
            Hypothesis b = decodeOne(pcm16kMono, language2);
            return a.confidence >= b.confidence ? a : b;
        }
    }

    private Hypothesis decodeOne(float[] pcm16kMono, String languageCode) throws Exception {
        String utteranceId = UUID.randomUUID().toString();
        long preStart = SystemClock.elapsedRealtime();
        OnnxTensor audio = OnnxTensor.createTensor(env, FloatBuffer.wrap(pcm16kMono),
                new long[]{1, pcm16kMono.length});
        Map<String, OnnxTensor> initIn = new LinkedHashMap<>();
        initIn.put("audio_pcm", audio);
        OrtSession.Result initOut = null;
        OrtSession.Result encOut = null;
        OrtSession.Result decPrev = null;
        try {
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
            int langId = lang2id.get(languageCode);
            int[] prompt = new int[]{sot, langId, transcribe, noTimestamps};
            OnnxTensor selfK = OnnxTensor.createTensor(env, zerosCache());
            OnnxTensor selfV = OnnxTensor.createTensor(env, zerosCache());
            long offset = 0;
            List<Integer> emitted = new ArrayList<>();
            double logProbSum = 0;
            int tokenCount = 0;

            OnnxTensor tokensTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(toLong(prompt)), new long[]{1, prompt.length});
            OnnxTensor offsetTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[]{offset}), new long[]{1});
            OrtSession.Result decResult = runDecoder(tokensTensor, selfK, selfV, crossK, crossV, offsetTensor);
            tokensTensor.close();
            offsetTensor.close();
            selfK.close();
            selfV.close();
            decPrev = decResult;
            float[] last = lastLogits(decResult);
            suppress(last, true);
            int next = Utils.getIndexOfLargest(last);
            logProbSum += last[next] - Utils.logSumExp(last);
            tokenCount++;
            offset += prompt.length;
            selfK = (OnnxTensor) decResult.get(1);
            selfV = (OnnxTensor) decResult.get(2);

            for (int step = 0; step < nTextCtx; step++) {
                if (next == eot) break;
                emitted.add(next);
                tokensTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[]{next}), new long[]{1, 1});
                offsetTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[]{offset}), new long[]{1});
                OrtSession.Result nextResult = runDecoder(tokensTensor, selfK, selfV, crossK, crossV, offsetTensor);
                tokensTensor.close();
                offsetTensor.close();
                decPrev.close();
                decPrev = nextResult;
                last = lastLogits(nextResult);
                suppress(last, false);
                next = Utils.getIndexOfLargest(last);
                logProbSum += last[next] - Utils.logSumExp(last);
                tokenCount++;
                selfK = (OnnxTensor) nextResult.get(1);
                selfV = (OnnxTensor) nextResult.get(2);
                offset += 1;
            }
            long decoderMs = SystemClock.elapsedRealtime() - decStart;
            String text = detokenize(emitted).trim();
            double confidence = tokenCount > 0 ? logProbSum / tokenCount : Double.NEGATIVE_INFINITY;
            return new Hypothesis(text, languageCode, confidence,
                    new Timing(utteranceId, preprocessMs, encoderMs, decoderMs));
        } finally {
            if (audio != null) try { audio.close(); } catch (Exception ignored) { }
            if (decPrev != null) try { decPrev.close(); } catch (Exception ignored) { }
            if (encOut != null) try { encOut.close(); } catch (Exception ignored) { }
            if (initOut != null) try { initOut.close(); } catch (Exception ignored) { }
        }
    }

    private float[] lastLogits(OrtSession.Result decResult) throws Exception {
        OnnxTensor logitsTensor = (OnnxTensor) decResult.get(0);
        float[][][] logits = (float[][][]) logitsTensor.getValue();
        return logits[0][logits[0].length - 1];
    }

    private OrtSession.Result runDecoder(OnnxTensor tokens, OnnxTensor selfK, OnnxTensor selfV,
            OnnxTensor crossK, OnnxTensor crossV, OnnxTensor offset) throws Exception {
        Map<String, OnnxTensor> inputs = new LinkedHashMap<>();
        List<String> names = new ArrayList<>(decoderSession.getInputNames());
        inputs.put(names.get(0), tokens);
        inputs.put(names.get(1), selfK);
        inputs.put(names.get(2), selfV);
        inputs.put(names.get(3), crossK);
        inputs.put(names.get(4), crossV);
        inputs.put(names.get(5), offset);
        return decoderSession.run(inputs);
    }

    private float[][][][] zerosCache() {
        return new float[nTextLayer][1][nTextCtx][nTextState];
    }

    private void suppress(float[] logits, boolean initial) {
        if (initial) {
            logits[eot] = Float.NEGATIVE_INFINITY;
            logits[blank] = Float.NEGATIVE_INFINITY;
        }
        logits[noTimestamps] = Float.NEGATIVE_INFINITY;
        logits[sot] = Float.NEGATIVE_INFINITY;
        logits[noSpeech] = Float.NEGATIVE_INFINITY;
        logits[translate] = Float.NEGATIVE_INFINITY;
    }

    private static long[] toLong(int[] values) {
        long[] out = new long[values.length];
        for (int i = 0; i < values.length; i++) out[i] = values[i];
        return out;
    }

    private String detokenize(List<Integer> tokens) {
        byte[] all = new byte[0];
        for (int id : tokens) {
            String piece = tokenTable.get(id);
            if (piece == null) continue;
            try {
                byte[] part = Base64.decode(piece, Base64.DEFAULT);
                byte[] merged = new byte[all.length + part.length];
                System.arraycopy(all, 0, merged, 0, all.length);
                System.arraycopy(part, 0, merged, all.length, part.length);
                all = merged;
            } catch (IllegalArgumentException ignored) { }
        }
        return new String(all, StandardCharsets.UTF_8);
    }

    private void loadTokens(File tokensFile) throws Exception {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(tokensFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                int split = line.lastIndexOf(' ');
                if (split <= 0) continue;
                String token = line.substring(0, split);
                int id = Integer.parseInt(line.substring(split + 1).trim());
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
