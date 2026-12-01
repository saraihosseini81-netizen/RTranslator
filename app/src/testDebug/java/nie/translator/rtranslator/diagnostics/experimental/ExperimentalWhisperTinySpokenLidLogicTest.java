package nie.translator.rtranslator.diagnostics.experimental;

import org.junit.Test;
import static org.junit.Assert.*;

public class ExperimentalWhisperTinySpokenLidLogicTest {
    @Test public void exposesUntunedTinyLidConstants() {
        assertEquals("experimental_whisper_tiny_lid", ExperimentalWhisperTinySpokenLid.BACKEND_ID);
        assertEquals(0.15, ExperimentalWhisperTinySpokenLid.PAIR_MARGIN_LOGIT, 1e-9);
        assertEquals("experimental-asr/whisper-tiny-lid-int8", ExperimentalWhisperTinySpokenLid.RELATIVE_DIR);
    }

    @Test public void hybridPolicyKnowsTinyCascadeIds() {
        assertEquals("whisper_tiny_lang_token", HybridRoutingPolicy.LID_WHISPER_TINY);
        assertEquals("ecapa_then_whisper_tiny", HybridRoutingPolicy.LID_ECAPA_TINY_CASCADE);
        assertEquals("lid_abstain_after_tiny", HybridRoutingPolicy.FALLBACK_LID_ABSTAIN_TINY);
        assertEquals("ecapa_abstain_tiny_decide", HybridRoutingPolicy.FALLBACK_ECAPA_ABSTAIN_TINY_DECIDE);
    }
}
