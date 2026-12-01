package nie.translator.rtranslator.diagnostics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import nie.translator.rtranslator.diagnostics.experimental.ExperimentalEcapaSpokenLid;
import nie.translator.rtranslator.diagnostics.experimental.ExperimentalOmnilingualCtcRecognizer;
import nie.translator.rtranslator.diagnostics.experimental.ExperimentalWhisperMediumRecognizer;
import nie.translator.rtranslator.diagnostics.experimental.ExperimentalWhisperTinySpokenLid;
import nie.translator.rtranslator.diagnostics.experimental.HybridRoutingPolicy;

/** Input and output contain only explicitly provided non-private speech diagnostic data. */
final class SpeechDiagnosticProtocol {
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    static final int MAX_BYTES = 262144;
    static final int MAX_CASES = 100;
    static final String BACKEND_PRODUCTION_SMALL = "production_small";
    static final String BACKEND_EXPERIMENTAL_MEDIUM = ExperimentalWhisperMediumRecognizer.BACKEND_ID;
    static final String BACKEND_EXPERIMENTAL_OMNILINGUAL =
            ExperimentalOmnilingualCtcRecognizer.BACKEND_ID;
    static final String BACKEND_EXPERIMENTAL_HYBRID_MANUAL = "experimental_hybrid_manual";
    static final String BACKEND_EXPERIMENTAL_HYBRID_AUTO = "experimental_hybrid_auto";
    static final String BACKEND_EXPERIMENTAL_ECAPA_LID = ExperimentalEcapaSpokenLid.BACKEND_ID;
    static final String BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA = "experimental_hybrid_auto_ecapa";
    static final String BACKEND_EXPERIMENTAL_WHISPER_TINY_LID = ExperimentalWhisperTinySpokenLid.BACKEND_ID;
    static final String BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA_TINY = "experimental_hybrid_auto_ecapa_tiny";

    static String decode(byte[] bytes) throws CharacterCodingException {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("request_too_large");
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
    }

    static final class Request {
        final String asrBackend;
        final List<TestCase> cases;
        Request(String asrBackend, List<TestCase> cases) {
            this.asrBackend = asrBackend;
            this.cases = cases;
        }
    }

    static final class TestCase {
        final String id;
        final String mode; // single | auto
        final String language; // single mode
        final String language1; // auto mode
        final String language2; // auto mode
        final String referenceLanguage;
        final String referenceText;
        final String wav;

        TestCase(String id, String mode, String language, String language1, String language2,
                String referenceLanguage, String referenceText, String wav) {
            this.id = id;
            this.mode = mode;
            this.language = language;
            this.language1 = language1;
            this.language2 = language2;
            this.referenceLanguage = referenceLanguage;
            this.referenceText = referenceText;
            this.wav = wav;
        }
    }

    static final class Result {
        final String id;
        final String status;
        final String reference_language;
        final String detected_language;
        final String recognized_text;
        final Double audio_duration_ms;
        final Long preprocess_ms;
        final Long encoder_ms;
        final Long decoder_ms;
        final Long total_ms;
        final Double wer;
        final Double cer;
        final String phase;
        final String utterance_id;
        final String error;
        final String mode;
        final String asr_backend;
        final String routed_engine;
        final String lid_method;
        final Long lid_ms;
        final String routing_fallback;
        final Long engine_switch_ms;
        final Double whisper_confidence_margin;
        final Double lid_confidence;
        final String lid_global_top;
        final Boolean lid_abstained;

        Result(TestCase c, String status, String detectedLanguage, String recognizedText,
                Double audioDurationMs, Long preprocessMs, Long encoderMs, Long decoderMs, Long totalMs,
                Double wer, Double cer, String phase, String utteranceId, String error, String asrBackend) {
            this(c, status, detectedLanguage, recognizedText, audioDurationMs, preprocessMs, encoderMs,
                    decoderMs, totalMs, wer, cer, phase, utteranceId, error, asrBackend,
                    null, null, null, null, null, null, null, null, null);
        }

