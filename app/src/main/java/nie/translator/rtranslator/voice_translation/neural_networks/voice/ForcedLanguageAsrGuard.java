package nie.translator.rtranslator.voice_translation.neural_networks.voice;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rejects clear wrong-language English dumps when ASR was forced to Finnish or Persian.
 * Does not rewrite meaning and does not hardcode user example sentences.
 */
public final class ForcedLanguageAsrGuard {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}']+");
    private static final Pattern FINNISH_LETTER = Pattern.compile("[äöåÄÖÅ]");
    private static final Pattern ARABIC_LETTER = Pattern.compile("\\p{IsArabic}");
    /**
     * Strong Whisper English hallucination / filler tokens (whole-word match).
     * Weak loanwords like {@code ok}/{@code hello} are intentionally omitted so legitimate
     * short Finnish/Persian utterances and English borrowings are not discarded.
     */
    private static final String[] STRONG_ENGLISH_MARKERS = {
            "thank", "thanks", "watching", "subscribe", "applause", "music",
            "hallway", "hallways"
    };
    private static final Pattern HALL_SCENE =
            Pattern.compile("\\bhall(?:ways)?\\b.*\\bscene\\b|\\bscene\\b.*\\bhall(?:ways)?\\b");
    private static final Pattern HALL_ONE =
            Pattern.compile("\\bhall\\b\\s+\\bone\\b");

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
            // Require both Latin-dominant dump and an English hallucination marker so names
            // like "Helsinki" are not rejected when Arabic script is absent.
            return unexpectedPersianLatinDump(trimmed) && hasStrongEnglishSignal(trimmed);
        }
        if (!"fi".equals(forcedLanguageCode)) return false;
        if (FINNISH_LETTER.matcher(trimmed).find()) return false;
        if (ARABIC_LETTER.matcher(trimmed).find()) return false;
        return hasStrongEnglishSignal(trimmed);
    }

    private static boolean hasStrongEnglishSignal(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        if (HALL_SCENE.matcher(lower).find() || HALL_ONE.matcher(lower).find()) {
            return true;
        }
        Matcher m = WORD.matcher(lower);
        int words = 0;
        boolean strong = false;
        while (m.find()) {
            words++;
            String w = m.group();
            for (String mark : STRONG_ENGLISH_MARKERS) {
                if (mark.equals(w)) {
                    strong = true;
                    break;
                }
            }
        }
        return strong && words <= 8;
    }

    /**
     * Latin-dominant dump without Arabic letters (Omni Persian safety).
     * Threshold kept above short proper names (e.g. Helsinki = 8 letters).
     */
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
        if (arabic > 0) return false;
        if (latin >= 12) return true;
        return latin >= 8 && WORD.matcher(text).results().count() >= 3;
    }
}
