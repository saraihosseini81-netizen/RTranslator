package nie.translator.rtranslator.voice_translation._walkie_talkie_mode._walkie_talkie;

/**
 * Guards WalkieTalkie language assignment against stale recognition/translation
 * callbacks after the user swaps (or otherwise changes) the selected languages.
 *
 * Configured languages may change at any time; in-flight callbacks are accepted
 * only when they still match the utterance that was active when listening started.
 */
public final class WalkieTalkieLanguageSession {
    private int configuredRevision = 0;
    private int utteranceRevision = -1;
    private boolean discardPendingCallbacks = false;
    private String utteranceFirstCode;
    private String utteranceSecondCode;
    private boolean utteranceManualFirst;
    private boolean utteranceManualSecond;
    private String utteranceId;

    public synchronized int getConfiguredRevision() {
        return configuredRevision;
    }

    /** Call when the configured first/second languages change. */
    public synchronized void onLanguagesChanged() {
        configuredRevision++;
        discardPendingCallbacks = true;
        utteranceRevision = -1;
        utteranceFirstCode = null;
        utteranceSecondCode = null;
        utteranceManualFirst = false;
        utteranceManualSecond = false;
        utteranceId = null;
    }

    /** Capture the language pair for the utterance that is about to be recognized. */
    public synchronized void onUtteranceStart(String firstCode, String secondCode,
            boolean manualFirst, boolean manualSecond, String utteranceId) {
        discardPendingCallbacks = false;
        utteranceRevision = configuredRevision;
        utteranceFirstCode = firstCode;
        utteranceSecondCode = secondCode;
        utteranceManualFirst = manualFirst;
        utteranceManualSecond = manualSecond;
        this.utteranceId = utteranceId;
    }

    public synchronized boolean shouldProcessCallback() {
        return !discardPendingCallbacks
                && utteranceRevision >= 0
                && utteranceRevision == configuredRevision
                && utteranceFirstCode != null
                && utteranceSecondCode != null;
    }

    /** True when the callback still belongs to the utterance that started listening. */
    public synchronized boolean shouldProcessCallback(String callbackUtteranceId) {
        if (!shouldProcessCallback()) return false;
        if (callbackUtteranceId == null || utteranceId == null) return true;
        return utteranceId.equals(callbackUtteranceId);
    }

    public synchronized String getUtteranceFirstCode() {
        return utteranceFirstCode;
    }

    public synchronized String getUtteranceSecondCode() {
        return utteranceSecondCode;
    }

    public synchronized String getUtteranceId() {
        return utteranceId;
    }

    public synchronized boolean isUtteranceManualFirst() {
        return utteranceManualFirst;
    }

    public synchronized boolean isUtteranceManualSecond() {
        return utteranceManualSecond;
    }

    /** Pure helper for swapping two language codes without mutating this session. */
    public static String[] swappedCodes(String firstCode, String secondCode) {
        return new String[]{secondCode, firstCode};
    }
}
