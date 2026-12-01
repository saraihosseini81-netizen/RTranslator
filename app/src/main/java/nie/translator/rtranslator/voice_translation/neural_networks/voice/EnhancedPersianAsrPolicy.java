package nie.translator.rtranslator.voice_translation.neural_networks.voice;

/**
 * Optional enhanced Persian ASR routing for WalkieTalkie manual mode.
 * Automatic mic and non-Persian manual mics always use production Whisper Small.
 * Experimental automatic hybrid routing is never enabled here.
 */
public final class EnhancedPersianAsrPolicy {
    public static final String ENGINE_SMALL = "production_small";
    public static final String ENGINE_OMNI = OptionalOmnilingualCtcRecognizer.BACKEND_ID;
    public static final String PREF_KEY = "enhancedPersianSpeechRecognition";

    private EnhancedPersianAsrPolicy() {}

    public static boolean isPersian(String languageCode) {
        return "fa".equals(languageCode);
    }

    /**
     * @param settingEnabled user preference (default false)
     * @param manualSingle true only for left/right manual single-language recognition
     * @param languageCode utterance language for that manual side
     */
    public static boolean useOmnilingual(boolean settingEnabled, boolean manualSingle, String languageCode) {
        return settingEnabled && manualSingle && isPersian(languageCode);
    }

    public static String engineFor(boolean settingEnabled, boolean manualSingle, String languageCode) {
        return useOmnilingual(settingEnabled, manualSingle, languageCode) ? ENGINE_OMNI : ENGINE_SMALL;
    }
}
