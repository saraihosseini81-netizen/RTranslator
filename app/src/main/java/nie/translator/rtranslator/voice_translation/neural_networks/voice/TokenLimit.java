package nie.translator.rtranslator.voice_translation.neural_networks.voice;

/** Bounds decoder work proportionally to audio duration without discarding fractional seconds. */
final class TokenLimit {
    // The decoder first consumes four control tokens before producing text.
    private static final int MIN_ITERATIONS = 5;
    private TokenLimit() {}

    static int forSamples(int samples, int sampleRate, int tokensPerSecond, int maximum) {
        if (samples <= 0 || sampleRate <= 0 || tokensPerSecond <= 0 || maximum <= 0) {
            return 0;
        }
        long scaled = (long) samples * tokensPerSecond;
        return (int) Math.min(maximum, Math.max(MIN_ITERATIONS, (scaled + sampleRate - 1) / sampleRate));
    }
}
