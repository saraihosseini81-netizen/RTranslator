package nie.translator.rtranslator.diagnostics.experimental;

import org.junit.Test;
import static org.junit.Assert.*;

public class HybridRoutingPolicyTest {
    @Test public void routesPersianToOmniAndOthersToSmall() {
        assertEquals(HybridRoutingPolicy.ENGINE_OMNI, HybridRoutingPolicy.engineForManualLanguage("fa"));
        assertEquals(HybridRoutingPolicy.ENGINE_SMALL, HybridRoutingPolicy.engineForManualLanguage("fi"));
        assertEquals(HybridRoutingPolicy.ENGINE_SMALL, HybridRoutingPolicy.engineForManualLanguage("en"));
        assertTrue(HybridRoutingPolicy.prefersOmnilingual("fa"));
        assertFalse(HybridRoutingPolicy.prefersOmnilingual("fi"));
    }

    @Test public void detectsBlankAndUnexpectedOmniPersianOutput() {
        assertTrue(HybridRoutingPolicy.isBlankTranscript(""));
        assertTrue(HybridRoutingPolicy.isBlankTranscript("   "));
        assertTrue(HybridRoutingPolicy.isBlankTranscript("[music]"));
        assertFalse(HybridRoutingPolicy.isBlankTranscript("سلام"));
        assertTrue(HybridRoutingPolicy.unexpectedPersianOmniTranscript(
                "hello this is clearly english text output"));
        assertFalse(HybridRoutingPolicy.unexpectedPersianOmniTranscript(
                "این یک جمله فارسی است"));
    }

    @Test public void picksHigherWhisperDualConfidence() {
        assertEquals("fa", HybridRoutingPolicy.pickDualLanguage("fa", 0.4, "fi", 0.2));
        assertEquals("en", HybridRoutingPolicy.pickDualLanguage("fi", 0.1, "en", 0.3));
        assertEquals("fa", HybridRoutingPolicy.pickDualLanguage("fa", 0.5, "en", 0.5));
    }
}
