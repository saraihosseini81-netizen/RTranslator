package nie.translator.rtranslator.voice_translation.neural_networks.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LiveAudioPipelineStatsTest {
    @Test
    public void measuresPeakRmsAndDuration() {
        float[] pcm = new float[16000];
        pcm[100] = 0.5f;
        LiveAudioPipelineStats.Snapshot s = LiveAudioPipelineStats.measure(pcm);
        assertEquals(16000, s.sampleCount);
        assertEquals(1000, s.durationMs);
        assertEquals(0.5f, s.peak, 1e-6f);
        assertTrue(s.rms > 0f);
        assertEquals(0, s.clipCount);
    }

    @Test
    public void trimsLeadingAndTrailingSilenceWithEdgePad() {
        float[] pcm = new float[8000];
        for (int i = 2000; i < 6000; i++) pcm[i] = 0.2f;
        LiveAudioPipelineStats.Trimmed t =
                LiveAudioPipelineStats.trimSilence(pcm, LiveAudioPipelineStats.DEFAULT_TRIM_AMPLITUDE);
        int pad = (LiveAudioPipelineStats.TRIM_EDGE_PAD_MS * 16000) / 1000;
        int expected = 4000 + 2 * pad;
        assertEquals(expected, t.samples.length);
        assertEquals(2000 - pad, t.stats.trimmedLeadingSamples);
        assertEquals(2000 - pad, t.stats.trimmedTrailingSamples);
    }

    @Test
    public void keepsShortUtteranceUntrimmed() {
        float[] pcm = new float[1600]; // 100 ms < MIN_KEEP
        pcm[800] = 0.2f;
        LiveAudioPipelineStats.Trimmed t =
                LiveAudioPipelineStats.trimSilence(pcm, LiveAudioPipelineStats.DEFAULT_TRIM_AMPLITUDE);
        assertEquals(1600, t.samples.length);
    }
}
