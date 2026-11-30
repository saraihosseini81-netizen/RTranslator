package nie.translator.rtranslator.diagnostics;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Word/character error rates with language-appropriate normalization.
 * Raw hypothesis text is never mutated by these helpers; callers keep the original separately.
 *
 * Normalization (documented for diagnostics):
 * - Unicode NFC for all languages.
 * - Collapse whitespace; trim.
 * - English/Finnish: lower-case (Locale.ROOT / fi).
 * - Persian: map Arabic yeh/kaf to Persian forms, remove tatweel and common combining marks,
 *   treat ZWNJ as a space separator for tokenization, then lower-case with Locale.ROOT.
 * - Strip common punctuation used for WER/CER only (not stored as recognition output).
 * - WER: whitespace token Levenshtein / reference token count (0 if both empty; 1 if reference empty and hypothesis not).
 * - CER: character Levenshtein over normalized strings with spaces removed / reference character count.
 */
final class SpeechErrorMetrics {
    static final class Scores {
        final double wer;
        final double cer;

        Scores(double wer, double cer) {
            this.wer = wer;
            this.cer = cer;
        }
    }

    static Scores score(String referenceLanguage, String referenceText, String hypothesisText) {
        String ref = normalize(referenceLanguage, referenceText);
        String hyp = normalize(referenceLanguage, hypothesisText);
        return new Scores(wer(ref, hyp), cer(ref, hyp));
    }

    static String normalize(String language, String text) {
        if (text == null) return "";
        String value = Normalizer.normalize(text, Normalizer.Form.NFC);
        if ("fa".equals(language)) {
            value = value.replace('\u064A', '\u06CC') // Arabic yeh -> Persian yeh
                    .replace('\u0643', '\u06A9') // Arabic kaf -> Persian kaf
                    .replace("\u0640", "") // tatweel
                    .replace('\u200C', ' '); // ZWNJ -> space for tokenization
            value = value.replaceAll("[\\u064B-\\u065F\\u0670]", ""); // harakat / superscript alef
        }
        if ("fi".equals(language)) {
            value = value.toLowerCase(Locale.forLanguageTag("fi"));
        } else {
            value = value.toLowerCase(Locale.ROOT);
        }
        value = value.replaceAll("[\\p{Punct}\\p{IsPunctuation}«»\"'`]+", " ");
        value = value.replaceAll("\\s+", " ").trim();
        return value;
    }

    static double wer(String normalizedReference, String normalizedHypothesis) {
        List<String> ref = tokens(normalizedReference);
        List<String> hyp = tokens(normalizedHypothesis);
        if (ref.isEmpty()) return hyp.isEmpty() ? 0.0 : 1.0;
        return levenshtein(ref, hyp) / (double) ref.size();
    }

    static double cer(String normalizedReference, String normalizedHypothesis) {
        String ref = normalizedReference.replace(" ", "");
        String hyp = normalizedHypothesis.replace(" ", "");
        if (ref.isEmpty()) return hyp.isEmpty() ? 0.0 : 1.0;
        return charLevenshtein(ref, hyp) / (double) ref.length();
    }

    private static List<String> tokens(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null || text.isEmpty()) return tokens;
        for (String part : text.split(" ")) {
            if (!part.isEmpty()) tokens.add(part);
        }
        return tokens;
    }

    private static int levenshtein(List<String> a, List<String> b) {
        int n = a.size();
        int m = b.size();
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            for (int j = 1; j <= m; j++) {
                int cost = a.get(i - 1).equals(b.get(j - 1)) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return prev[m];
    }

    private static int charLevenshtein(String a, String b) {
        int n = a.length();
        int m = b.length();
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            for (int j = 1; j <= m; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return prev[m];
    }

    private SpeechErrorMetrics() {}
}
