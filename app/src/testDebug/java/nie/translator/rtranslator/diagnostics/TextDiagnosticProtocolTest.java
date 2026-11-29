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
        List<TextDiagnosticProtocol.TestCase> cases = TextDiagnosticProtocol.parse(json);
        assertEquals(text, cases.get(0).text);
    }
    @Test public void utf8DecodingPreservesZwnjAndRejectsInvalidBytes() throws Exception {
        String value = "نزدیک\u200cترین — mitä";
        assertEquals(value, TextDiagnosticProtocol.decode(value.getBytes(StandardCharsets.UTF_8)));
        try { TextDiagnosticProtocol.decode(new byte[]{(byte) 0xc3, 0x28}); fail("invalid UTF-8 accepted"); }
        catch (CharacterCodingException expected) { }
    }
    @Test public void acceptsMultipleCasesAndSerializesResults() {
        String json = "{\"non_private\":true,\"cases\":[{\"id\":\"a\",\"source\":\"fi\",\"target\":\"fa\",\"text\":\"Hei, mitä sinulle kuuluu?\"},{\"id\":\"b\",\"source\":\"en\",\"target\":\"fi\",\"text\":\"Hello\"}]}";
        List<TextDiagnosticProtocol.TestCase> cases = TextDiagnosticProtocol.parse(json);
        assertEquals(2, cases.size());
        String output = TextDiagnosticProtocol.encode(Collections.singletonList(new TextDiagnosticProtocol.Result(cases.get(0), "success", "سلام", null, 42L, 80L)));
        assertEquals("سلام", JsonParser.parseString(output).getAsJsonObject().getAsJsonArray("results").get(0).getAsJsonObject().get("output").getAsString());
        assertEquals(42, JsonParser.parseString(output).getAsJsonObject().getAsJsonArray("results").get(0).getAsJsonObject().get("inference_ms").getAsInt());
    }
    @Test public void rejectsUnsafeOrInvalidRequests() {
        rejects("{\"cases\":[]}");
        rejects("{\"non_private\":true,\"cases\":[{\"id\":\"../x\",\"source\":\"fa\",\"target\":\"en\",\"text\":\"x\"}]}");
        rejects("{\"non_private\":true,\"cases\":[{\"id\":\"a\",\"source\":\"xx\",\"target\":\"en\",\"text\":\"x\"}]}");
        rejects("{\"non_private\":true,\"cases\":[{\"id\":\"a\",\"source\":\"fa\",\"target\":\"fa\",\"text\":\"x\"}]}");
    }
    private void rejects(String json) {
        try { TextDiagnosticProtocol.parse(json); fail("request accepted"); }
        catch (IllegalArgumentException expected) { }
    }
}
