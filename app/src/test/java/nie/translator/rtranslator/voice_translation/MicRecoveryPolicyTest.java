package nie.translator.rtranslator.voice_translation;

import org.junit.Test;
import static org.junit.Assert.*;

public class MicRecoveryPolicyTest {
    @Test public void recoveryRespectsMuteModePlaybackAndLifecycle() {
        assertTrue(MicRecoveryPolicy.mayRestart(false, false, true, false, false));
        assertFalse(MicRecoveryPolicy.mayRestart(true, false, true, false, false));
        assertFalse(MicRecoveryPolicy.mayRestart(false, true, true, false, false));
        assertFalse(MicRecoveryPolicy.mayRestart(false, false, false, false, false));
        assertFalse(MicRecoveryPolicy.mayRestart(false, false, true, true, false));
        assertFalse(MicRecoveryPolicy.mayRestart(false, false, true, false, true));
    }
}
