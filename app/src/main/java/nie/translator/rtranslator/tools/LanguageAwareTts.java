package nie.translator.rtranslator.tools;

import android.content.Context;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.util.Log;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Speech playback for a single request at a time. All public methods run on the main thread.
 * Persian speech always binds the Tiny-Ava engine package directly so Android does not show an
 * implicit {@code CHECK_TTS_DATA} engine chooser; Finnish/English use the system default engine.
 */
public final class LanguageAwareTts {
    private static final Locale PERSIAN = new Locale("fa", "IR");
    private static final long INIT_TIMEOUT_MS = 15000;
    private static final long PLAYBACK_TIMEOUT_MS = 120000;
    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextToSpeech engine;
    private long generation;
    private String activeId;
    private Runnable timeout;
    private Listener listener;
    private long startedAt;

    public interface Listener {
        default void onStarted() {}
        void onFinished();
        void onError(boolean persian);
    }

    public LanguageAwareTts(Context context) {
        this.context = context.getApplicationContext();
    }

    public static boolean isPersian(CustomLocale language) {
        return language != null && TtsRouting.isPersian(language.getLanguage());
    }

    public void speak(String text, CustomLocale language, Listener callback) {
        stop();
        final long request = generation;
        final boolean persian = isPersian(language);
        listener = callback;
        activeId = UUID.randomUUID().toString();
        if (persian) {
            try {
                android.content.pm.ServiceInfo service = context.getPackageManager().getServiceInfo(
                        new ComponentName(TtsRouting.TINY_AVA, TtsRouting.TINY_AVA + ".tts.TinyAvaTtsService"), 0);
                if (!service.enabled || !service.exported || !service.applicationInfo.enabled) {
                    fail(request, true);
                    return;
                }
            } catch (PackageManager.NameNotFoundException | SecurityException e) {
                fail(request, true);
                return;
            }
        }
        final long initStart = SystemClock.elapsedRealtime();
        timeout = () -> fail(request, persian);
        handler.postDelayed(timeout, INIT_TIMEOUT_MS);
        try {
            // Third argument must stay Tiny-Ava for Persian and null (system default) otherwise.
            // Never start android.speech.tts.engine.CHECK_TTS_DATA as an Activity from this path.
            engine = new TextToSpeech(context, status -> handler.post(() -> {
                if (generation != request || engine == null) return;
                handler.removeCallbacks(timeout);
                timeout = null;
                Log.i("RTranslatorTtsTiming", "init_ms=" + (SystemClock.elapsedRealtime() - initStart));
                try {
                if (status != TextToSpeech.SUCCESS) {
                    fail(request, persian);
                    return;
                }
                Locale locale = persian ? PERSIAN : language.getLocale();
                int available = engine.isLanguageAvailable(locale);
                if (available < TextToSpeech.LANG_AVAILABLE || engine.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) {
                    fail(request, persian);
                    return;
                }
                if (persian) {
                    Voice current = engine.getVoice();
                    String preferred = current != null ? current.getName() : null;
                    Voice selected = selectPersianVoice(engine.getVoices(), preferred);
                    if (selected == null || engine.setVoice(selected) != TextToSpeech.SUCCESS) {
                        fail(request, true);
                        return;
                    }
                    Log.i("RTranslatorTtsTiming", "persian_voice=" + selected.getName());
                }
                final long requestedAt = SystemClock.elapsedRealtime();
                int listenerStatus = engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {
                        handler.post(() -> {
                            if (generation == request && activeId != null && activeId.equals(id)) {
                                startedAt = SystemClock.elapsedRealtime();
                                Log.i("RTranslatorTtsTiming", "request_to_start_ms=" + (startedAt - requestedAt));
                                if (listener != null) listener.onStarted();
                            }
                        });
                    }
                    @Override public void onDone(String id) {
                        handler.post(() -> {
                            if (generation != request || activeId == null || !activeId.equals(id)) return;
                            if (startedAt != 0) Log.i("RTranslatorTtsTiming", "playback_ms=" + (SystemClock.elapsedRealtime() - startedAt));
                            Listener done = listener;
                            stop();
                            if (done != null) done.onFinished();
                        });
                    }
                    @Override public void onError(String id) { handler.post(() -> { if (activeId != null && activeId.equals(id)) fail(request, persian); }); }
                    @Override public void onStop(String id, boolean interrupted) {
                        handler.post(() -> {
                            if (activeId == null || !activeId.equals(id) || generation != request) return;
                            // Intentional stop/cancel must finish cleanly so mic recovery can run.
                            if (interrupted) {
                                Listener done = listener;
                                stop();
                                if (done != null) done.onFinished();
                            } else {
                                fail(request, persian);
                            }
                        });
                    }
                });
                if (listenerStatus != TextToSpeech.SUCCESS) { fail(request, persian); return; }
                timeout = () -> fail(request, persian);
                handler.postDelayed(timeout, PLAYBACK_TIMEOUT_MS);
                if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, activeId) != TextToSpeech.SUCCESS) fail(request, persian);
                } catch (RuntimeException e) {
                    fail(request, persian);
                }
            }), persian ? TtsRouting.TINY_AVA : null);
        } catch (RuntimeException e) {
            fail(request, persian);
        }
    }

    @Nullable
    private static Voice selectPersianVoice(@Nullable Set<Voice> voices, @Nullable String preferredName) {
        if (voices == null || voices.isEmpty()) return null;
        ArrayList<String> offlineNames = new ArrayList<>();
        HashMap<String, Voice> byName = new HashMap<>();
        for (Voice voice : voices) {
            if (voice == null || voice.getLocale() == null) continue;
            String language = voice.getLocale().getLanguage();
            if (!TtsRouting.isValidOfflinePersianVoice(voice.getName(), language, voice.isNetworkConnectionRequired())) {
                continue;
            }
            offlineNames.add(voice.getName());
            byName.put(voice.getName(), voice);
        }
        String resolved = TtsRouting.resolvePersianVoiceName(preferredName, offlineNames);
        return resolved == null ? null : byName.get(resolved);
    }

    private void fail(long request, boolean persian) {
        if (generation != request) return;
        Listener failed = listener;
        stop();
        if (failed != null) failed.onError(persian);
    }

    public void stop() {
        generation++;
        if (timeout != null) handler.removeCallbacks(timeout);
        timeout = null;
        activeId = null;
        listener = null;
        startedAt = 0;
        if (engine != null) {
            TextToSpeech previous = engine;
            engine = null;
            try { previous.stop(); } catch (RuntimeException ignored) { }
            try { previous.shutdown(); } catch (RuntimeException ignored) { }
        }
    }
}
