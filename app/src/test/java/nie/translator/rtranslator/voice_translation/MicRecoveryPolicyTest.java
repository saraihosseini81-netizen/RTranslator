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

    @Test public void suppressionClearsWhenPlaybackIdleButNotWhileBusy() {
        assertTrue(MicRecoveryPolicy.mayClearSuppression(false, false, false));
        assertFalse(MicRecoveryPolicy.mayClearSuppression(true, false, false));
        assertFalse(MicRecoveryPolicy.mayClearSuppression(false, true, false));
        assertFalse(MicRecoveryPolicy.mayClearSuppression(false, false, true));
    }

    @Test public void uiMayRestoreWithoutStartingMutedOrManualRecorder() {
        // Manual mode: suppression can clear (UI restore) but recorder must not auto-start.
        assertTrue(MicRecoveryPolicy.mayClearSuppression(false, false, false));
        assertFalse(MicRecoveryPolicy.mayRestart(false, false, false, false, false));
        // User mute: same — UI may restore, recorder stays off.
        assertFalse(MicRecoveryPolicy.mayRestart(false, true, true, false, false));
        // Shutdown: neither UI-clear nor recorder restart.
        assertFalse(MicRecoveryPolicy.mayClearSuppression(true, false, false));
        assertFalse(MicRecoveryPolicy.mayRestart(true, false, true, false, false));
    }
}
