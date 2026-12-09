package nie.translator.rtranslator.voice_translation;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ContinuousListeningPolicyTest {
    @Test
    public void automaticAndManualLanguageModesCaptureContinuously() {
        assertTrue(ContinuousListeningPolicy.shouldCapture(true, false, false, false));
        assertTrue(ContinuousListeningPolicy.shouldCapture(false, true, false, false));
        assertTrue(ContinuousListeningPolicy.shouldCapture(false, false, true, false));
        assertTrue(ContinuousListeningPolicy.shouldCapture(false, false, false, true));
        assertFalse(ContinuousListeningPolicy.shouldCapture(false, false, false, false));
    }

    @Test
    public void singleLanguageContinuousExcludesDualAndAutomatic() {
        assertTrue(ContinuousListeningPolicy.isSingleLanguageContinuous(true, false));
        assertTrue(ContinuousListeningPolicy.isSingleLanguageContinuous(false, true));
        assertFalse(ContinuousListeningPolicy.isSingleLanguageContinuous(false, false));
    }
}
