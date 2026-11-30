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

/** Input and output contain only explicitly provided non-private speech diagnostic data. */
final class SpeechDiagnosticProtocol {
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    static final int MAX_BYTES = 262144;
    /** Bounded batch size for sequential device runs (benchmarks may use multiple batches). */
    static final int MAX_CASES = 100;

    static String decode(byte[] bytes) throws CharacterCodingException {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("request_too_large");
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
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

        Result(TestCase c, String status, String detectedLanguage, String recognizedText,
                Double audioDurationMs, Long preprocessMs, Long encoderMs, Long decoderMs, Long totalMs,
                Double wer, Double cer, String phase, String utteranceId, String error) {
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
        }
    }

    static List<TestCase> parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject() || !root.getAsJsonObject().has("non_private") ||
                !root.getAsJsonObject().get("non_private").isJsonPrimitive() ||
                !root.getAsJsonObject().getAsJsonPrimitive("non_private").isBoolean() ||
                !root.getAsJsonObject().get("non_private").getAsBoolean() || !root.getAsJsonObject().has("cases") ||
                !root.getAsJsonObject().get("cases").isJsonArray()) {
            throw new IllegalArgumentException("invalid_request");
        }
        JsonArray cases = root.getAsJsonObject().getAsJsonArray("cases");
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
                parsed.add(new TestCase(id, mode, null, language1, language2, referenceLanguage, referenceText, wav));
            } else {
                throw new IllegalArgumentException("invalid_mode");
            }
        }
        return parsed;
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
        return encode(results, null);
    }

    static String encode(List<Result> results, Long initializationMs) {
        JsonObject root = new JsonObject();
        root.addProperty("methodology",
                "auto_mode_uses_whisper_dual_language_confidence_only_not_full_walkietalkie_detectLanguage");
        if (initializationMs != null) root.addProperty("initialization_ms", initializationMs);
        root.add("results", GSON.toJsonTree(results));
        return GSON.toJson(root);
    }

    private SpeechDiagnosticProtocol() {}
}