        Result(TestCase c, String status, String detectedLanguage, String recognizedText,
                Double audioDurationMs, Long preprocessMs, Long encoderMs, Long decoderMs, Long totalMs,
                Double wer, Double cer, String phase, String utteranceId, String error, String asrBackend,
                String routedEngine, String lidMethod, Long lidMs, String routingFallback,
                Long engineSwitchMs, Double whisperConfidenceMargin) {
            this(c, status, detectedLanguage, recognizedText, audioDurationMs, preprocessMs, encoderMs,
                    decoderMs, totalMs, wer, cer, phase, utteranceId, error, asrBackend,
                    routedEngine, lidMethod, lidMs, routingFallback, engineSwitchMs, whisperConfidenceMargin,
                    null, null, null);
        }

        Result(TestCase c, String status, String detectedLanguage, String recognizedText,
                Double audioDurationMs, Long preprocessMs, Long encoderMs, Long decoderMs, Long totalMs,
                Double wer, Double cer, String phase, String utteranceId, String error, String asrBackend,
                String routedEngine, String lidMethod, Long lidMs, String routingFallback,
                Long engineSwitchMs, Double whisperConfidenceMargin,
                Double lidConfidence, String lidGlobalTop, Boolean lidAbstained) {
            this.id = c.id;
            this.status = status;
            this.reference_language = c.referenceLanguage;
            this.detected_language = detectedLanguage;
            this.recognized_text = recognizedText;
            this.audio_duration_ms = audioDurationMs;
            this.preprocess_ms = preprocessMs;
            this.encoder_ms = encoderMs;
            this.decoder_ms = decoderMs;
            this.total_ms = totalMs;
            this.wer = wer;
            this.cer = cer;
            this.phase = phase;
            this.utterance_id = utteranceId;
            this.error = error;
            this.mode = c.mode;
            this.asr_backend = asrBackend;
            this.routed_engine = routedEngine;
            this.lid_method = lidMethod;
            this.lid_ms = lidMs;
            this.routing_fallback = routingFallback;
            this.engine_switch_ms = engineSwitchMs;
            this.whisper_confidence_margin = whisperConfidenceMargin;
            this.lid_confidence = lidConfidence;
            this.lid_global_top = lidGlobalTop;
            this.lid_abstained = lidAbstained;
        }
    }

    static boolean isHybridBackend(String backend) {
        return BACKEND_EXPERIMENTAL_HYBRID_MANUAL.equals(backend)
                || BACKEND_EXPERIMENTAL_HYBRID_AUTO.equals(backend)
                || BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA.equals(backend)
                || BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA_TINY.equals(backend);
    }

    static boolean isKnownBackend(String backend) {
        return BACKEND_PRODUCTION_SMALL.equals(backend)
                || BACKEND_EXPERIMENTAL_MEDIUM.equals(backend)
                || BACKEND_EXPERIMENTAL_OMNILINGUAL.equals(backend)
                || BACKEND_EXPERIMENTAL_ECAPA_LID.equals(backend)
                || BACKEND_EXPERIMENTAL_WHISPER_TINY_LID.equals(backend)
                || isHybridBackend(backend);
    }

