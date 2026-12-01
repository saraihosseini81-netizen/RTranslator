package nie.translator.rtranslator.diagnostics.experimental;

import org.junit.Test;
import static org.junit.Assert.*;

/** Pure policy/constants checks (no ONNX load in unit tests). */
public class ExperimentalEcapaSpokenLidLogicTest {
    @Test public void exposesUntunedThresholdConstants() {
        assertEquals(0.5, ExperimentalEcapaSpokenLid.PAIR_MARGIN_LOGP, 1e-9);
        assertEquals(0.15, ExperimentalEcapaSpokenLid.OUT_OF_PAIR_PROB_GAP, 1e-9);
        assertEquals(16000, ExperimentalEcapaSpokenLid.SAMPLE_RATE);
        assertEquals(107, ExperimentalEcapaSpokenLid.EXPECTED_LABELS);
        assertEquals("experimental_ecapa_lid", ExperimentalEcapaSpokenLid.BACKEND_ID);
    }

    @Test public void hybridPolicyKnowsEcapaLidId() {
        assertEquals("ecapa_voxlingua107", HybridRoutingPolicy.LID_ECAPA);
        assertEquals("lid_abstain_use_small", HybridRoutingPolicy.FALLBACK_LID_ABSTAIN_SMALL);
    }
}
