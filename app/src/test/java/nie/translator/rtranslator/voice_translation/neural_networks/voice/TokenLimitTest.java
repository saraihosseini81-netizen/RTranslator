package nie.translator.rtranslator.voice_translation.neural_networks.voice;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class TokenLimitTest {
    @Test public void fractionalSecondsRetainTheirBudget() {
        assertEquals(15, TokenLimit.forSamples(8000, 16000, 30, 445));
        assertEquals(5, TokenLimit.forSamples(1, 16000, 30, 445));
        assertEquals(45, TokenLimit.forSamples(24000, 16000, 30, 445));
    }

    @Test public void capsAndHandlesInvalidInputsWithoutOverflow() {
        assertEquals(445, TokenLimit.forSamples(Integer.MAX_VALUE, 16000, 30, 445));
        assertEquals(0, TokenLimit.forSamples(0, 16000, 30, 445));
        assertEquals(0, TokenLimit.forSamples(100, 0, 30, 445));
    }
}