    static Request parseRequest(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject() || !root.getAsJsonObject().has("non_private") ||
                !root.getAsJsonObject().get("non_private").isJsonPrimitive() ||
                !root.getAsJsonObject().getAsJsonPrimitive("non_private").isBoolean() ||
                !root.getAsJsonObject().get("non_private").getAsBoolean() || !root.getAsJsonObject().has("cases") ||
                !root.getAsJsonObject().get("cases").isJsonArray()) {
            throw new IllegalArgumentException("invalid_request");
        }
        JsonObject rootObj = root.getAsJsonObject();
        String backend = BACKEND_PRODUCTION_SMALL;
        if (rootObj.has("asr_backend")) {
            if (!rootObj.get("asr_backend").isJsonPrimitive() || !rootObj.getAsJsonPrimitive("asr_backend").isString()) {
                throw new IllegalArgumentException("invalid_asr_backend");
            }
            backend = rootObj.get("asr_backend").getAsString().toLowerCase(Locale.ROOT);
            if (!isKnownBackend(backend)) {
                throw new IllegalArgumentException("invalid_asr_backend");
            }
        }
        JsonArray cases = rootObj.getAsJsonArray("cases");
        if (cases.size() == 0 || cases.size() > MAX_CASES) throw new IllegalArgumentException("invalid_case_count");
        List<TestCase> parsed = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonElement item : cases) {
            if (!item.isJsonObject()) throw new IllegalArgumentException("invalid_case");
            JsonObject obj = item.getAsJsonObject();
            String id = string(obj, "id");
            if (!id.matches("[A-Za-z0-9_-]{1,64}") || !ids.add(id)) throw new IllegalArgumentException("invalid_id");
            String mode = string(obj, "mode").toLowerCase(Locale.ROOT);
            String referenceLanguage = string(obj, "reference_language");
            String referenceText = string(obj, "reference_text");
            String wav = string(obj, "wav");
            if (!language(referenceLanguage)) throw new IllegalArgumentException("invalid_languages");
            if (referenceText.trim().isEmpty() || referenceText.length() > 4000) {
                throw new IllegalArgumentException("invalid_reference_text");
            }
            if (!wav.matches("[A-Za-z0-9._-]{1,128}\\.wav")) throw new IllegalArgumentException("invalid_wav");
            if ("single".equals(mode)) {
                String language = string(obj, "language");
                if (!language(language)) throw new IllegalArgumentException("invalid_languages");
                if (BACKEND_EXPERIMENTAL_HYBRID_AUTO.equals(backend)
                        || BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA.equals(backend)
                        || BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA_TINY.equals(backend)) {
                    throw new IllegalArgumentException("invalid_mode");
                }
                parsed.add(new TestCase(id, mode, language, null, null, referenceLanguage, referenceText, wav));
            } else if ("auto".equals(mode)) {
                if (!obj.has("languages") || !obj.get("languages").isJsonArray()) {
                    throw new IllegalArgumentException("invalid_languages");
                }
                JsonArray languages = obj.getAsJsonArray("languages");
                if (languages.size() != 2) throw new IllegalArgumentException("invalid_languages");
                String language1 = languages.get(0).getAsString();
                String language2 = languages.get(1).getAsString();
                if (!language(language1) || !language(language2) || language1.equals(language2)) {
                    throw new IllegalArgumentException("invalid_languages");
                }
                // hybrid_manual is single-only; ecapa_lid supports both single (open) and auto (pair)
                if (BACKEND_EXPERIMENTAL_HYBRID_MANUAL.equals(backend)) {
                    throw new IllegalArgumentException("invalid_mode");
                }
                parsed.add(new TestCase(id, mode, null, language1, language2, referenceLanguage, referenceText, wav));
            } else {
                throw new IllegalArgumentException("invalid_mode");
            }
        }
        return new Request(backend, parsed);
    }

    /** @deprecated use parseRequest */
    static List<TestCase> parse(String json) {
        return parseRequest(json).cases;
    }

    private static String string(JsonObject o, String key) {
        JsonElement value = o.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("invalid_field");
        }
        return value.getAsString();
    }

    private static boolean language(String code) {
        return "fa".equals(code) || "fi".equals(code) || "en".equals(code);
    }

    static String encode(List<Result> results) {
        return encode(results, null, BACKEND_PRODUCTION_SMALL);
    }

    static String encode(List<Result> results, Long initializationMs) {
        return encode(results, initializationMs, BACKEND_PRODUCTION_SMALL);
    }

    static String encode(List<Result> results, Long initializationMs, String asrBackend) {
        JsonObject root = new JsonObject();
        String backend = asrBackend == null ? BACKEND_PRODUCTION_SMALL : asrBackend;
        if (BACKEND_EXPERIMENTAL_OMNILINGUAL.equals(backend)) {
            root.addProperty("methodology",
                    "omnilingual_ctc_greedy_blank0_no_whisper_language_tokens_detected_language_unavailable");
            root.addProperty("experimental_notes",
                    "omnilingual_ctc_300m_v2_int8_ort_only_no_language_conditioning_lid_unavailable");
        } else if (BACKEND_EXPERIMENTAL_HYBRID_MANUAL.equals(backend)) {
            root.addProperty("methodology",
                    "hybrid_manual_fa_omnilingual_else_whisper_small_script_fallback_only_after_omni");
            root.addProperty("experimental_notes",
                    "fa->" + HybridRoutingPolicy.ENGINE_OMNI + "; fi/en/other->" + HybridRoutingPolicy.ENGINE_SMALL
                            + "; sequential_omni_lazy_cache; production_unchanged");
        } else if (BACKEND_EXPERIMENTAL_HYBRID_AUTO.equals(backend)) {
            root.addProperty("methodology",
                    "hybrid_auto_whisper_dual_lid_then_fa_omnilingual_else_small_no_reference_routing");
            root.addProperty("experimental_notes",
                    "audio_lid=whisper_dual_confidence; text_lid_fasttext_lingua_not_used_for_routing;"
                            + "whisper_tiny_lid_not_downloaded; threshold_untuned_margin0");
        } else if (BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA.equals(backend)) {
            root.addProperty("methodology",
                    "hybrid_auto_ecapa_adaptive_short_lid_then_fa_omnilingual_else_small_abstain_whisper_dual");
            root.addProperty("experimental_notes",
                    "audio_lid=ecapa_voxlingua107_int8; full_pair_margin_logp=0.5_untuned;"
                            + "full_out_of_pair_prob_gap=0.15_untuned;"
                            + "short_adaptive_lt_3s_silence_rms=0.003_margin=0.5_oop_margin=1.0_cal_frozen;"
                            + "abstain->whisper_dual_then_route; no_reference_routing");
        } else if (BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA_TINY.equals(backend)) {
            root.addProperty("methodology",
                    "hybrid_auto_ecapa_then_tiny_lid_cascade_fa_omnilingual_else_small");
            root.addProperty("experimental_notes",
                    "cascade=ecapa_confident_else_whisper_tiny_lang_token;"
                            + "tiny_pair_margin_logit=0.15_untuned; both_uncertain->abstain_small;"
                            + "no_reference_routing; production_unchanged");
        } else if (BACKEND_EXPERIMENTAL_ECAPA_LID.equals(backend)) {
            root.addProperty("methodology",
                    "ecapa_voxlingua107_spoken_lid_only_no_asr");
            root.addProperty("experimental_notes",
                    "krut42_onnx_from_speechbrain_0253049; apache-2.0;"
                            + "short_adaptive_lt_3s_cal_frozen; full_thresholds_untuned");
        } else if (BACKEND_EXPERIMENTAL_WHISPER_TINY_LID.equals(backend)) {
            root.addProperty("methodology",
                    "whisper_tiny_multilingual_language_token_lid_only_no_asr");
            root.addProperty("experimental_notes",
                    "sherpa_onnx_whisper_tiny_int8; language_token_after_sot;"
                            + "pair_margin_logit=0.15_untuned; ort_only_no_sherpa_jni");
        } else {
            root.addProperty("methodology",
                    "auto_mode_uses_whisper_dual_language_confidence_only_not_full_walkietalkie_detectLanguage");
            if (BACKEND_EXPERIMENTAL_MEDIUM.equals(backend)) {
                root.addProperty("experimental_notes",
                        "medium_int8_sherpa_greedy_sequential_dual_not_drop_in_for_production_small_graphs");
            }
        }
        root.addProperty("asr_backend", backend);
        if (initializationMs != null) root.addProperty("initialization_ms", initializationMs);
        root.add("results", GSON.toJsonTree(results));
        return GSON.toJson(root);
    }

    private SpeechDiagnosticProtocol() {}
}
