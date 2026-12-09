package nie.translator.rtranslator.voice_translation.neural_networks.voice;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ForcedLanguageAsrGuardTest {
    @Test
    public void rejectsEnglishHallucinationsForForcedFinnish() {
        assertTrue(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump("Hallways scene", "fi"));
        assertTrue(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump("Hall one", "fi"));
        assertTrue(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump("Thanks for watching", "fi"));
    }

    @Test
    public void keepsFinnishTextAndLoanwords() {
        assertFalse(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump(
                "Missä on lähin juna-asema?", "fi"));
        assertFalse(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump("Kiitos paljon", "fi"));
        assertFalse(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump("OK", "fi"));
        assertFalse(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump("OK kiitos", "fi"));
        assertFalse(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump("Hello", "fi"));
        assertFalse(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump("hallitus", "fi"));
    }

    @Test
    public void rejectsMarkedLatinDumpForForcedPersianButKeepsNames() {
        assertTrue(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump(
                "Hallways scene thank you", "fa"));
        assertFalse(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump("Helsinki", "fa"));
        assertFalse(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump(
                "میخواهم این مترجم را امتحان کنم", "fa"));
    }

    @Test
    public void ignoresOtherLanguages() {
        assertFalse(ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump("Hallways scene", "en"));
    }
}
