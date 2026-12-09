package nie.translator.rtranslator.voice_translation;

final class MicRecoveryPolicy {
    /**
     * Whether continuous capture (automatic or continuous single-language manual) may restart.
     * {@code continuousListening} replaces the old automatic-only gate.
     */
    static boolean mayRestart(boolean stopping, boolean muted, boolean continuousListening,
                              boolean speaking, boolean paused) {
        return !stopping && !muted && continuousListening && !speaking && !paused;
    }

    /**
     * Whether TTS mic-suppression can be cleared and the UI re-enabled.
     * Does not start the recorder; {@link #mayRestart} decides that separately.
     * Returns false while playback is still busy so a later finish callback can retry.
     */
    static boolean mayClearSuppression(boolean stopping, boolean speaking, boolean paused) {
        return !stopping && !speaking && !paused;
    }
}
