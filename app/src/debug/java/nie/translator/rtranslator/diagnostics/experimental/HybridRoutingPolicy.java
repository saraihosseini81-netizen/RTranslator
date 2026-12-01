package nie.translator.rtranslator.diagnostics.experimental;

/**
 * Debug-only hybrid ASR routing rules.
 * Persian → Omnilingual CTC; Finnish/English/other → Whisper Small.
 * Script heuristics are used only as safety fallbacks after Omnilingual, never as sole LID.
 */
public final class HybridRoutingPolicy {
    public static final String ENGINE_SMALL = "production_small";
    public static final String ENGINE_OMNI = nie.translator.rtranslator.voice_translation.neural_networks.voice.OptionalOmnilingualCtcRecognizer.BACKEND_ID;
    public static final String LID_MANUAL = "manual_language";
    public static final String LID_WHISPER_DUAL = "whisper_dual_confidence";
    public static final String LID_ECAPA = "ecapa_voxlingua107";
    public static final String LID_ECAPA_WHISPER_FALLBACK = "ecapa_then_whisper_dual";
    public static final String LID_WHISPER_TINY = "whisper_tiny_lang_token";
    public static final String LID_ECAPA_TINY_CASCADE = "ecapa_then_whisper_tiny";
    public static final String FALLBACK_OMNI_EMPTY = "omni_empty_output";
    public static final String FALLBACK_OMNI_ERROR = "omni_error";
    public static final String FALLBACK_OMNI_UNEXPECTED_SCRIPT = "omni_unexpected_script";
    public static final String FALLBACK_OMNI_MISSING = "omni_unavailable_use_small";
    public static final String FALLBACK_LID_ABSTAIN_SMALL = "lid_abstain_use_small";
    public static final String FALLBACK_LID_ABSTAIN_WHISPER_DUAL = "lid_abstain_whisper_dual";
    public static final String FALLBACK_LID_ABSTAIN_TINY = "lid_abstain_after_tiny";
    public static final String FALLBACK_ECAPA_ABSTAIN_TINY_DECIDE = "ecapa_abstain_tiny_decide";
    public static final String FALLBACK_LID_ERROR_SMALL = "lid_error_use_small";

    private HybridRoutingPolicy() {}

    public static boolean prefersOmnilingual(String languageCode) {
        return "fa".equals(languageCode);
    }

    public static String engineForManualLanguage(String languageCode) {
        return prefersOmnilingual(languageCode) ? ENGINE_OMNI : ENGINE_SMALL;
    }

    public static boolean isBlankTranscript(String text) {
        if (text == null) return true;
        String t = text.trim();
        if (t.isEmpty()) return true;
        // Whisper-style noise tags only
        String stripped = t.replaceAll("\\[.*?\\]|\\(.*?\\)", "").trim();
        return stripped.isEmpty();
    }

    /**
     * After Omnilingual was chosen for Persian: treat Latin-dominant output without Arabic
     * letters as unexpected (possible wrong-language dump). Does NOT prove spoken language.
     */
    public static boolean unexpectedPersianOmniTranscript(String text) {
        if (isBlankTranscript(text)) return true;
        int arabic = 0;
        int latin = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetter(cp)) {
                Character.UnicodeScript script = Character.UnicodeScript.of(cp);
                if (script == Character.UnicodeScript.ARABIC) arabic++;
                else if (script == Character.UnicodeScript.LATIN) latin++;
            }
        }
        if (arabic == 0 && latin >= 8) return true;
        if (arabic == 0 && latin > 0 && latin >= arabic + 3) return true;
        return false;
    }

    /**
     * Pick Whisper dual winner. Margin 0 matches production WalkieTalkie preference
     * (higher-or-equal first). No separate threshold tuning set in 8C.3.
     */
    public static String pickDualLanguage(String language1, double confidence1,
            String language2, double confidence2) {
        if (confidence1 >= confidence2) return language1;
        return language2;
    }
}
