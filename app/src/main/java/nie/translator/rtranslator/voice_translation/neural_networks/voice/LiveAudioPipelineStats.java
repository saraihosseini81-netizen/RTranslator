package nie.translator.rtranslator.voice_translation.neural_networks.voice;

/**
 * Non-content live-mic audio metrics and light silence trimming for ASR feed.
 * Threshold uses the same absolute PCM scale as Recorder amplitude checks
 * ({@code abs(float)*32768}) without changing the global mic-sensitivity preference.
 */
public final class LiveAudioPipelineStats {
    /** Matches {@link Recorder#DEFAULT_AMPLITUDE_THRESHOLD} on the short/PCM16 scale. */
    public static final int DEFAULT_TRIM_AMPLITUDE = Recorder.DEFAULT_AMPLITUDE_THRESHOLD;
    private static final int SAMPLE_RATE = 16000;
    private static final int MIN_KEEP_MS = 200;
    /** Keep soft onsets/offsets around detected speech so trimming does not clip word edges. */
    public static final int TRIM_EDGE_PAD_MS = 250;

    public static final class Snapshot {
        public final int sampleCount;
        public final int durationMs;
        public final float peak;
        public final float rms;
        public final int clipCount;
        public final int trimmedLeadingSamples;
        public final int trimmedTrailingSamples;

        Snapshot(int sampleCount, int durationMs, float peak, float rms, int clipCount,
                 int trimmedLeadingSamples, int trimmedTrailingSamples) {
            this.sampleCount = sampleCount;
            this.durationMs = durationMs;
            this.peak = peak;
            this.rms = rms;
            this.clipCount = clipCount;
            this.trimmedLeadingSamples = trimmedLeadingSamples;
            this.trimmedTrailingSamples = trimmedTrailingSamples;
        }
    }

    public static final class Trimmed {
        public final float[] samples;
        public final Snapshot stats;

        Trimmed(float[] samples, Snapshot stats) {
            this.samples = samples;
            this.stats = stats;
        }
    }

    private LiveAudioPipelineStats() {}

    public static Snapshot measure(float[] pcm) {
        return measure(pcm, 0, 0);
    }

    private static Snapshot measure(float[] pcm, int lead, int trail) {
        if (pcm == null || pcm.length == 0) {
            return new Snapshot(0, 0, 0f, 0f, 0, lead, trail);
        }
        double sumSq = 0;
        float peak = 0f;
        int clips = 0;
        for (float s : pcm) {
            float a = Math.abs(s);
            if (a > peak) peak = a;
            sumSq += (double) s * s;
            if (a >= 0.99f) clips++;
        }
        float rms = (float) Math.sqrt(sumSq / pcm.length);
        int durationMs = (int) Math.round(pcm.length * 1000.0 / SAMPLE_RATE);
        return new Snapshot(pcm.length, durationMs, peak, rms, clips, lead, trail);
    }

    /**
     * Drop leading/trailing near-silence so live manual capture better matches
     * trimmed diagnostic WAVs. Preserves {@link #TRIM_EDGE_PAD_MS} around speech
     * edges. Never shrinks below {@link #MIN_KEEP_MS}.
     */
    public static Trimmed trimSilence(float[] pcm, int amplitudeThreshold) {
        if (pcm == null || pcm.length == 0) {
            return new Trimmed(pcm, measure(pcm));
        }
        float thr = Math.max(1, amplitudeThreshold) / 32768.0f;
        int first = 0;
        while (first < pcm.length && Math.abs(pcm[first]) < thr) first++;
        int last = pcm.length - 1;
        while (last > first && Math.abs(pcm[last]) < thr) last--;
        int minKeep = (MIN_KEEP_MS * SAMPLE_RATE) / 1000;
        if (last - first + 1 < minKeep) {
            return new Trimmed(pcm, measure(pcm));
        }
        int pad = (TRIM_EDGE_PAD_MS * SAMPLE_RATE) / 1000;
        int start = Math.max(0, first - pad);
        int end = Math.min(pcm.length - 1, last + pad);
        float[] out = new float[end - start + 1];
        System.arraycopy(pcm, start, out, 0, out.length);
        int trail = pcm.length - 1 - end;
        return new Trimmed(out, measure(out, start, trail));
    }
}
