package nie.translator.rtranslator.voice_translation;

/**
 * Hands-free capture policy for WalkieTalkie.
 *
 * <p>Automatic dual recognition and continuous single-language manual modes both keep the
 * recorder alive with VAD. Push-to-talk (legacy {@code Recorder} manual mode with VAD disabled)
 * is not used for continuous language listening.
 */
public final class ContinuousListeningPolicy {
    private ContinuousListeningPolicy() {}

    /** True when any continuous capture mode should keep listening across utterances. */
    public static boolean shouldCapture(boolean automatic,
                                        boolean manualFirstLanguage,
                                        boolean manualSecondLanguage,
                                        boolean manualDualLanguage) {
        return automatic || manualFirstLanguage || manualSecondLanguage || manualDualLanguage;
    }

    /**
     * Continuous single-language modes must not start dual-language Whisper recognition.
     * Dual / automatic still use the production dual path.
     */
    public static boolean isSingleLanguageContinuous(boolean manualFirstLanguage,
                                                     boolean manualSecondLanguage) {
        return manualFirstLanguage || manualSecondLanguage;
    }
}
