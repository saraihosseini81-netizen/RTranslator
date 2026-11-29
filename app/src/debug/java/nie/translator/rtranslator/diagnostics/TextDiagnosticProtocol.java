package nie.translator.rtranslator.diagnostics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Input and output contain only explicitly provided diagnostic text. */
final class TextDiagnosticProtocol {
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    static final int MAX_BYTES = 262144;

    static String decode(byte[] bytes) throws CharacterCodingException {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("request_too_large");
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
    }

    static final class TestCase {
        final String id, source, target, text;
        TestCase(String id, String source, String target, String text) {
            this.id = id; this.source = source; this.target = target; this.text = text;
        }
    }

    static final class Result {
        final String id, source, target, status, output, error;
        final Long inference_ms, initialization_ms;
        Result(TestCase c, String status, String output, String error, Long inferenceMs, Long initMs) {
            this.id = c.id; this.source = c.source; this.target = c.target;
            this.status = status; this.output = output; this.error = error;
            this.inference_ms = inferenceMs; this.initialization_ms = initMs;
        }
    }

    static List<TestCase> parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject() || !root.getAsJsonObject().has("non_private") ||
                !root.getAsJsonObject().get("non_private").isJsonPrimitive() ||
                !root.getAsJsonObject().getAsJsonPrimitive("non_private").isBoolean() ||
                !root.getAsJsonObject().get("non_private").getAsBoolean() || !root.getAsJsonObject().has("cases") ||
                !root.getAsJsonObject().get("cases").isJsonArray()) throw new IllegalArgumentException("invalid_request");
        JsonArray cases = root.getAsJsonObject().getAsJsonArray("cases");
        if (cases.size() == 0 || cases.size() > 50) throw new IllegalArgumentException("invalid_case_count");
        List<TestCase> parsed = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonElement item : cases) {
            if (!item.isJsonObject()) throw new IllegalArgumentException("invalid_case");
            JsonObject obj = item.getAsJsonObject();
            String id = string(obj, "id"), source = string(obj, "source"), target = string(obj, "target"), text = string(obj, "text");
            if (!id.matches("[A-Za-z0-9_-]{1,64}") || !ids.add(id)) throw new IllegalArgumentException("invalid_id");
            if (!language(source) || !language(target) || source.equals(target)) throw new IllegalArgumentException("invalid_languages");
            if (text.trim().isEmpty() || text.length() > 4000) throw new IllegalArgumentException("invalid_text");
            parsed.add(new TestCase(id, source, target, text));
        }
        return parsed;
    }

    private static String string(JsonObject o, String key) {
        JsonElement value = o.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("invalid_field");
        return value.getAsString();
    }
    private static boolean language(String code) { return code.equals("fa") || code.equals("fi") || code.equals("en"); }
    static String encode(List<Result> results) {
        JsonObject root = new JsonObject();
        root.add("results", GSON.toJsonTree(results));
        return GSON.toJson(root);
    }
    private TextDiagnosticProtocol() {}
}
