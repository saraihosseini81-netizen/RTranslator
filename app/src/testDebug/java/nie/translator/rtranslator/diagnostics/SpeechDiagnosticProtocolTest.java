package nie.translator.rtranslator.diagnostics;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class SpeechDiagnosticProtocolTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void preservesUnicodeReferenceAndRecognizedText() {
        String text = "نزدیک\u200cترین ایستگاه قطار کجاست؟";
        String json = "{\"non_private\":true,\"cases\":[{\"id\":\"fa1\",\"mode\":\"single\",\"language\":\"fa\","
                + "\"reference_language\":\"fa\",\"reference_text\":\"" + text + "\",\"wav\":\"fa1.wav\"}]}";
        List<SpeechDiagnosticProtocol.TestCase> cases = SpeechDiagnosticProtocol.parse(json);
        assertEquals(text, cases.get(0).referenceText);
        String encoded = SpeechDiagnosticProtocol.encode(Collections.singletonList(
                new SpeechDiagnosticProtocol.Result(cases.get(0), "success", "fa", text, 1200.0,
                        10L, 2800L, 500L, 3400L, 0.0, 0.0, "cold", "u-1", null,
                        SpeechDiagnosticProtocol.BACKEND_PRODUCTION_SMALL)));
        JsonObject result = JsonParser.parseString(encoded).getAsJsonObject().getAsJsonArray("results")
                .get(0).getAsJsonObject();
        assertEquals(text, result.get("recognized_text").getAsString());
        assertEquals("cold", result.get("phase").getAsString());
        assertEquals(2800, result.get("encoder_ms").getAsInt());
        assertEquals("u-1", result.get("utterance_id").getAsString());
        String withInit = SpeechDiagnosticProtocol.encode(Collections.singletonList(
                new SpeechDiagnosticProtocol.Result(cases.get(0), "success", "fa", text, 1200.0,
                        10L, 2800L, 500L, 3400L, 0.0, 0.0, "cold_first_success", "u-1", null,
                        SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_MEDIUM)), 1234L,
                SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_MEDIUM);
        JsonObject root = JsonParser.parseString(withInit).getAsJsonObject();
        assertEquals(1234, root.get("initialization_ms").getAsInt());
        assertEquals(SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_MEDIUM, root.get("asr_backend").getAsString());
        assertTrue(root.get("methodology").getAsString().contains("dual_language_confidence"));
    }

    @Test public void parsesAsrBackendSelection() {
        String medium = "{\"non_private\":true,\"asr_backend\":\"experimental_medium_int8\",\"cases\":[{"
                + "\"id\":\"a\",\"mode\":\"single\",\"language\":\"en\",\"reference_language\":\"en\","
                + "\"reference_text\":\"hi\",\"wav\":\"a.wav\"}]}";
        SpeechDiagnosticProtocol.Request req = SpeechDiagnosticProtocol.parseRequest(medium);
        assertEquals(SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_MEDIUM, req.asrBackend);
        String omni = "{\"non_private\":true,\"asr_backend\":\"experimental_omnilingual_ctc_int8\",\"cases\":[{"
                + "\"id\":\"a\",\"mode\":\"single\",\"language\":\"fa\",\"reference_language\":\"fa\","
                + "\"reference_text\":\"سلام\",\"wav\":\"a.wav\"}]}";
        assertEquals(SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_OMNILINGUAL,
                SpeechDiagnosticProtocol.parseRequest(omni).asrBackend);
        String encodedOmni = SpeechDiagnosticProtocol.encode(Collections.singletonList(
                new SpeechDiagnosticProtocol.Result(
                        SpeechDiagnosticProtocol.parseRequest(omni).cases.get(0),
                        "success", null, "سلام", 1000.0, 1L, 200L, 50L, 260L, 0.0, 0.0,
                        "cold_first_success", "u-omni", null,
                        SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_OMNILINGUAL)), 900L,
                SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_OMNILINGUAL);
        JsonObject omniRoot = JsonParser.parseString(encodedOmni).getAsJsonObject();
        assertEquals(SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_OMNILINGUAL,
                omniRoot.get("asr_backend").getAsString());
        assertTrue(omniRoot.get("methodology").getAsString().contains("detected_language_unavailable"));
        assertTrue(omniRoot.get("experimental_notes").getAsString().contains("lid_unavailable"));
        assertTrue(omniRoot.getAsJsonArray("results").get(0).getAsJsonObject().get("detected_language").isJsonNull());
        String def = "{\"non_private\":true,\"cases\":[{\"id\":\"a\",\"mode\":\"single\",\"language\":\"en\","
                + "\"reference_language\":\"en\",\"reference_text\":\"hi\",\"wav\":\"a.wav\"}]}";
        assertEquals(SpeechDiagnosticProtocol.BACKEND_PRODUCTION_SMALL,
                SpeechDiagnosticProtocol.parseRequest(def).asrBackend);
        try {
            SpeechDiagnosticProtocol.parseRequest("{\"non_private\":true,\"asr_backend\":\"turbo\",\"cases\":[{"
                    + "\"id\":\"a\",\"mode\":\"single\",\"language\":\"en\",\"reference_language\":\"en\","
                    + "\"reference_text\":\"hi\",\"wav\":\"a.wav\"}]}");
            fail("bad backend accepted");
        } catch (IllegalArgumentException expected) { }

        String hybridManual = "{\"non_private\":true,\"asr_backend\":\"experimental_hybrid_manual\",\"cases\":[{"
                + "\"id\":\"a\",\"mode\":\"single\",\"language\":\"fa\",\"reference_language\":\"fa\","
                + "\"reference_text\":\"سلام\",\"wav\":\"a.wav\"}]}";
        assertEquals(SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_HYBRID_MANUAL,
                SpeechDiagnosticProtocol.parseRequest(hybridManual).asrBackend);
        String hybridAuto = "{\"non_private\":true,\"asr_backend\":\"experimental_hybrid_auto\",\"cases\":[{"
                + "\"id\":\"a\",\"mode\":\"auto\",\"languages\":[\"fa\",\"fi\"],\"reference_language\":\"fa\","
                + "\"reference_text\":\"سلام\",\"wav\":\"a.wav\"}]}";
        assertEquals(SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_HYBRID_AUTO,
                SpeechDiagnosticProtocol.parseRequest(hybridAuto).asrBackend);
        try {
            SpeechDiagnosticProtocol.parseRequest(
                    "{\"non_private\":true,\"asr_backend\":\"experimental_hybrid_manual\",\"cases\":[{"
                            + "\"id\":\"a\",\"mode\":\"auto\",\"languages\":[\"fa\",\"fi\"],"
                            + "\"reference_language\":\"fa\",\"reference_text\":\"سلام\",\"wav\":\"a.wav\"}]}");
            fail("manual hybrid accepted auto case");
        } catch (IllegalArgumentException expected) { }
        try {
            SpeechDiagnosticProtocol.parseRequest(
                    "{\"non_private\":true,\"asr_backend\":\"experimental_hybrid_auto\",\"cases\":[{"
                            + "\"id\":\"a\",\"mode\":\"single\",\"language\":\"fa\","
                            + "\"reference_language\":\"fa\",\"reference_text\":\"سلام\",\"wav\":\"a.wav\"}]}");
            fail("auto hybrid accepted single case");
        } catch (IllegalArgumentException expected) { }
        String encodedHybrid = SpeechDiagnosticProtocol.encode(Collections.singletonList(
                new SpeechDiagnosticProtocol.Result(
                        SpeechDiagnosticProtocol.parseRequest(hybridManual).cases.get(0),
                        "success", "fa", "سلام", 1000.0, 1L, 200L, 50L, 260L, 0.0, 0.0,
                        "cold_first_success", "u-h", null,
                        SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_HYBRID_MANUAL,
                        "experimental_omnilingual_ctc_int8", "manual_language", 0L, null, 120L, null)),
                800L, SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_HYBRID_MANUAL);
        JsonObject hybridRoot = JsonParser.parseString(encodedHybrid).getAsJsonObject();
        assertTrue(hybridRoot.get("methodology").getAsString().contains("hybrid_manual"));
        assertEquals("experimental_omnilingual_ctc_int8",
                hybridRoot.getAsJsonArray("results").get(0).getAsJsonObject().get("routed_engine").getAsString());

        assertEquals(SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_ECAPA_LID,
                SpeechDiagnosticProtocol.parseRequest(
                        "{\"non_private\":true,\"asr_backend\":\"experimental_ecapa_lid\",\"cases\":[{"
                                + "\"id\":\"a\",\"mode\":\"single\",\"language\":\"fa\","
                                + "\"reference_language\":\"fa\",\"reference_text\":\"سلام\",\"wav\":\"a.wav\"}]}")
                        .asrBackend);
        assertEquals(SpeechDiagnosticProtocol.BACKEND_EXPERIMENTAL_HYBRID_AUTO_ECAPA,
                SpeechDiagnosticProtocol.parseRequest(
                        "{\"non_private\":true,\"asr_backend\":\"experimental_hybrid_auto_ecapa\",\"cases\":[{"
                                + "\"id\":\"a\",\"mode\":\"auto\",\"languages\":[\"fa\",\"fi\"],"
                                + "\"reference_language\":\"fa\",\"reference_text\":\"سلام\",\"wav\":\"a.wav\"}]}")
                        .asrBackend);
    }

    @Test public void acceptsAutoLanguagePairsAndRejectsUnsafeRequests() {
        String ok = "{\"non_private\":true,\"cases\":[{\"id\":\"auto1\",\"mode\":\"auto\",\"languages\":[\"fa\",\"fi\"],"
                + "\"reference_language\":\"fa\",\"reference_text\":\"سلام\",\"wav\":\"sample.wav\"}]}";
        List<SpeechDiagnosticProtocol.TestCase> cases = SpeechDiagnosticProtocol.parse(ok);
        assertEquals("auto", cases.get(0).mode);
        assertEquals("fa", cases.get(0).language1);
        assertEquals("fi", cases.get(0).language2);
        rejects("{\"cases\":[]}");
        rejects("{\"non_private\":true,\"cases\":[{\"id\":\"../x\",\"mode\":\"single\",\"language\":\"fa\","
                + "\"reference_language\":\"fa\",\"reference_text\":\"x\",\"wav\":\"a.wav\"}]}");
        rejects("{\"non_private\":true,\"cases\":[{\"id\":\"a\",\"mode\":\"single\",\"language\":\"xx\","
                + "\"reference_language\":\"fa\",\"reference_text\":\"x\",\"wav\":\"a.wav\"}]}");
        rejects("{\"non_private\":true,\"cases\":[{\"id\":\"a\",\"mode\":\"auto\",\"languages\":[\"fa\",\"fa\"],"
                + "\"reference_language\":\"fa\",\"reference_text\":\"x\",\"wav\":\"a.wav\"}]}");
        rejects("{\"non_private\":true,\"cases\":[{\"id\":\"a\",\"mode\":\"single\",\"language\":\"fa\","
                + "\"reference_language\":\"fa\",\"reference_text\":\"x\",\"wav\":\"../a.wav\"}]}");
        rejects("{\"non_private\":false,\"cases\":[{\"id\":\"a\",\"mode\":\"single\",\"language\":\"fa\","
                + "\"reference_language\":\"fa\",\"reference_text\":\"x\",\"wav\":\"a.wav\"}]}");
    }

    @Test public void utf8DecodingRejectsInvalidBytes() throws Exception {
        String value = "سلام — mitä";
        assertEquals(value, SpeechDiagnosticProtocol.decode(value.getBytes(StandardCharsets.UTF_8)));
        try {
            SpeechDiagnosticProtocol.decode(new byte[]{(byte) 0xc3, 0x28});
            fail("invalid UTF-8 accepted");
        } catch (CharacterCodingException expected) { }
    }

    @Test public void parsesValidatedPcmWavAndResamplesTo16k() throws Exception {
        Path wav = folder.newFile("tone.wav").toPath();
        writePcm16Wav(wav, 8000, 1, new short[]{0, 16384, 0, -16384, 0, 8192});
        WavPcmReader.Audio audio = WavPcmReader.read(wav.toFile());
        assertEquals(16000, audio.sampleRate);
        assertTrue(audio.samples.length > 6);
        assertTrue(audio.durationSeconds > 0);
    }

    @Test public void rejectsUnsupportedWavFormats() throws Exception {
        Path wav = folder.newFile("bad.wav").toPath();
        writePcm16Wav(wav, 16000, 3, new short[]{1, 2, 3});
        try {
            WavPcmReader.read(wav.toFile());
            fail("unsupported channels accepted");
        } catch (IllegalArgumentException expected) {
            assertEquals("wav_channels", expected.getMessage());
        }
    }

    @Test public void computesWerCerWithPersianNormalization() {
        SpeechErrorMetrics.Scores exact = SpeechErrorMetrics.score("fa", "سلام حال شما چطور است", "سلام حال شما چطور است");
        assertEquals(0.0, exact.wer, 0.0001);
        assertEquals(0.0, exact.cer, 0.0001);
        SpeechErrorMetrics.Scores yeh = SpeechErrorMetrics.score("fa", "کتاب‌های من", "كتاب هاي من");
        assertTrue(yeh.wer < 1.0);
        SpeechErrorMetrics.Scores english = SpeechErrorMetrics.score("en", "Where is the station?", "where is the station");
        assertEquals(0.0, english.wer, 0.0001);
        SpeechErrorMetrics.Scores partial = SpeechErrorMetrics.score("en", "one two three", "one two");
        assertEquals(1.0 / 3.0, partial.wer, 0.0001);
    }

    @Test public void timeoutAndErrorResultSerialization() {
        SpeechDiagnosticProtocol.TestCase c = new SpeechDiagnosticProtocol.TestCase(
                "t1", "single", "en", null, null, "en", "hello", "hello.wav");
        String json = SpeechDiagnosticProtocol.encode(Collections.singletonList(
                new SpeechDiagnosticProtocol.Result(c, "error", null, null, null, null, null, null, null,
                        null, null, "cold", null, "timeout", SpeechDiagnosticProtocol.BACKEND_PRODUCTION_SMALL)));
        JsonObject result = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("results")
                .get(0).getAsJsonObject();
        assertEquals("error", result.get("status").getAsString());
        assertEquals("timeout", result.get("error").getAsString());
        assertTrue(result.get("recognized_text").isJsonNull());
        assertTrue(result.get("encoder_ms").isJsonNull());
    }

    private static void rejects(String json) {
        try {
            SpeechDiagnosticProtocol.parse(json);
            fail("request accepted");
        } catch (IllegalArgumentException expected) { }
    }

    private static void writePcm16Wav(Path path, int sampleRate, int channels, short[] samples) throws Exception {
        int dataSize = samples.length * 2;
        ByteBuffer buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        buffer.putInt(36 + dataSize);
        buffer.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        buffer.put("fmt ".getBytes(StandardCharsets.US_ASCII));
        buffer.putInt(16);
        buffer.putShort((short) 1);
        buffer.putShort((short) channels);
        buffer.putInt(sampleRate);
        buffer.putInt(sampleRate * channels * 2);
        buffer.putShort((short) (channels * 2));
        buffer.putShort((short) 16);
        buffer.put("data".getBytes(StandardCharsets.US_ASCII));
        buffer.putInt(dataSize);
        for (short sample : samples) buffer.putShort(sample);
        Files.write(path, buffer.array());
    }
}
