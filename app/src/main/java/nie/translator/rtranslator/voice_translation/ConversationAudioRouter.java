package nie.translator.rtranslator.voice_translation;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.util.Log;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Bidirectional conversation audio routing for WalkieTalkie / Conversation.
 *
 * <p>This is <strong>headset / communication-device</strong> routing (phone mic/speaker vs
 * Bluetooth HFP/SCO), not Bluetooth P2P messaging between two phones
 * ({@code BluetoothCommunicator}).
 *
 * <p>Supported combinations (Android couples HFP bidirectionally; independent mix-and-match is
 * not promised):
 * <ul>
 *   <li>Built-in mic + built-in speaker/earpiece</li>
 *   <li>Bluetooth SCO/HFP mic + Bluetooth SCO/HFP earpiece (when a headset is connected)</li>
 * </ul>
 * Phone-mic + A2DP-only output, or BT-mic + phone-speaker alone, are not independently selected.
 */
public final class ConversationAudioRouter {
    private static final String TAG = "RTranslatorAudioRoute";

    public enum Route {
        BUILTIN,
        BLUETOOTH_SCO,
        NONE
    }

    public static final class Snapshot {
        public final Route route;
        public final boolean bluetoothScoAvailable;
        public final boolean communicationApi;
        public final String detail;

        Snapshot(Route route, boolean bluetoothScoAvailable, boolean communicationApi, String detail) {
            this.route = route;
            this.bluetoothScoAvailable = bluetoothScoAvailable;
            this.communicationApi = communicationApi;
            this.detail = detail;
        }
    }

    private final AudioManager audioManager;
    private boolean active;
    private int previousMode = AudioManager.MODE_NORMAL;
    private boolean usedCommunicationDeviceApi;
    private boolean usedLegacySco;
    @Nullable private AudioDeviceInfo selectedDevice;
    private Route currentRoute = Route.NONE;

    public ConversationAudioRouter(Context context) {
        audioManager = (AudioManager) context.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
    }

    /** Pure policy: suppress phone mic during TTS only when not on a BT communication route. */
    public static boolean shouldDeactivateMicDuringTts(boolean bluetoothCommunicationActive) {
        return !bluetoothCommunicationActive;
    }

    public synchronized Snapshot activate() {
        if (audioManager == null) {
            currentRoute = Route.NONE;
            return new Snapshot(Route.NONE, false, false, "no_audio_manager");
        }
        if (!active) {
            previousMode = audioManager.getMode();
            active = true;
        }
        boolean scoOffCall = audioManager.isBluetoothScoAvailableOffCall();
        AudioDeviceInfo sco = findBluetoothScoDevice();
        if (sco != null) {
            if (trySetCommunicationDevice(sco)) {
                audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
                selectedDevice = sco;
                usedCommunicationDeviceApi = true;
                usedLegacySco = false;
                currentRoute = Route.BLUETOOTH_SCO;
                logRoute("bluetooth_sco", "communication_device");
                return new Snapshot(Route.BLUETOOTH_SCO, true, true, "setCommunicationDevice");
            }
            if (scoOffCall) {
                try {
                    audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
                    audioManager.startBluetoothSco();
                    audioManager.setBluetoothScoOn(true);
                    selectedDevice = sco;
                    usedLegacySco = true;
                    usedCommunicationDeviceApi = false;
                    currentRoute = Route.BLUETOOTH_SCO;
                    logRoute("bluetooth_sco", "legacy_startBluetoothSco");
                    return new Snapshot(Route.BLUETOOTH_SCO, true, false, "startBluetoothSco");
                } catch (RuntimeException e) {
                    Log.w(TAG, "legacy_sco_failed");
                }
            }
        }
        // Built-in path: stay in MODE_NORMAL so TTS/media use the loudspeaker at normal
        // media volume. MODE_IN_COMMUNICATION routes playback to the quiet earpiece / VOIP path
        // and ducks other media — only appropriate for Bluetooth HFP/SCO above.
        audioManager.setMode(AudioManager.MODE_NORMAL);
        clearSelectedCommunicationDeviceQuietly();
        try {
            audioManager.setSpeakerphoneOn(false);
        } catch (RuntimeException ignored) {
        }
        selectedDevice = null;
        usedCommunicationDeviceApi = false;
        usedLegacySco = false;
        currentRoute = Route.BUILTIN;
        logRoute("builtin", "mode_normal_media");
        return new Snapshot(Route.BUILTIN, scoOffCall, Build.VERSION.SDK_INT >= 31, "builtin_mode_normal");
    }

