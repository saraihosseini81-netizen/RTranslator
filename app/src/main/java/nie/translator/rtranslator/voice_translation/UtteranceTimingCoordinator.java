package nie.translator.rtranslator.voice_translation;

import android.os.SystemClock;
import android.util.Log;
import androidx.annotation.Nullable;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Correlates non-content pipeline stages for one live utterance at a time.
 * Asynchronous callbacks are ignored when their utterance id no longer matches the active trace.
 * Never logs private text or audio.
 */
public final class UtteranceTimingCoordinator {
    private static final String TAG = "RTranslatorTiming";

    public enum Stage {
        VOICE_START,
        VOICE_END,
        AUDIO_PREPROCESS,
        ASR_INIT,
        ASR_ENCODER,
        ASR_DECODER,
        ASR_DONE,
        LID,
        TRANSLATION_INIT,
        TRANSLATION_DONE,
        TTS_INIT,
        PLAYBACK_START,
        PLAYBACK_DONE,
        MIC_RECOVERY
    }

    public static final class Trace {
        public final String id;
        private final long createdElapsed;
        private final ConcurrentHashMap<Stage, Long> marks = new ConcurrentHashMap<>();

        private Trace(String id) {
            this.id = id;
            this.createdElapsed = nowElapsed();
        }

        public long ageMs() {
            return nowElapsed() - createdElapsed;
        }

        @Nullable
        public Long markMs(Stage stage) {
            return marks.get(stage);
        }

        @Nullable
        public Long deltaMs(Stage from, Stage to) {
            Long a = marks.get(from);
            Long b = marks.get(to);
            if (a == null || b == null) return null;
            return b - a;
        }
    }

    private final AtomicReference<Trace> active = new AtomicReference<>();
    /** Playback / mic-recovery may finish after a newer utterance started. */
    private final ConcurrentHashMap<String, Trace> retained = new ConcurrentHashMap<>();

    public Trace beginVoiceStart() {
        Trace trace = new Trace(UUID.randomUUID().toString());
        active.set(trace);
        retained.put(trace.id, trace);
        markInternal(trace, Stage.VOICE_START);
        logInfo("utterance_id=" + trace.id + " stage=voice_start");
        return trace;
    }

    public void markVoiceEnd(@Nullable String utteranceId) {
        Trace trace = resolve(utteranceId, true);
        if (trace == null) return;
        markInternal(trace, Stage.VOICE_END);
        logInfo("utterance_id=" + trace.id + " stage=voice_end");
    }

    public boolean mark(@Nullable String utteranceId, Stage stage) {
        return mark(utteranceId, stage, -1L);
    }

    public boolean mark(@Nullable String utteranceId, Stage stage, long durationMs) {
        Trace trace = resolve(utteranceId, stageAllowsStale(stage));
        if (trace == null) return false;
        markInternal(trace, stage);
        if (durationMs >= 0) {
            logInfo("utterance_id=" + trace.id + " stage=" + stageWire(stage) + " duration_ms=" + durationMs);
        } else {
            Long fromVoiceEnd = trace.deltaMs(Stage.VOICE_END, stage);
            if (fromVoiceEnd != null) {
                logInfo("utterance_id=" + trace.id + " stage=" + stageWire(stage)
                        + " since_voice_end_ms=" + fromVoiceEnd);
            } else {
                logInfo("utterance_id=" + trace.id + " stage=" + stageWire(stage));
            }
        }
        if (stage == Stage.MIC_RECOVERY || stage == Stage.PLAYBACK_DONE) {
            retained.remove(trace.id);
            active.compareAndSet(trace, null);
        }
        return true;
    }

    /** android.util.Log throws on plain JVM unit tests; never fail timing for logging. */
    private static void logInfo(String message) {
        try {
            Log.i(TAG, message);
        } catch (RuntimeException ignored) {
            // no-op under unit test JVM
        }
    }

    public void bindResultId(@Nullable String utteranceId, long resultId) {
        Trace trace = resolve(utteranceId, true);
        if (trace == null) return;
        retained.put("result:" + resultId, trace);
    }

    @Nullable
    public String utteranceIdForResult(long resultId) {
        Trace trace = retained.get("result:" + resultId);
        return trace == null ? null : trace.id;
    }

    public void unbindResultId(long resultId) {
        retained.remove("result:" + resultId);
    }

    @Nullable
    public String activeUtteranceId() {
        Trace trace = active.get();
        return trace == null ? null : trace.id;
    }

    @Nullable
    public Trace activeTrace() {
        return active.get();
    }

    @Nullable
    private Trace resolve(@Nullable String utteranceId, boolean allowRetained) {
        if (utteranceId != null) {
            Trace activeTrace = active.get();
            if (activeTrace != null && utteranceId.equals(activeTrace.id)) {
                return activeTrace;
            }
            if (allowRetained) {
                Trace retainedTrace = retained.get(utteranceId);
                if (retainedTrace != null) return retainedTrace;
            }
            return null;
        }
        return active.get();
    }

    private static boolean stageAllowsStale(Stage stage) {
        return stage == Stage.PLAYBACK_START
                || stage == Stage.PLAYBACK_DONE
                || stage == Stage.MIC_RECOVERY
                || stage == Stage.TTS_INIT
                || stage == Stage.TRANSLATION_DONE
                || stage == Stage.ASR_DONE
                || stage == Stage.ASR_ENCODER
                || stage == Stage.ASR_DECODER
                || stage == Stage.AUDIO_PREPROCESS
                || stage == Stage.LID;
    }

    private static void markInternal(Trace trace, Stage stage) {
        trace.marks.put(stage, nowElapsed());
    }

    /** SystemClock is unavailable on plain JVM unit tests. */
    private static long nowElapsed() {
        try {
            return SystemClock.elapsedRealtime();
        } catch (RuntimeException e) {
            return System.nanoTime() / 1_000_000L;
        }
    }

    private static String stageWire(Stage stage) {
        switch (stage) {
            case VOICE_START: return "voice_start";
            case VOICE_END: return "voice_end";
            case AUDIO_PREPROCESS: return "audio_preprocess";
            case ASR_INIT: return "asr_init";
            case ASR_ENCODER: return "asr_encoder";
            case ASR_DECODER: return "asr_decoder";
            case ASR_DONE: return "asr_done";
            case LID: return "lid";
            case TRANSLATION_INIT: return "translation_init";
            case TRANSLATION_DONE: return "translation_done";
            case TTS_INIT: return "tts_init";
            case PLAYBACK_START: return "playback_start";
            case PLAYBACK_DONE: return "playback_done";
            case MIC_RECOVERY: return "mic_recovery";
            default: return "unknown";
        }
    }
}
