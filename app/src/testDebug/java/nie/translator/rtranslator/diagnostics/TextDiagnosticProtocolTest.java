package nie.translator.rtranslator.diagnostics;

import com.google.gson.JsonParser;
import java.util.Collections;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CharacterCodingException;
import org.junit.Test;
import static org.junit.Assert.*;

public class TextDiagnosticProtocolTest {
    @Test public void preservesUnicodeExactly() {
        String text = "نزدیک\u200cترین ایستگاه قطار کجاست؟";
        String json = "{\"non_private\":true,\"cases\":[{\"id\":\"fa1\",\"source\":\"fa\",\"target\":\"en\",\"text\":\"" + text + "\"}]}";
        TextDiagnosticProtocol.Request request = TextDiagnosticProtocol.parse(json);
        assertEquals(TextDiagnosticProtocol.Engine.MOZILLA, request.engine);
        assertEquals(text, request.cases.get(0).text);
    }
    @Test public void utf8DecodingPreservesZwnjAndRejectsInvalidBytes() throws Exception {
        String value = "نزدیک\u200cترین — mitä";
        assertEquals(value, TextDiagnosticProtocol.decode(value.getBytes(StandardCharsets.UTF_8)));
        try { TextDiagnosticProtocol.decode(new byte[]{(byte) 0xc3, 0x28}); fail("invalid UTF-8 accepted"); }
        catch (CharacterCodingException expected) { }
    }
    @Test public void acceptsMultipleCasesAndSerializesResults() {
        String json = "{\"non_private\":true,\"engine\":\"madlad\",\"cases\":[{\"id\":\"a\",\"source\":\"fi\",\"target\":\"fa\",\"text\":\"Hei, mitä sinulle kuuluu?\"},{\"id\":\"b\",\"source\":\"en\",\"target\":\"fi\",\"text\":\"Hello\"}]}";
        TextDiagnosticProtocol.Request request = TextDiagnosticProtocol.parse(json);
        assertEquals(TextDiagnosticProtocol.Engine.MADLAD, request.engine);
        assertEquals(2, request.cases.size());
        List<TextDiagnosticProtocol.TestCase> cases = request.cases;
        String output = TextDiagnosticProtocol.encode(Collections.singletonList(
                new TextDiagnosticProtocol.Result(cases.get(0), "madlad", "success", "سلام", null, 42L, 80L, 1200L)));
        assertEquals("سلام", JsonParser.parseString(output).getAsJsonObject().getAsJsonArray("results").get(0).getAsJsonObject().get("output").getAsString());
        assertEquals(42, JsonParser.parseString(output).getAsJsonObject().getAsJsonArray("results").get(0).getAsJsonObject().get("inference_ms").getAsInt());
        assertEquals("madlad", JsonParser.parseString(output).getAsJsonObject().getAsJsonArray("results").get(0).getAsJsonObject().get("engine").getAsString());
        assertEquals(1200, JsonParser.parseString(output).getAsJsonObject().getAsJsonArray("results").get(0).getAsJsonObject().get("peak_pss_kb").getAsInt());
    }
    @Test public void rejectsUnsafeOrInvalidRequests() {
        rejects("{\"cases\":[]}");
        rejects("{\"non_private\":true,\"cases\":[{\"id\":\"../x\",\"source\":\"fa\",\"target\":\"en\",\"text\":\"x\"}]}");
        rejects("{\"non_private\":true,\"cases\":[{\"id\":\"a\",\"source\":\"xx\",\"target\":\"en\",\"text\":\"x\"}]}");
        rejects("{\"non_private\":true,\"cases\":[{\"id\":\"a\",\"source\":\"fa\",\"target\":\"fa\",\"text\":\"x\"}]}");
        rejects("{\"non_private\":true,\"engine\":\"nllb\",\"cases\":[{\"id\":\"a\",\"source\":\"fa\",\"target\":\"en\",\"text\":\"x\"}]}");
    }
    private void rejects(String json) {
        try { TextDiagnosticProtocol.parse(json); fail("request accepted"); }
        catch (IllegalArgumentException expected) { }
    }
}