    /** Policy helper for unit tests: built-in conversation audio must not force communication mode. */
    public static int preferredModeForRoute(Route route) {
        return route == Route.BLUETOOTH_SCO
                ? AudioManager.MODE_IN_COMMUNICATION
                : AudioManager.MODE_NORMAL;
    }

    /** Re-evaluate after headset connect/disconnect while the conversation service is alive. */
    public synchronized Snapshot refresh() {
        if (!active) return activate();
        Route before = currentRoute;
        Snapshot after = activate();
        if (before != after.route) {
            Log.i(TAG, "route_changed from=" + before + " to=" + after.route);
        }
        return after;
    }

    public synchronized void release() {
        if (audioManager == null) {
            active = false;
            currentRoute = Route.NONE;
            return;
        }
        try {
            if (usedLegacySco) {
                try {
                    audioManager.setBluetoothScoOn(false);
                    audioManager.stopBluetoothSco();
                } catch (RuntimeException ignored) {
                }
            }
            clearSelectedCommunicationDeviceQuietly();
            audioManager.setMode(previousMode >= 0 ? previousMode : AudioManager.MODE_NORMAL);
        } finally {
            usedLegacySco = false;
            usedCommunicationDeviceApi = false;
            selectedDevice = null;
            active = false;
            currentRoute = Route.NONE;
            Log.i(TAG, "route=released");
        }
    }

    public synchronized Route currentRoute() {
        return currentRoute;
    }

    public synchronized boolean isBluetoothCommunicationActive() {
        return currentRoute == Route.BLUETOOTH_SCO && selectedDevice != null;
    }

    public synchronized boolean isActive() {
        return active;
    }

    /** Non-private device inventory for diagnostics / dumpsys correlation. */
    public List<String> listInputDeviceTypes() {
        ArrayList<String> out = new ArrayList<>();
        if (audioManager == null) return out;
        AudioDeviceInfo[] devices = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS);
        if (devices == null) return out;
        for (AudioDeviceInfo d : devices) {
            out.add(typeName(d.getType()));
        }
        return out;
    }

    @Nullable
    private AudioDeviceInfo findBluetoothScoDevice() {
        if (audioManager == null) return null;
        if (Build.VERSION.SDK_INT >= 31) {
            List<AudioDeviceInfo> available = audioManager.getAvailableCommunicationDevices();
            if (available != null) {
                for (AudioDeviceInfo d : available) {
                    if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return d;
                }
            }
        }
        AudioDeviceInfo[] inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS);
        if (inputs != null) {
            for (AudioDeviceInfo d : inputs) {
                if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return d;
            }
        }
        AudioDeviceInfo[] outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        if (outputs != null) {
            for (AudioDeviceInfo d : outputs) {
                if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return d;
            }
        }
        return null;
    }

    private boolean trySetCommunicationDevice(AudioDeviceInfo device) {
        if (audioManager == null || Build.VERSION.SDK_INT < 31) return false;
        try {
            return audioManager.setCommunicationDevice(device);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void clearSelectedCommunicationDeviceQuietly() {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                audioManager.clearCommunicationDevice();
            } catch (RuntimeException ignored) {
            }
        }
    }

    private static void logRoute(String route, String method) {
        Log.i(TAG, "route=" + route + " method=" + method);
    }

    static String typeName(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BUILTIN_MIC: return "builtin_mic";
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "builtin_speaker";
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE: return "builtin_earpiece";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: return "bluetooth_sco";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: return "bluetooth_a2dp";
            case AudioDeviceInfo.TYPE_BLE_HEADSET: return "ble_headset";
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: return "wired_headset";
            case AudioDeviceInfo.TYPE_USB_HEADSET: return "usb_headset";
            default: return "type_" + type;
        }
    }
}
