package nie.translator.rtranslator.diagnostics.experimental;

import org.junit.Test;
import static org.junit.Assert.*;

/** Pure policy/constants checks (no ONNX load in unit tests). */
public class ExperimentalEcapaSpokenLidLogicTest {
    @Test public void exposesUntunedFullAndCalFrozenShortThresholds() {
        assertEquals(0.5, ExperimentalEcapaSpokenLid.PAIR_MARGIN_LOGP, 1e-9);
        assertEquals(0.15, ExperimentalEcapaSpokenLid.OUT_OF_PAIR_PROB_GAP, 1e-9);
        assertEquals(0.003, ExperimentalEcapaSpokenLid.SHORT_SILENCE_RMS, 1e-9);
        assertEquals(0.5, ExperimentalEcapaSpokenLid.SHORT_PAIR_MARGIN_LOGP, 1e-9);
        assertEquals(1.0, ExperimentalEcapaSpokenLid.SHORT_OUT_OF_PAIR_MARGIN_LOGP, 1e-9);
        assertEquals(3 * 16000, ExperimentalEcapaSpokenLid.SHORT_ADAPTIVE_SAMPLES);
        assertEquals(16000, ExperimentalEcapaSpokenLid.SAMPLE_RATE);
        assertEquals(107, ExperimentalEcapaSpokenLid.EXPECTED_LABELS);
        assertEquals("experimental_ecapa_lid", ExperimentalEcapaSpokenLid.BACKEND_ID);
    }

    @Test public void rmsOfSilenceIsZero() {
        assertEquals(0.0, ExperimentalEcapaSpokenLid.rms(new float[0]), 1e-12);
        assertEquals(0.0, ExperimentalEcapaSpokenLid.rms(new float[]{0f, 0f, 0f}), 1e-12);
    }

    @Test public void rmsOfUnitImpulseMatchesFormula() {
        float[] pcm = new float[]{1f, 0f, 0f, 0f};
        assertEquals(0.5, ExperimentalEcapaSpokenLid.rms(pcm), 1e-9);
    }

    @Test public void hybridPolicyKnowsEcapaAndWhisperFallbackIds() {
        assertEquals("ecapa_voxlingua107", HybridRoutingPolicy.LID_ECAPA);
        assertEquals("ecapa_then_whisper_dual", HybridRoutingPolicy.LID_ECAPA_WHISPER_FALLBACK);
        assertEquals("lid_abstain_use_small", HybridRoutingPolicy.FALLBACK_LID_ABSTAIN_SMALL);
        assertEquals("lid_abstain_whisper_dual", HybridRoutingPolicy.FALLBACK_LID_ABSTAIN_WHISPER_DUAL);
    }
}
