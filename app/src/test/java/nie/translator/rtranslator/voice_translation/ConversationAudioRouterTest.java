package nie.translator.rtranslator.voice_translation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.media.AudioManager;

import org.junit.Test;

public class ConversationAudioRouterTest {
    @Test
    public void deactivatesMicDuringTtsOnlyWithoutBluetoothCommunication() {
        assertTrue(ConversationAudioRouter.shouldDeactivateMicDuringTts(false));
        assertFalse(ConversationAudioRouter.shouldDeactivateMicDuringTts(true));
    }

    @Test
    public void builtinPrefersNormalModeForLoudspeakerMedia() {
        assertEquals(AudioManager.MODE_NORMAL,
                ConversationAudioRouter.preferredModeForRoute(ConversationAudioRouter.Route.BUILTIN));
        assertEquals(AudioManager.MODE_IN_COMMUNICATION,
                ConversationAudioRouter.preferredModeForRoute(ConversationAudioRouter.Route.BLUETOOTH_SCO));
    }

    @Test
    public void typeNamesCoverScoAndBuiltin() {
        // Numeric values match android.media.AudioDeviceInfo constants (minSdk 28).
        assertEquals("bluetooth_sco", ConversationAudioRouter.typeName(7));
        assertEquals("builtin_mic", ConversationAudioRouter.typeName(15));
        assertEquals("bluetooth_a2dp", ConversationAudioRouter.typeName(8));
        assertEquals("ble_headset", ConversationAudioRouter.typeName(26));
    }
}
