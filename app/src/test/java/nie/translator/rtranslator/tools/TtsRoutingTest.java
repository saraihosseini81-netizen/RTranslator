package nie.translator.rtranslator.tools;

import org.junit.Test;
import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;

public class TtsRoutingTest {
    @Test public void routesPersianLocalesOnly() {
        assertTrue(TtsRouting.isPersian("fa"));
        assertTrue(TtsRouting.isPersian("fa-IR"));
        assertTrue(TtsRouting.isPersian("FA_ir"));
        assertFalse(TtsRouting.isPersian("fi"));
        assertFalse(TtsRouting.isPersian("en"));
        assertFalse(TtsRouting.isPersian(null));
    }

    @Test public void rejectsUnexpectedOrNetworkPersianVoices() {
        assertTrue(TtsRouting.acceptsPersianVoice("fa-IR-parisa-local", false));
        assertTrue(TtsRouting.acceptsPersianVoice("fa-IR-mana-local", false));
        assertFalse(TtsRouting.acceptsPersianVoice("fa-IR-parisa-local", true));
        assertFalse(TtsRouting.acceptsPersianVoice("other", false));
        assertFalse(TtsRouting.acceptsPersianVoice(null, false));
    }

    @Test public void acceptsAnyOfflinePersianPreferredVoice() {
        assertTrue(TtsRouting.isValidOfflinePersianVoice("fa-IR-custom-local", "fa", false));
        assertFalse(TtsRouting.isValidOfflinePersianVoice("fa-IR-custom-local", "fa", true));
        assertFalse(TtsRouting.isValidOfflinePersianVoice("fa-IR-custom-local", "fi", false));
        assertFalse(TtsRouting.isValidOfflinePersianVoice(null, "fa", false));
    }

    @Test public void keepsPreferredVoiceThenFallsBackToParisaThenMana() {
        assertEquals("fa-IR-custom-local", TtsRouting.resolvePersianVoiceName(
                "fa-IR-custom-local",
                Arrays.asList(TtsRouting.MANA, "fa-IR-custom-local", TtsRouting.PARISA)));
        assertEquals(TtsRouting.PARISA, TtsRouting.resolvePersianVoiceName(
                "missing",
                Arrays.asList(TtsRouting.MANA, TtsRouting.PARISA)));
        assertEquals(TtsRouting.MANA, TtsRouting.resolvePersianVoiceName(
                null,
                Collections.singletonList(TtsRouting.MANA)));
        assertEquals("fa-IR-other-local", TtsRouting.resolvePersianVoiceName(
                "gone",
                Collections.singletonList("fa-IR-other-local")));
        assertNull(TtsRouting.resolvePersianVoiceName("x", Collections.emptyList()));
        assertNull(TtsRouting.resolvePersianVoiceName("x", null));
    }
}
