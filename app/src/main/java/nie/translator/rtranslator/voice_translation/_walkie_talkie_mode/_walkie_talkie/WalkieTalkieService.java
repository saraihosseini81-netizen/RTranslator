/*
 * Copyright 2016 Luca Martino.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copyFile of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package nie.translator.rtranslator.voice_translation._walkie_talkie_mode._walkie_talkie;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;

import java.util.ArrayList;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.bluetooth.Message;
import nie.translator.rtranslator.bluetooth.Peer;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.tools.LanguageAwareTts;
import nie.translator.rtranslator.tools.ErrorCodes;
import nie.translator.rtranslator.tools.Tools;
import nie.translator.rtranslator.tools.gui.messages.GuiMessage;
import nie.translator.rtranslator.voice_translation.UtteranceTimingCoordinator;
import nie.translator.rtranslator.voice_translation.VoiceTranslationService;
import nie.translator.rtranslator.voice_translation.neural_networks.NeuralNetworkApiResult;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.Translator;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.EnhancedPersianAsrPolicy;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.ForcedLanguageAsrGuard;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.LiveAudioPipelineStats;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.OptionalOmnilingualCtcRecognizer;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.Recognizer;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.RecognizerListener;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.RecognizerMultiListener;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.Recorder;


public class WalkieTalkieService extends VoiceTranslationService {
    /** Pure wait before resuming paused TTS after silence; reduced from 500ms (idle delay). */
    private static final int TIME_BEFORE_REACTIVATING_TTS_AFTER_VOICE_END = 200;
    //properties
    /**
     * Passed into {@link Recognizer}, but the ONNX Whisper decoder currently selects tokens with
     * greedy argmax only ({@code Utils.getIndexOfLargest}); {@code beamSize} is unused. Keep 1 to
     * avoid implying unimplemented beam search.
     */
    public static final int SPEECH_BEAM_SIZE = 1;
    public static final int TRANSLATOR_BEAM_SIZE = 1;

    // commands
    public static final int CHANGE_FIRST_LANGUAGE = 22;
    public static final int CHANGE_SECOND_LANGUAGE = 23;
    public static final int GET_FIRST_LANGUAGE = 24;
    public static final int GET_SECOND_LANGUAGE = 25;
    public static final int START_MANUAL_RECOGNITION = 26;
    public static final int STOP_MANUAL_RECOGNITION = 27;
    public static final int START_RECOGNIZING_FIRST_LANGUAGE = 28;
    public static final int STOP_RECOGNIZING_FIRST_LANGUAGE = 29;
    public static final int START_RECOGNIZING_SECOND_LANGUAGE = 30;
    public static final int STOP_RECOGNIZING_SECOND_LANGUAGE = 31;
    public static final int START_RECOGNIZING_AUTO_LANGUAGE = 32;
    public static final int STOP_RECOGNIZING_AUTO_LANGUAGE = 33;
    public static final int SWAP_LANGUAGES = 34;
    // callbacks
    public static final int ON_FIRST_LANGUAGE = 22;
    public static final int ON_SECOND_LANGUAGE = 23;
    private RecognizerMultiListener speechRecognizerCallback;
    private RecognizerListener speechRecognizerSingleCallback;

    // objects
    private Translator translator;
    private Recognizer speechRecognizer;
    private CustomLocale firstLanguage;
    private CustomLocale secondLanguage;
    private final WalkieTalkieLanguageSession languageSession = new WalkieTalkieLanguageSession();
    private Translator.TranslateListener firstResultTranslateListener;
    private Translator.TranslateListener secondResultTranslateListener;
    private final Object optionalOmniLock = new Object();
    private OptionalOmnilingualCtcRecognizer optionalOmnilingualRecognizer;
    private boolean optionalOmniInitFailed;


    @Override
    public void onCreate() {
        super.onCreate();
        translator = ((Global) getApplication()).getTranslator();
        speechRecognizer = ((Global) getApplication()).getSpeechRecognizer();
        SharedPreferences sharedPreferences = this.getSharedPreferences("default", Context.MODE_PRIVATE);
        isAudioMute = !sharedPreferences.getBoolean("walkieTalkieAutoTTS", true);
        clientHandler = new Handler(new Handler.Callback() {
            @Override
            public boolean handleMessage(@NonNull android.os.Message message) {
                int command = message.getData().getInt("command", -1);
                if (command != -1) {
                    if (!WalkieTalkieService.super.executeCommand(command, message.getData())) {
                        switch (command) {
                            case START_SOUND: {
                                isAudioMute = false;
                                SharedPreferences sharedPreferences = WalkieTalkieService.this.getSharedPreferences("default", Context.MODE_PRIVATE);
                                SharedPreferences.Editor editor = sharedPreferences.edit();
                                editor.putBoolean("walkieTalkieAutoTTS", true);
                                editor.apply();
                                break;
                            }
                            case STOP_SOUND: {
                                isAudioMute = true;
                                SharedPreferences sharedPreferences = WalkieTalkieService.this.getSharedPreferences("default", Context.MODE_PRIVATE);
                                SharedPreferences.Editor editor = sharedPreferences.edit();
                                editor.putBoolean("walkieTalkieAutoTTS", false);
                                editor.apply();
                                if(ttsEngine != null) {
                                    ttsEngine.stop();
                                }
                                break;
                            }
                            case CHANGE_FIRST_LANGUAGE:
                                CustomLocale newFirstLanguage = (CustomLocale) message.getData().getSerializable("language");
                                if (newFirstLanguage != null && (firstLanguage == null || !firstLanguage.equals(newFirstLanguage))) {
                                    abortActiveUtteranceForLanguageChange();
                                    firstLanguage = newFirstLanguage;
                                }
                                break;
                            case CHANGE_SECOND_LANGUAGE:
                                CustomLocale newSecondLanguage = (CustomLocale) message.getData().getSerializable("language");
                                if (newSecondLanguage != null && (secondLanguage == null || !secondLanguage.equals(newSecondLanguage))) {
                                    abortActiveUtteranceForLanguageChange();
                                    secondLanguage = newSecondLanguage;
                                }
                                break;
                            case SWAP_LANGUAGES: {
                                if (firstLanguage != null && secondLanguage != null) {
                                    abortActiveUtteranceForLanguageChange();
                                    CustomLocale previousFirst = firstLanguage;
                                    firstLanguage = secondLanguage;
                                    secondLanguage = previousFirst;
                                }
                                break;
                            }
                            case GET_FIRST_LANGUAGE:
                                Bundle bundle = new Bundle();
                                bundle.putInt("callback", ON_FIRST_LANGUAGE);
                                bundle.putSerializable("language", firstLanguage);
                                WalkieTalkieService.super.notifyToClient(bundle);
                                break;
                            case GET_SECOND_LANGUAGE:
                                Bundle bundle2 = new Bundle();
                                bundle2.putInt("callback", ON_SECOND_LANGUAGE);
                                bundle2.putSerializable("language", secondLanguage);
                                WalkieTalkieService.super.notifyToClient(bundle2);
                                break;
                            case RECEIVE_TEXT:
                                String text = message.getData().getString("text", null);
                                if (text != null) {
                                    //we stop speech recognition
                                    stopVoiceRecorder();
                                    notifyMicDeactivated();   // we notify the client
                                    translator.detectLanguage(new NeuralNetworkApiResult(text), true, new CustomLocale[]{firstLanguage, secondLanguage}, new Translator.DetectLanguageListener() {
                                        @Override
                                        public void onDetectedText(final NeuralNetworkApiResult result) {
                                            // here the result returns with the same language as the text sent from the Fragment editText
                                            if (result.getLanguage().equalsLanguage(firstLanguage)) {
                                                translator.translate(result.getText(), firstLanguage, secondLanguage, TRANSLATOR_BEAM_SIZE, false, Global.RTranslatorMode.WALKIE_TALKIE_MODE, firstResultTranslateListener);
                                            } else {
                                                translator.translate(result.getText(), secondLanguage, firstLanguage, TRANSLATOR_BEAM_SIZE, false, Global.RTranslatorMode.WALKIE_TALKIE_MODE, secondResultTranslateListener);
                                            }
                                        }

                                        @Override
                                        public void onFailure(int[] reasons, long value) {
                                            WalkieTalkieService.super.notifyError(reasons,value);
                                        }
                                    });
                                }
                                break;
                            case START_MANUAL_RECOGNITION:
                                // Leave Automatic dual mode. Keep VAD available for continuous
                                // single-language listening; do not arm push-to-talk (VAD-off).
                                if (mVoiceRecorder != null) {
                                    mVoiceRecorder.stop();
                                    if (mVoiceRecorder.isManualMode()) {
                                        // Clear push-to-talk without auto-starting capture.
                                        mVoiceRecorder.setManualMode(false, false);
                                    }
                                }
                                isMicAutomatic = false;
                                Log.i("RTranslatorTiming", "capture_mode=manual_ui_idle vad=ready");
                                break;
                            case STOP_MANUAL_RECOGNITION:
                                if (manualRecognizingFirstLanguage || manualRecognizingSecondLanguage
                                        || manualRecognizingAutoLanguage) {
                                    if (mVoiceRecorder != null) {
                                        mVoiceRecorder.stop();
                                    }
                                    manualRecognizingFirstLanguage = false;
                                    manualRecognizingSecondLanguage = false;
                                    manualRecognizingAutoLanguage = false;
                                }
                                isMicAutomatic = true;
                                if (mVoiceRecorder != null) {
                                    if (mVoiceRecorder.isManualMode()) {
                                        mVoiceRecorder.setManualMode(false);
                                    } else {
                                        startVoiceRecorder();
                                    }
                                    holdAutomaticMicDuringTts();
                                }
                                Log.i("RTranslatorTiming", "capture_mode=automatic");
                                break;
                            case START_RECOGNIZING_FIRST_LANGUAGE:
                                if (!isMicAutomatic && !manualRecognizingFirstLanguage) {
                                    if (ttsEngine != null) ttsEngine.stop();
                                    // Only one recognition mode at a time.
                                    if (manualRecognizingSecondLanguage || manualRecognizingAutoLanguage) {
                                        if (mVoiceRecorder != null) mVoiceRecorder.stop();
                                        manualRecognizingSecondLanguage = false;
                                        manualRecognizingAutoLanguage = false;
                                    }
                                    manualRecognizingFirstLanguage = true;
                                    startContinuousLanguageCapture("manual_first");
                                }
                                break;
                            case STOP_RECOGNIZING_FIRST_LANGUAGE:
                                if (mVoiceRecorder != null) {
                                    mVoiceRecorder.stop();
                                }
                                manualRecognizingFirstLanguage = false;
                                Log.i("RTranslatorTiming", "capture_mode=manual_ui_idle side=first");
                                break;
                            case START_RECOGNIZING_SECOND_LANGUAGE:
                                if (!isMicAutomatic && !manualRecognizingSecondLanguage) {
                                    if (ttsEngine != null) ttsEngine.stop();
                                    if (manualRecognizingFirstLanguage || manualRecognizingAutoLanguage) {
                                        if (mVoiceRecorder != null) mVoiceRecorder.stop();
                                        manualRecognizingFirstLanguage = false;
                                        manualRecognizingAutoLanguage = false;
                                    }
                                    manualRecognizingSecondLanguage = true;
                                    startContinuousLanguageCapture("manual_second");
                                }
                                break;
                            case STOP_RECOGNIZING_SECOND_LANGUAGE:
                                if (mVoiceRecorder != null) {
                                    mVoiceRecorder.stop();
                                }
                                manualRecognizingSecondLanguage = false;
                                Log.i("RTranslatorTiming", "capture_mode=manual_ui_idle side=second");
                                break;
                            case START_RECOGNIZING_AUTO_LANGUAGE:
                                if (!isMicAutomatic && !manualRecognizingAutoLanguage) {
                                    if (ttsEngine != null) ttsEngine.stop();
                                    if (manualRecognizingFirstLanguage || manualRecognizingSecondLanguage) {
                                        if (mVoiceRecorder != null) mVoiceRecorder.stop();
                                        manualRecognizingFirstLanguage = false;
                                        manualRecognizingSecondLanguage = false;
                                    }
                                    manualRecognizingAutoLanguage = true;
                                    startContinuousLanguageCapture("manual_dual");
                                }
                                break;
                            case STOP_RECOGNIZING_AUTO_LANGUAGE:
                                if (mVoiceRecorder != null) {
                                    mVoiceRecorder.stop();
                                }
                                manualRecognizingAutoLanguage = false;
                                Log.i("RTranslatorTiming", "capture_mode=manual_ui_idle side=dual");
                                break;
                        }
                    }
                }
                return false;
            }
        });
        mVoiceCallback = new Recorder.SimpleCallback() {
            @Override
            public void onVoiceStart() {
                super.onVoiceStart();
                UtteranceTimingCoordinator.Trace trace = utteranceTiming.beginVoiceStart();
                if (firstLanguage != null && secondLanguage != null) {
                    languageSession.onUtteranceStart(
                            firstLanguage.getCode(),
                            secondLanguage.getCode(),
                            manualRecognizingFirstLanguage,
                            manualRecognizingSecondLanguage,
                            trace.id);
                }
                if(ttsEngine != null){
                    mainTTSHandler.removeCallbacksAndMessages(null);  //cancel an eventual delayed resume command
                    ttsEngine.pause();
                }
                // we notify the client
                WalkieTalkieService.super.notifyVoiceStart();
            }

            @Override
            public void onVoice(@NonNull float[] data, int size) {
                super.onVoice(data,size);
                if (!languageSession.shouldProcessCallback()) {
                    return;
                }
                String utteranceId = languageSession.getUtteranceId();
                String utteranceFirst = languageSession.getUtteranceFirstCode();
                String utteranceSecond = languageSession.getUtteranceSecondCode();
                Global app = (Global) getApplication();
                boolean enhanced = app.isEnhancedPersianSpeechRecognition();
                String mode = isMicAutomatic ? "automatic"
                        : (manualRecognizingAutoLanguage ? "manual_dual_continuous"
                        : (languageSession.isUtteranceManualFirst() || languageSession.isUtteranceManualSecond()
                        ? "manual_single_continuous" : "manual_single"));
                LiveAudioPipelineStats.Snapshot rawStats = LiveAudioPipelineStats.measure(data);
                // Trim long silence pads for Whisper as well as Omni — silence tails drive English hallucinations.
                LiveAudioPipelineStats.Trimmed prepared =
                        LiveAudioPipelineStats.trimSilence(data, LiveAudioPipelineStats.DEFAULT_TRIM_AMPLITUDE);
                final float[] asrAudio = prepared.samples != null ? prepared.samples : data;
                final LiveAudioPipelineStats.Snapshot stats = prepared.stats;
                if (!enhanced) {
                    closeOptionalOmnilingual();
                }
                if (languageSession.isUtteranceManualFirst()) {
                    String engine = EnhancedPersianAsrPolicy.engineFor(enhanced, true, utteranceFirst);
                    Log.i("RTranslatorTiming", "utterance_id=" + utteranceId
                            + " recognition_mode=" + mode + " asr_engine=" + engine
                            + " audio_ms=" + stats.durationMs + " peak=" + stats.peak
                            + " rms=" + stats.rms + " clips=" + stats.clipCount
                            + " raw_ms=" + rawStats.durationMs
                            + " trim_lead=" + stats.trimmedLeadingSamples
                            + " trim_trail=" + stats.trimmedTrailingSamples
                            + " audio_route=" + (audioRouter != null ? audioRouter.currentRoute() : "none"));
                    if (EnhancedPersianAsrPolicy.useOmnilingual(enhanced, true, utteranceFirst)) {
                        recognizeWithOptionalOmnilingual(asrAudio, utteranceFirst, utteranceSecond, true, utteranceId);
                    } else {
                        speechRecognizer.recognizeWithUtteranceId(asrAudio, SPEECH_BEAM_SIZE, utteranceFirst, utteranceId);
                    }
                } else if (languageSession.isUtteranceManualSecond()) {
                    String engine = EnhancedPersianAsrPolicy.engineFor(enhanced, true, utteranceSecond);
                    Log.i("RTranslatorTiming", "utterance_id=" + utteranceId
                            + " recognition_mode=" + mode + " asr_engine=" + engine
                            + " audio_ms=" + stats.durationMs + " peak=" + stats.peak
                            + " rms=" + stats.rms + " clips=" + stats.clipCount
                            + " raw_ms=" + rawStats.durationMs
                            + " trim_lead=" + stats.trimmedLeadingSamples
                            + " trim_trail=" + stats.trimmedTrailingSamples
                            + " audio_route=" + (audioRouter != null ? audioRouter.currentRoute() : "none"));
                    if (EnhancedPersianAsrPolicy.useOmnilingual(enhanced, true, utteranceSecond)) {
                        recognizeWithOptionalOmnilingual(asrAudio, utteranceSecond, utteranceFirst, false, utteranceId);
                    } else {
                        speechRecognizer.recognizeWithUtteranceId(asrAudio, SPEECH_BEAM_SIZE, utteranceSecond, utteranceId);
                    }
                } else {
                    // automatic or manual dual: production Whisper Small only (never auto-hybrid)
                    Log.i("RTranslatorTiming", "utterance_id=" + utteranceId
                            + " recognition_mode=" + mode
                            + " asr_engine=" + EnhancedPersianAsrPolicy.ENGINE_SMALL
                            + " enhanced_pref=" + enhanced
                            + " audio_ms=" + stats.durationMs + " peak=" + stats.peak
                            + " rms=" + stats.rms + " clips=" + stats.clipCount
                            + " raw_ms=" + rawStats.durationMs
                            + " audio_route=" + (audioRouter != null ? audioRouter.currentRoute() : "none"));
                    speechRecognizer.recognizeWithUtteranceId(asrAudio, SPEECH_BEAM_SIZE, utteranceFirst, utteranceSecond, utteranceId);
                }
            }

            @Override
            public void onVoiceEnd() {
                super.onVoiceEnd();
                lastVoiceEndElapsed = SystemClock.elapsedRealtime();
                String utteranceId = languageSession.getUtteranceId();
                utteranceTiming.markVoiceEnd(utteranceId);
                Log.i("RTranslatorTiming", "utterance_id=" + utteranceId
                        + " stage=voice_end audio_route="
                        + (audioRouter != null ? audioRouter.currentRoute() : "none"));
                // we notify the client
                WalkieTalkieService.super.notifyVoiceEnd();
                // we resume tts after a delay, in case the user has not done speaking
                mainTTSHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if(ttsEngine != null) ttsEngine.resume();
                    }
                }, TIME_BEFORE_REACTIVATING_TTS_AFTER_VOICE_END);
            }

            @Override
            public void onVolumeLevel(float volumeLevel) {
                super.onVolumeLevel(volumeLevel);
                // we notify the client
                WalkieTalkieService.super.notifyVolumeLevel(volumeLevel);
            }
        };
        speechRecognizerCallback = new RecognizerMultiListener() {
            @Override
            public void onSpeechRecognizedResult(String text1, String languageCode1, double confidenceScore1, String text2, String languageCode2, double confidenceScore2) {
                onSpeechRecognizedResult(text1, languageCode1, confidenceScore1, text2, languageCode2, confidenceScore2,
                        languageSession.getUtteranceId());
            }

            @Override
            public void onSpeechRecognizedResult(String text1, String languageCode1, double confidenceScore1,
                                                 String text2, String languageCode2, double confidenceScore2,
                                                 String utteranceId) {
                if (!languageSession.shouldProcessCallback(utteranceId)) {
                    return;
                }
                utteranceTiming.mark(utteranceId, UtteranceTimingCoordinator.Stage.ASR_DONE);
                NeuralNetworkApiResult firstResult = new NeuralNetworkApiResult(text1, confidenceScore1, true);
                NeuralNetworkApiResult secondResult = new NeuralNetworkApiResult(text2, confidenceScore2, true);
                compareResults(firstResult, secondResult);
                // Keep manualRecognizingAutoLanguage until the user stops listening so further
                // manual segments are not discarded while the recorder is still in manual mode.
            }

            @Override
            public void onError(int[] reasons, long value) {
                // Do not clear manual listening flags here; the user may still be holding the mic.
                recoverMicIfIdle();
            }
        };
        speechRecognizerSingleCallback = new RecognizerListener() {
            @Override
            public void onSpeechRecognizedResult(String text, String languageCode, double confidenceScore, boolean isFinal) {
                onSpeechRecognizedResult(text, languageCode, confidenceScore, isFinal, languageSession.getUtteranceId());
            }

            @Override
            public void onSpeechRecognizedResult(String text, String languageCode, double confidenceScore,
                                                 boolean isFinal, String utteranceId) {
                if (!languageSession.shouldProcessCallback(utteranceId)) {
                    return;
                }
                utteranceTiming.mark(utteranceId, UtteranceTimingCoordinator.Stage.ASR_DONE);
                CustomLocale utteranceFirst = resolveUtteranceLocale(languageSession.getUtteranceFirstCode(), firstLanguage);
                CustomLocale utteranceSecond = resolveUtteranceLocale(languageSession.getUtteranceSecondCode(), secondLanguage);
                if (languageSession.isUtteranceManualFirst()) {
                    if (ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump(text, utteranceFirst.getCode())) {
                        Log.i("RTranslatorTiming", "utterance_id=" + utteranceId
                                + " asr_reject=wrong_language_english_dump forced_lang=" + utteranceFirst.getCode());
                        recoverMicIfIdle();
                        return;
                    }
                    translate(text, utteranceFirst, utteranceSecond, TRANSLATOR_BEAM_SIZE, false, firstResultTranslateListener);
                } else if (languageSession.isUtteranceManualSecond()) {
                    if (ForcedLanguageAsrGuard.isLikelyWrongLanguageEnglishDump(text, utteranceSecond.getCode())) {
                        Log.i("RTranslatorTiming", "utterance_id=" + utteranceId
                                + " asr_reject=wrong_language_english_dump forced_lang=" + utteranceSecond.getCode());
                        recoverMicIfIdle();
                        return;
                    }
                    translate(text, utteranceSecond, utteranceFirst, TRANSLATOR_BEAM_SIZE, false, secondResultTranslateListener);
                }
                // Keep manual language flags until STOP_RECOGNIZING_* so consecutive segments
                // while the side mic is still armed continue to be recognized.
            }

            @Override
            public void onError(int[] reasons, long value) {
                notifyMicActivated();
            }
        };
        firstResultTranslateListener = new Translator.TranslateListener() {
            @Override
            public void onInferenceDuration(long durationMs) {
                String utteranceId = languageSession.getUtteranceId();
                utteranceTiming.mark(utteranceId, UtteranceTimingCoordinator.Stage.TRANSLATION_DONE, durationMs);
            }

            @Override
            public void onTranslatedText(String textToTranslate, String translatedText, String[] synonyms, long resultID, boolean isFinal, ResultType resultType, CustomLocale inputLanguage, CustomLocale outputLanguage) {
                String utteranceId = languageSession.getUtteranceId();
                if (isFinal && utteranceId != null) {
                    utteranceTiming.bindResultId(utteranceId, resultID);
                }
                ((Global) getApplication()).getTTSLanguages(true, new Global.GetLocalesListListener() {
                    @Override
                    public void onSuccess(ArrayList<CustomLocale> ttsLanguages) {
                        GuiMessage message = new GuiMessage(new Message(textToTranslate, WalkieTalkieService.this, translatedText), inputLanguage, outputLanguage, resultID, true, isFinal);
                        if(isFinal && (LanguageAwareTts.isPersian(outputLanguage) || CustomLocale.containsLanguage(ttsLanguages, outputLanguage)) && !isAudioMute) {
                            speak(message, outputLanguage);
                        }
                        WalkieTalkieService.super.notifyMessage(message);
                        // we save every new message in the exchanged messages so that the fragment can restore them
                        WalkieTalkieService.super.addOrUpdateMessage(message);
                        //if the tts is not active we restart the mic here
                        if(isFinal && (ttsEngine == null || !(LanguageAwareTts.isPersian(outputLanguage) || CustomLocale.containsLanguage(ttsLanguages, outputLanguage)) || !ttsEngine.isActive() || isAudioMute)){
                            recoverMicIfIdle();
                        }
                    }

                    @Override
                    public void onFailure(int[] reasons, long value) {
                        GuiMessage message = new GuiMessage(new Message(textToTranslate, WalkieTalkieService.this, translatedText), inputLanguage, outputLanguage, resultID, true, isFinal);
                        if (isFinal && LanguageAwareTts.isPersian(outputLanguage) && !isAudioMute) speak(message, outputLanguage);
                        WalkieTalkieService.super.notifyMessage(message);
                        // we save every new message in the exchanged messages so that the fragment can restore them
                        WalkieTalkieService.super.addOrUpdateMessage(message);
                        //we restart the mic here
                        if (!(isFinal && LanguageAwareTts.isPersian(outputLanguage) && !isAudioMute && ttsEngine != null && ttsEngine.isActive())) recoverMicIfIdle();
                    }
                });
            }

            @Override
            public void onFailure(int[] reasons, long value) {
                WalkieTalkieService.super.notifyError(reasons,value);
                //if the tts is not active we restart the mic here
                recoverMicIfIdle();
            }
        };
        secondResultTranslateListener = new Translator.TranslateListener() {
            @Override
            public void onInferenceDuration(long durationMs) {
                String utteranceId = languageSession.getUtteranceId();
                utteranceTiming.mark(utteranceId, UtteranceTimingCoordinator.Stage.TRANSLATION_DONE, durationMs);
            }

            @Override
            public void onTranslatedText(String textToTranslate, String translatedText, String[] synonyms, long resultID, boolean isFinal, ResultType resultType, CustomLocale inputLanguage, CustomLocale outputLanguage) {
                String utteranceId = languageSession.getUtteranceId();
                if (isFinal && utteranceId != null) {
                    utteranceTiming.bindResultId(utteranceId, resultID);
                }
                ((Global) getApplication()).getTTSLanguages(true, new Global.GetLocalesListListener() {
                    @Override
                    public void onSuccess(ArrayList<CustomLocale> ttsLanguages) {
                        GuiMessage message = new GuiMessage(new Message(textToTranslate, WalkieTalkieService.this, translatedText), inputLanguage, outputLanguage, resultID, false, isFinal);
                        if(isFinal && (LanguageAwareTts.isPersian(outputLanguage) || CustomLocale.containsLanguage(ttsLanguages, outputLanguage)) && !isAudioMute) {
                            speak(message, outputLanguage);
                        }
                        WalkieTalkieService.super.notifyMessage(message);
                        // we save every new message in the exchanged messages so that the fragment can restore them
                        WalkieTalkieService.super.addOrUpdateMessage(message);
                        //if the tts is not active we restart the mic here
                        if(isFinal && (ttsEngine == null || !(LanguageAwareTts.isPersian(outputLanguage) || CustomLocale.containsLanguage(ttsLanguages, outputLanguage)) || !ttsEngine.isActive() || isAudioMute)){
                            recoverMicIfIdle();
                        }
                    }

                    @Override
                    public void onFailure(int[] reasons, long value) {
                        GuiMessage message = new GuiMessage(new Message(textToTranslate, WalkieTalkieService.this, translatedText), inputLanguage, outputLanguage, resultID, false, isFinal);
                        if (isFinal && LanguageAwareTts.isPersian(outputLanguage) && !isAudioMute) speak(message, outputLanguage);
                        WalkieTalkieService.super.notifyMessage(message);
                        // we save every new message in the exchanged messages so that the fragment can restore them
                        WalkieTalkieService.super.addOrUpdateMessage(message);
                        //we restart the mic here
                        if (!(isFinal && LanguageAwareTts.isPersian(outputLanguage) && !isAudioMute && ttsEngine != null && ttsEngine.isActive())) recoverMicIfIdle();
                    }
                });
            }

            @Override
            public void onFailure(int[] reasons, long value) {
                WalkieTalkieService.super.notifyError(reasons,value);
                //if the tts is not active we restart the mic here
                recoverMicIfIdle();
            }
        };
        //voice recorder initialization
        initializeVoiceRecorder();
    }

    public void initializeVoiceRecorder(){
        if (Tools.hasPermissions(this, Global.REQUIRED_PERMISSIONS_VOICE)) {
            // Enable headset HFP/SCO routing (same path as Conversation). This is audio I/O
            // routing, not BluetoothCommunicator phone-to-phone messaging.
            Global global = (Global) getApplication();
            super.mVoiceRecorder = new Recorder(global, true, mVoiceCallback, null, global.getVad());
            refreshAudioRoute();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        int startType = super.onStartCommand(intent, flags, startId);
        final CustomLocale finalFirstLanguage = this.firstLanguage;
        final CustomLocale finalSecondLanguage = this.secondLanguage;

        //getGroup the languages
        firstLanguage = (CustomLocale) intent.getSerializableExtra("firstLanguage");
        secondLanguage = (CustomLocale) intent.getSerializableExtra("secondLanguage");

        if(finalFirstLanguage==null || finalSecondLanguage==null ) {  //se è il primo avvio
            //we attach the speech recognition callbacks
            speechRecognizer.addMultiCallback(speechRecognizerCallback);
            speechRecognizer.addCallback(speechRecognizerSingleCallback);
            speechRecognizer.setUtteranceTimingListener((utteranceId, preprocessMs, encoderMs, decoderMs) -> {
                utteranceTiming.mark(utteranceId, UtteranceTimingCoordinator.Stage.AUDIO_PREPROCESS, preprocessMs);
                utteranceTiming.mark(utteranceId, UtteranceTimingCoordinator.Stage.ASR_ENCODER, encoderMs);
                utteranceTiming.mark(utteranceId, UtteranceTimingCoordinator.Stage.ASR_DECODER, decoderMs);
            });
        }
        return startType;
    }

    @Override
    public void onDestroy() {
        Log.i("walkieTalkie", "WalkieTalkie service destroyed");
        //disconnect speechRecognizerCallback
        speechRecognizer.removeMultiCallback(speechRecognizerCallback);
        speechRecognizer.removeCallback(speechRecognizerSingleCallback);
        speechRecognizer.setUtteranceTimingListener(null);
        // Stop recognizer
        speechRecognizer.stop();
        closeOptionalOmnilingual();
        super.onDestroy();
    }

    /** Start VAD-driven continuous capture for an armed single-language (or dual-manual) mode. */
    private void startContinuousLanguageCapture(String side) {
        if (mVoiceRecorder == null) {
            initializeVoiceRecorder();
        }
        if (mVoiceRecorder == null) return;
        if (mVoiceRecorder.isManualMode()) {
            // Ensure Silero VAD is active for automatic end-of-speech.
            mVoiceRecorder.setManualMode(false);
        } else {
            mVoiceRecorder.start();
        }
        Log.i("RTranslatorTiming", "capture_mode=" + side + " vad=continuous");
    }

    /**
     * Manual Persian only when the optional setting is enabled. Falls back to Whisper Small on
     * missing model, init failure, empty transcript, or unexpected Latin-only dump.
     */
    private void recognizeWithOptionalOmnilingual(float[] data, String sourceCode, String targetCode,
                                                  boolean firstSide, String utteranceId) {
        // Caller already silence-trims for Whisper/Omni; measure without a second aggressive trim.
        final float[] audio = data;
        final LiveAudioPipelineStats.Snapshot stats = LiveAudioPipelineStats.measure(data);
        final CustomLocale source = resolveUtteranceLocale(sourceCode, firstSide ? firstLanguage : secondLanguage);
        final CustomLocale target = resolveUtteranceLocale(targetCode, firstSide ? secondLanguage : firstLanguage);
        new Thread(() -> {
            try {
                OptionalOmnilingualCtcRecognizer omni = ensureOptionalOmnilingual();
                if (omni == null) {
                    Log.i("RTranslatorTiming", "utterance_id=" + utteranceId
                            + " asr_engine=" + EnhancedPersianAsrPolicy.ENGINE_SMALL
                            + " fallback_reason=omni_unavailable"
                            + " audio_ms=" + stats.durationMs + " peak=" + stats.peak + " rms=" + stats.rms
                            + " trim_lead=" + stats.trimmedLeadingSamples
                            + " trim_trail=" + stats.trimmedTrailingSamples);
                    speechRecognizer.recognizeWithUtteranceId(audio, SPEECH_BEAM_SIZE, sourceCode, utteranceId);
                    return;
                }
                long wallStart = SystemClock.elapsedRealtime();
                OptionalOmnilingualCtcRecognizer.Hypothesis hyp = omni.recognize(audio, sourceCode);
                long wallMs = SystemClock.elapsedRealtime() - wallStart;
                String text = hyp != null ? hyp.text : null;
                if (hyp != null && hyp.timing != null) {
                    utteranceTiming.mark(utteranceId != null ? utteranceId : hyp.timing.utteranceId,
                            UtteranceTimingCoordinator.Stage.AUDIO_PREPROCESS, hyp.timing.preprocessMs);
                    utteranceTiming.mark(utteranceId != null ? utteranceId : hyp.timing.utteranceId,
                            UtteranceTimingCoordinator.Stage.ASR_ENCODER, hyp.timing.encoderMs);
                    utteranceTiming.mark(utteranceId != null ? utteranceId : hyp.timing.utteranceId,
                            UtteranceTimingCoordinator.Stage.ASR_DECODER, hyp.timing.decoderMs);
                }
                boolean empty = text == null || text.trim().isEmpty();
                boolean latinDump = !empty && unexpectedPersianOmniTranscript(text);
                if (empty || latinDump) {
                    String reason = empty ? "omni_empty" : "omni_latin_dump";
                    Log.i("RTranslatorTiming", "utterance_id=" + utteranceId
                            + " asr_engine=" + EnhancedPersianAsrPolicy.ENGINE_SMALL
                            + " fallback_reason=" + reason
                            + " omni_wall_ms=" + wallMs
                            + " audio_ms=" + stats.durationMs + " peak=" + stats.peak + " rms=" + stats.rms
                            + " clips=" + stats.clipCount
                            + " trim_lead=" + stats.trimmedLeadingSamples
                            + " trim_trail=" + stats.trimmedTrailingSamples);
                    // Sequential Omni-then-Whisper is the measured cause of delayed manual finalization.
                    speechRecognizer.recognizeWithUtteranceId(audio, SPEECH_BEAM_SIZE, sourceCode, utteranceId);
                    return;
                }
                Log.i("RTranslatorTiming", "utterance_id=" + utteranceId
                        + " asr_engine=" + EnhancedPersianAsrPolicy.ENGINE_OMNI
                        + " omni_wall_ms=" + wallMs
                        + " audio_ms=" + stats.durationMs + " peak=" + stats.peak + " rms=" + stats.rms
                        + " clips=" + stats.clipCount
                        + " trim_lead=" + stats.trimmedLeadingSamples
                        + " trim_trail=" + stats.trimmedTrailingSamples);
                utteranceTiming.mark(utteranceId, UtteranceTimingCoordinator.Stage.ASR_DONE);
                Translator.TranslateListener listener = firstSide
                        ? firstResultTranslateListener : secondResultTranslateListener;
                translate(text, source, target, TRANSLATOR_BEAM_SIZE, false, listener);
            } catch (Exception e) {
                Log.w("walkieTalkie", "optional_omni_error_fallback_small", e);
                Log.i("RTranslatorTiming", "utterance_id=" + utteranceId
                        + " asr_engine=" + EnhancedPersianAsrPolicy.ENGINE_SMALL
                        + " fallback_reason=omni_exception");
                optionalOmniInitFailed = true;
                closeOptionalOmnilingual();
                speechRecognizer.recognizeWithUtteranceId(audio, SPEECH_BEAM_SIZE, sourceCode, utteranceId);
            }
        }, "optional-omni-asr").start();
    }

    private OptionalOmnilingualCtcRecognizer ensureOptionalOmnilingual() {
        synchronized (optionalOmniLock) {
            if (optionalOmniInitFailed) return null;
            if (optionalOmnilingualRecognizer != null) return optionalOmnilingualRecognizer;
            try {
                if (!OptionalOmnilingualCtcRecognizer.isModelPresent(this)) {
                    optionalOmniInitFailed = true;
                    return null;
                }
                optionalOmnilingualRecognizer = new OptionalOmnilingualCtcRecognizer(this);
                return optionalOmnilingualRecognizer;
            } catch (Exception e) {
                optionalOmniInitFailed = true;
                optionalOmnilingualRecognizer = null;
                return null;
            }
        }
    }

    private void closeOptionalOmnilingual() {
        synchronized (optionalOmniLock) {
            if (optionalOmnilingualRecognizer != null) {
                try { optionalOmnilingualRecognizer.close(); } catch (Exception ignored) { }
                optionalOmnilingualRecognizer = null;
            }
        }
    }

    /** Safety fallback after Omnilingual for Persian: Latin-dominant dump without Arabic letters. */
    private static boolean unexpectedPersianOmniTranscript(String text) {
        return ForcedLanguageAsrGuard.unexpectedPersianLatinDump(text);
    }

    private void compareResults(NeuralNetworkApiResult firstResult, NeuralNetworkApiResult secondResult) {
        if (!languageSession.shouldProcessCallback()) {
            return;
        }
        final CustomLocale utteranceFirst = resolveUtteranceLocale(languageSession.getUtteranceFirstCode(), firstLanguage);
        final CustomLocale utteranceSecond = resolveUtteranceLocale(languageSession.getUtteranceSecondCode(), secondLanguage);
        if(isMetaText(firstResult.getText()) && !isMetaText(secondResult.getText())){
            translate(secondResult.getText(), utteranceSecond, utteranceFirst, TRANSLATOR_BEAM_SIZE, false, secondResultTranslateListener);
            return;
        }
        if(isMetaText(secondResult.getText()) && !isMetaText(firstResult.getText())){
            translate(firstResult.getText(), utteranceFirst, utteranceSecond, TRANSLATOR_BEAM_SIZE, false, firstResultTranslateListener);
            return;
        }
        utteranceTiming.mark(languageSession.getUtteranceId(), UtteranceTimingCoordinator.Stage.LID);
        translator.detectLanguage(firstResult, secondResult, false, new CustomLocale[]{utteranceFirst, utteranceSecond}, new Translator.DetectMultiLanguageListener() {
            @Override
            public void onDetectedText(NeuralNetworkApiResult firstResult, NeuralNetworkApiResult secondResult, int message) {
                if (!languageSession.shouldProcessCallback()) {
                    return;
                }
                if (message == ErrorCodes.BOTH_RESULTS_SUCCESS){  // if both results languages were found
                    if (firstResult.getLanguage().equalsLanguage(utteranceFirst)) {
                        if (secondResult.getLanguage().equalsLanguage(utteranceSecond)) {  // if both have recognized their respective language
                            compareResultsConfidence(firstResult, secondResult, utteranceFirst, utteranceSecond);
                        } else {  // if only the first result language is recognized
                            translate(firstResult.getText(), utteranceFirst, utteranceSecond, TRANSLATOR_BEAM_SIZE, false, firstResultTranslateListener);
                        }
                    } else {
                        if (secondResult.getLanguage().equalsLanguage(utteranceSecond)) {  // if only the second result language is recognized

                            translate(secondResult.getText(), utteranceSecond, utteranceFirst, TRANSLATOR_BEAM_SIZE, false, secondResultTranslateListener);
                        } else {  // if neither of them recognized his language but another (or none)
                            compareResultsConfidence(firstResult, secondResult, utteranceFirst, utteranceSecond);
                        }
                    }
                }else if(message == ErrorCodes.SECOND_RESULT_FAIL){  // if only the first result language was found
                    translate(firstResult.getText(), utteranceFirst, utteranceSecond, TRANSLATOR_BEAM_SIZE, false, firstResultTranslateListener);
                }else if(message == ErrorCodes.FIRST_RESULT_FAIL){   // if only the second result language was found
                    translate(secondResult.getText(), utteranceSecond, utteranceFirst, TRANSLATOR_BEAM_SIZE, false, secondResultTranslateListener);
                }
                // if both results languages were not found the onFailure method is called
            }

            @Override
            public void onFailure(int[] reasons, long value) {  // if both results languages were not found
                if (!languageSession.shouldProcessCallback()) {
                    return;
                }
                compareResultsConfidence(firstResult, secondResult, utteranceFirst, utteranceSecond);
            }
        });
    }

    private void translate(final String textToTranslate, final CustomLocale languageInput, final CustomLocale languageOutput, int beamSize, boolean saveResults, final Translator.TranslateListener responseListener){
        if(!isMetaText(textToTranslate)) {
            utteranceTiming.mark(languageSession.getUtteranceId(), UtteranceTimingCoordinator.Stage.TRANSLATION_INIT);
            translator.translate(textToTranslate, languageInput, languageOutput, beamSize, saveResults, Global.RTranslatorMode.WALKIE_TALKIE_MODE, responseListener);
        }else{
            Log.i("walkieTalkie", "Skipped meta text");
            //we restart the mic here
            recoverMicIfIdle();
        }
    }

    private void compareResultsConfidence(NeuralNetworkApiResult firstResult, NeuralNetworkApiResult secondResult,
            CustomLocale utteranceFirst, CustomLocale utteranceSecond) {
        if (firstResult.getConfidenceScore() >= secondResult.getConfidenceScore()) {
            translate(firstResult.getText(), utteranceFirst, utteranceSecond, TRANSLATOR_BEAM_SIZE, false, firstResultTranslateListener);
        } else {
            translate(secondResult.getText(), utteranceSecond, utteranceFirst, TRANSLATOR_BEAM_SIZE, false, secondResultTranslateListener);
        }
    }

    private void abortActiveUtteranceForLanguageChange() {
        languageSession.onLanguagesChanged();
        boolean wasManualListening = manualRecognizingFirstLanguage
                || manualRecognizingSecondLanguage
                || manualRecognizingAutoLanguage;
        if (wasManualListening) {
            manualRecognizingFirstLanguage = false;
            manualRecognizingSecondLanguage = false;
            manualRecognizingAutoLanguage = false;
        }
        if (mVoiceRecorder != null && mVoiceRecorder.isRecording()) {
            mVoiceRecorder.stopRecording();
        }
        // Automatic resumes via recoverMicIfIdle; continuous language mics were disarmed above
        // and require a new tap after the swap (stale callbacks discarded by languageSession).
        recoverMicIfIdle();
    }

    private static CustomLocale resolveUtteranceLocale(String code, CustomLocale fallback) {
        if (code == null || code.isEmpty()) {
            return fallback;
        }
        if (fallback != null && code.equalsIgnoreCase(fallback.getCode())) {
            return fallback;
        }
        return CustomLocale.getInstance(code);
    }

    public static class WalkieTalkieServiceCommunicator extends VoiceTranslationServiceCommunicator {
        private ArrayList<LanguageListener> firstLanguageListeners = new ArrayList<>();
        private ArrayList<LanguageListener> secondLanguageListeners = new ArrayList<>();

        public WalkieTalkieServiceCommunicator(int id) {
            super(id);
            super.serviceHandler = new Handler(new Handler.Callback() {
                @Override
                public boolean handleMessage(@NonNull android.os.Message msg) {
                    msg.getData().setClassLoader(Peer.class.getClassLoader());
                    int callbackMessage = msg.getData().getInt("callback", -1);
                    Bundle data= msg.getData();
                    if(!executeCallback(callbackMessage,data)){
                        switch (callbackMessage){
                            case ON_FIRST_LANGUAGE:{
                                CustomLocale language = (CustomLocale) data.getSerializable("language");
                                while (!firstLanguageListeners.isEmpty()) {
                                    firstLanguageListeners.remove(0).onLanguage(language);
                                }
                                break;
                            }
                            case ON_SECOND_LANGUAGE:{
                                CustomLocale language = (CustomLocale) data.getSerializable("language");
                                while (!secondLanguageListeners.isEmpty()) {
                                    secondLanguageListeners.remove(0).onLanguage(language);
                                }
                                break;
                            }
                        }
                    }
                    return true;
                }
            });
        }

        public void getFirstLanguage(LanguageListener responseListener){
            firstLanguageListeners.add(responseListener);
            if (firstLanguageListeners.size() == 1) {
                Bundle bundle = new Bundle();
                bundle.putInt("command", GET_FIRST_LANGUAGE);
                super.sendToService(bundle);
            }
        }

        public void getSecondLanguage(LanguageListener responseListener){
            secondLanguageListeners.add(responseListener);
            if (secondLanguageListeners.size() == 1) {
                Bundle bundle = new Bundle();
                bundle.putInt("command", GET_SECOND_LANGUAGE);
                super.sendToService(bundle);
            }
        }

        public void changeFirstLanguage(CustomLocale language) {
            Bundle bundle = new Bundle();
            bundle.putInt("command", WalkieTalkieService.CHANGE_FIRST_LANGUAGE);
            bundle.putSerializable("language", language);
            super.sendToService(bundle);
        }

        public void changeSecondLanguage(CustomLocale language) {
            Bundle bundle = new Bundle();
            bundle.putInt("command", WalkieTalkieService.CHANGE_SECOND_LANGUAGE);
            bundle.putSerializable("language", language);
            super.sendToService(bundle);
        }

        public void swapLanguages() {
            Bundle bundle = new Bundle();
            bundle.putInt("command", WalkieTalkieService.SWAP_LANGUAGES);
            super.sendToService(bundle);
        }

        public void startManualRecognition() {
            Bundle bundle = new Bundle();
            bundle.putInt("command", START_MANUAL_RECOGNITION);
            super.sendToService(bundle);
        }

        public void stopManualRecognition() {
            Bundle bundle = new Bundle();
            bundle.putInt("command", STOP_MANUAL_RECOGNITION);
            super.sendToService(bundle);
        }

        public void startRecognizingFirstLanguage() {
            Bundle bundle = new Bundle();
            bundle.putInt("command", START_RECOGNIZING_FIRST_LANGUAGE);
            super.sendToService(bundle);
        }

        public void stopRecognizingFirstLanguage() {
            Bundle bundle = new Bundle();
            bundle.putInt("command", STOP_RECOGNIZING_FIRST_LANGUAGE);
            super.sendToService(bundle);
        }

        public void startRecognizingSecondLanguage() {
            Bundle bundle = new Bundle();
            bundle.putInt("command", START_RECOGNIZING_SECOND_LANGUAGE);
            super.sendToService(bundle);
        }

        public void stopRecognizingSecondLanguage() {
            Bundle bundle = new Bundle();
            bundle.putInt("command", STOP_RECOGNIZING_SECOND_LANGUAGE);
            super.sendToService(bundle);
        }

        public void startRecognizingAutoLanguage() {
            Bundle bundle = new Bundle();
            bundle.putInt("command", START_RECOGNIZING_AUTO_LANGUAGE);
            super.sendToService(bundle);
        }

        public void stopRecognizingAutoLanguage() {
            Bundle bundle = new Bundle();
            bundle.putInt("command", STOP_RECOGNIZING_AUTO_LANGUAGE);
            super.sendToService(bundle);
        }
    }

    public interface LanguageListener{
        void onLanguage(CustomLocale language);
    }
}
