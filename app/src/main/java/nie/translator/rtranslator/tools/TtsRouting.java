package nie.translator.rtranslator.tools;

import java.util.Locale;

/** Pure routing decisions shared by Android playback and unit tests. */
final class TtsRouting {
    static final String TINY_AVA = "com.oncillaai.tinyava";
    static final String PARISA = "fa-IR-parisa-local";
    static final String MANA = "fa-IR-mana-local";

    static boolean isPersian(String code) {
        if (code == null) return false;
        String normalized = code.toLowerCase(Locale.ROOT).replace('_', '-');
        return normalized.equals("fa") || normalized.startsWith("fa-");
    }

    /** Offline Persian voice currently selected by Tiny-Ava or listed in its voice set. */
    static boolean isValidOfflinePersianVoice(String voiceName, String languageCode, boolean requiresNetwork) {
        return !requiresNetwork
                && voiceName != null && !voiceName.isEmpty()
                && languageCode != null && "fa".equals(languageCode.toLowerCase(Locale.ROOT));
    }

    /** Legacy helper kept for tests that only know Parisa/Mana names. */
    static boolean acceptsPersianVoice(String voiceName, boolean requiresNetwork) {
        return !requiresNetwork && (PARISA.equals(voiceName) || MANA.equals(voiceName));
    }

    /**
     * Keeps the caller's preferred offline Persian voice when still available.
     * Falls back to Parisa, then Mana, then the first remaining offline Persian name.
     */
    static String resolvePersianVoiceName(String preferredName, Iterable<String> offlinePersianVoiceNames) {
        if (offlinePersianVoiceNames == null) return null;
        boolean hasPreferred = false;
        boolean hasParisa = false;
        boolean hasMana = false;
        String first = null;
        for (String name : offlinePersianVoiceNames) {
            if (name == null || name.isEmpty()) continue;
            if (first == null) first = name;
            if (preferredName != null && preferredName.equals(name)) hasPreferred = true;
            if (PARISA.equals(name)) hasParisa = true;
            if (MANA.equals(name)) hasMana = true;
        }
        if (hasPreferred) return preferredName;
        if (hasParisa) return PARISA;
        if (hasMana) return MANA;
        return first;
    }
}
