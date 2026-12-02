package nie.translator.rtranslator.voice_translation;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Pair;
import androidx.annotation.Nullable;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.tools.LanguageAwareTts;
import nie.translator.rtranslator.tools.gui.messages.GuiMessage;

/** Serializes speech requests on the main thread; playback callbacks are request-scoped. */
public class TTSEngine {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SpeechQueue<Pair<GuiMessage, CustomLocale>> queue = new SpeechQueue<>();
    private final LanguageAwareTts tts;
    @Nullable private final TTSEngineListener listener;
    @Nullable private volatile Pair<GuiMessage, CustomLocale> active;
    private volatile boolean paused;
    private volatile boolean closed;

    public TTSEngine(Context context, @Nullable TTSEngineListener listener) {
        tts = new LanguageAwareTts(context);
        this.listener = listener;
    }

    private void onMain(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) action.run(); else handler.post(action);
    }

    public boolean speak(GuiMessage message, CustomLocale language) {
        if (closed) return false;
        onMain(() -> {
            if (closed) return;
            queue.add(new Pair<>(message, language));
            advance();
        });
        return true;
    }

    private void advance() {
        if (closed || active != null) return;
        active = queue.start();
        if (active == null) return;
        Pair<GuiMessage, CustomLocale> request = active;
        final long requestId = queue.token();
        if (listener != null) listener.onUtteranceStarting(request.first, true);
        tts.speak(request.first.getMessage().getText(), request.second, new LanguageAwareTts.Listener() {
            @Override public void onStarted() { if (!closed && queue.token() == requestId && queue.active() != null && listener != null) listener.onPlaybackStarted(); }
            @Override public void onFinished() { complete(requestId, false); }
            @Override public void onError(boolean persian) { complete(requestId, true, persian); }
        });
    }

    private void complete(long requestId, boolean error) {
        complete(requestId, error, false);
    }

    private void complete(long requestId, boolean error, boolean persian) {
        if (closed) return;
        Pair<GuiMessage, CustomLocale> completed = queue.complete(requestId);
        if (completed == null) return;
        GuiMessage finished = completed.first;
        active = null;
        if (listener != null) {
            if (error) listener.onPlaybackError(persian);
            listener.onUtteranceFinished(finished, queue.isEmpty() || paused);
        }
        handler.post(this::advance);
    }

    public void pause() {
        onMain(() -> {
            if (closed || paused) return;
            paused = true;
            Pair<GuiMessage, CustomLocale> previous = queue.pause();
            if (previous != null) {
                active = null;
                tts.stop();
                if (listener != null) listener.onUtteranceFinished(previous.first, true);
            }
        });
    }

    public void resume() { onMain(() -> { if (!closed) { paused = false; queue.resume(); advance(); } }); }
    public boolean isPaused() { return paused; }
    public boolean isEmpty() { return queue.isEmpty(); }
    public boolean isSpeaking() { return active != null; }

    public void stop() {
        onMain(() -> {
            boolean hadPending = !queue.isEmpty();
            Pair<GuiMessage, CustomLocale> stopped = queue.stop();
            GuiMessage previous = stopped == null ? null : stopped.first;
            active = null;
            tts.stop();
            if ((previous != null || hadPending) && listener != null) listener.onUtteranceFinished(previous, true);
        });
    }

    @Nullable public GuiMessage getExecutingMessage() { Pair<GuiMessage, CustomLocale> p = active; return p == null ? null : p.first; }
    public void shutdown() {
        onMain(() -> {
            stop();
            closed = true;
            tts.shutdown();
        });
    }
    public boolean isActive() { return !closed; }

    public static abstract class TTSEngineListener {
        abstract void onUtteranceStarting(GuiMessage message, boolean first);
        abstract void onUtteranceFinished(@Nullable GuiMessage message, boolean last);
        abstract void onInitError(int reason);
        void onPlaybackError(boolean persian) {}
        void onPlaybackStarted() {}
    }
}
