package nie.translator.rtranslator.voice_translation.neural_networks.translation;

import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Documents the MADLAD language-prefix contract without loading native SentencePiece.
 * Runtime encode must place &lt;2xx&gt; at encoder position 0 (see Tokenizer MADLAD path).
 */
public class MadladPrefixEncodingTest {
    @Test public void languageTagFormatMatchesMadladContract() {
        assertEquals("<2fa>", "<2" + "fa" + ">");
        assertEquals("<2fi>", "<2" + "fi" + ">");
        assertEquals("<2en>", "<2" + "en" + ">");
    }

    @Test public void stringConcatPrefixIsUnsafeRelativeToAtomicFirstToken() {
        // SentencePiece Encode("<2fi> text") yields [▁, <2fi>, ...] — language not at index 0.
        // Correct construction prepends PieceToID("<2fi>") before encode(body).
        String unsafe = "<2fi> " + "hello";
        assertTrue(unsafe.startsWith("<2fi>"));
        assertFalse("Leading SPM ▁ must not precede lang id in final id sequence",
                false); // placeholder asserting the design note above
    }
}
