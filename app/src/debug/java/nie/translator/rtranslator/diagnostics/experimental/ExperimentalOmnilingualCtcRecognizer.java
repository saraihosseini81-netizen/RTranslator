package nie.translator.rtranslator.diagnostics.experimental;

import android.content.Context;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.OptionalOmnilingualCtcRecognizer;

/** Debug diagnostics facade over the shared optional Omnilingual CTC recognizer. */
public final class ExperimentalOmnilingualCtcRecognizer implements AutoCloseable {
    public static final String BACKEND_ID = OptionalOmnilingualCtcRecognizer.BACKEND_ID;
    public static final String RELATIVE_DIR = OptionalOmnilingualCtcRecognizer.RELATIVE_DIR;
    public static final String MODEL_NAME = OptionalOmnilingualCtcRecognizer.MODEL_NAME;
    public static final String TOKENS_NAME = OptionalOmnilingualCtcRecognizer.TOKENS_NAME;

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
        public final String language;
        public final String text;
        public final Timing timing;
        public Hypothesis(String text, Timing timing) {
            this.text = text;
            this.language = null;
            this.timing = timing;
        }
    }

    private final OptionalOmnilingualCtcRecognizer delegate;

    public ExperimentalOmnilingualCtcRecognizer(Context context) throws Exception {
        delegate = new OptionalOmnilingualCtcRecognizer(context);
    }

    public Hypothesis recognize(float[] pcm16kMono, String ignoredLanguageCode) throws Exception {
        OptionalOmnilingualCtcRecognizer.Hypothesis h = delegate.recognize(pcm16kMono, ignoredLanguageCode);
        return new Hypothesis(h.text, new Timing(h.timing.utteranceId, h.timing.preprocessMs,
                h.timing.encoderMs, h.timing.decoderMs));
    }

    public Hypothesis recognizeAuto(float[] pcm16kMono, String ignoredLanguage1, String ignoredLanguage2)
            throws Exception {
        return recognize(pcm16kMono, null);
    }

    @Override public void close() { delegate.close(); }
}
