package nie.translator.rtranslator.voice_translation;

final class MicRecoveryPolicy {
    static boolean mayRestart(boolean stopping, boolean muted, boolean automatic, boolean speaking, boolean paused) {
        return !stopping && !muted && automatic && !speaking && !paused;
    }
}
