package nie.translator.rtranslator.voice_translation;

import java.util.ArrayDeque;

/** Main-thread-only queue with generation tokens to reject stale playback callbacks. */
final class SpeechQueue<T> {
    private final ArrayDeque<T> pending = new ArrayDeque<>();
    private T active;
    private boolean paused;
    private long generation;

    void add(T item) { pending.addLast(item); }
    T start() {
        if (paused || active != null || pending.isEmpty()) return null;
        active = pending.removeFirst();
        generation++;
        return active;
    }
    long token() { return generation; }
    T active() { return active; }
    boolean isPaused() { return paused; }
    boolean isEmpty() { return pending.isEmpty(); }
    T complete(long token) {
        if (token != generation || active == null) return null;
        T finished = active;
        active = null;
        return finished;
    }
    T pause() {
        if (paused) return null;
        paused = true;
        T interrupted = active;
        if (interrupted != null) {
            active = null;
            generation++;
            pending.addFirst(interrupted);
        }
        return interrupted;
    }
    void resume() { paused = false; }
    T stop() {
        generation++;
        T interrupted = active;
        active = null;
        pending.clear();
        return interrupted;
    }
}
