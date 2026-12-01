package nie.translator.rtranslator.voice_translation.neural_networks.voice;

import org.junit.Test;
import static org.junit.Assert.*;

public class EnhancedPersianAsrPolicyTest {
    @Test public void defaultDisabledKeepsWhisperForPersianManual() {
        assertEquals(EnhancedPersianAsrPolicy.ENGINE_SMALL,
                EnhancedPersianAsrPolicy.engineFor(false, true, "fa"));
        assertFalse(EnhancedPersianAsrPolicy.useOmnilingual(false, true, "fa"));
    }

    @Test public void enabledUsesOmniOnlyForPersianManualSingle() {
        assertTrue(EnhancedPersianAsrPolicy.useOmnilingual(true, true, "fa"));
        assertEquals(EnhancedPersianAsrPolicy.ENGINE_OMNI,
                EnhancedPersianAsrPolicy.engineFor(true, true, "fa"));
        assertEquals(EnhancedPersianAsrPolicy.ENGINE_SMALL,
                EnhancedPersianAsrPolicy.engineFor(true, true, "fi"));
        assertEquals(EnhancedPersianAsrPolicy.ENGINE_SMALL,
                EnhancedPersianAsrPolicy.engineFor(true, true, "en"));
    }

    @Test public void automaticAndDualNeverUseOmni() {
        assertFalse(EnhancedPersianAsrPolicy.useOmnilingual(true, false, "fa"));
        assertEquals(EnhancedPersianAsrPolicy.ENGINE_SMALL,
                EnhancedPersianAsrPolicy.engineFor(true, false, "fa"));
    }
}
