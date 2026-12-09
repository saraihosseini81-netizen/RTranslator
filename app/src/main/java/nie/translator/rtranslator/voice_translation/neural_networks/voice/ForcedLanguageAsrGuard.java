package nie.translator.rtranslator.voice_translation.neural_networks.voice;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Rejects clear wrong-language English dumps when ASR was forced to Finnish or Persian.
 * Does not rewrite meaning and does not hardcode user example sentences.
 */
public final class ForcedLanguageAsrGuard {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}']+");
    private static final Pattern FINNISH_LETTER = Pattern.compile("[äöåÄÖÅ]");
    private static final Pattern ARABIC_LETTER = Pattern.compile("\\p{IsArabic}");
    /** Common Whisper English hallucination / filler tokens (whole-word match). */
    private static final String[] ENGLISH_MARKERS = {
            "thank", "thanks", "watching", "subscribe", "applause", "music",
            "hallway", "hallways", "hall", "scene", "hello", "yeah", "okay", "ok"
    };

    private ForcedLanguageAsrGuard() {}

    /**
     * @param text recognized transcript
     * @param forcedLanguageCode language token used for this manual utterance ({@code fi}, {@code fa}, …)
     * @return true when the transcript should be discarded as a wrong-language English dump
     */
    public static boolean isLikelyWrongLanguageEnglishDump(String text, String forcedLanguageCode) {
        if (text == null) return false;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return false;
        if ("fa".equals(forcedLanguageCode)) {
            return unexpectedPersianLatinDump(trimmed);
        }
        if (!"fi".equals(forcedLanguageCode)) return false;
        if (FINNISH_LETTER.matcher(trimmed).find()) return false;
        if (ARABIC_LETTER.matcher(trimmed).find()) return false;
        int letters = 0;
        int latin = 0;
        for (int i = 0; i < trimmed.length(); ) {
            int cp = trimmed.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetter(cp)) {
                letters++;
                if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN) latin++;
            }
        }
        if (letters == 0 || latin * 2 < letters) return false;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        int words = 0;
        java.util.regex.Matcher m = WORD.matcher(lower);
        boolean marker = false;
        while (m.find()) {
            words++;
            String w = m.group();
            for (String mark : ENGLISH_MARKERS) {
                if (mark.equals(w)) {
                    marker = true;
                    break;
                }
            }
        }
        // Latin-only dumps without Finnish orthography + English markers are typical Whisper noise.
        // Do not reject valid Finnish without ä/ö/å (e.g. "Kiitos") unless an English marker appears.
        return marker && words <= 8;
    }

    /** Same spirit as WalkieTalkie Omni Latin-dump guard, reusable for Whisper Persian fallback. */
    public static boolean unexpectedPersianLatinDump(String text) {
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
        return arabic == 0 && latin > 0 && latin >= arabic + 3;
    }
}
