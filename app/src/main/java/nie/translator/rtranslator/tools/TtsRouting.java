package nie.translator.rtranslator.tools;

import java.util.Locale;

/** Pure routing decisions shared by Android playback and unit tests. */
final class TtsRouting {
    static final String TINY_AVA = "com.oncillaai.tinyava";

    static boolean isPersian(String code) {
        if (code == null) return false;
        String normalized = code.toLowerCase(Locale.ROOT).replace('_', '-');
        return normalized.equals("fa") || normalized.startsWith("fa-");
    }

    static boolean acceptsPersianVoice(String voiceName, boolean requiresNetwork) {
        return !requiresNetwork && ("fa-IR-parisa-local".equals(voiceName)
                || "fa-IR-mana-local".equals(voiceName));
    }
}
