package nie.translator.rtranslator.tools;

import org.junit.Test;
import static org.junit.Assert.*;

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
}
