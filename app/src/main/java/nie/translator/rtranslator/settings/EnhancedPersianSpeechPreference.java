package nie.translator.rtranslator.settings;

import android.content.Context;
import android.util.AttributeSet;
import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;
import androidx.preference.SwitchPreferenceCompat;
import nie.translator.rtranslator.Global;

/** Optional enhanced Persian ASR for WalkieTalkie manual mode. Default off. */
public class EnhancedPersianSpeechPreference extends SwitchPreferenceCompat {
    private Global global;

    public EnhancedPersianSpeechPreference(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }
    public EnhancedPersianSpeechPreference(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }
    public EnhancedPersianSpeechPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }
    public EnhancedPersianSpeechPreference(Context context) {
        super(context);
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        if (global != null) {
            setChecked(global.isEnhancedPersianSpeechRecognition());
        }
        setOnPreferenceChangeListener(new OnPreferenceChangeListener() {
            @Override
            public boolean onPreferenceChange(Preference preference, Object newValue) {
                if (global != null) {
                    global.setEnhancedPersianSpeechRecognition(Boolean.TRUE.equals(newValue));
                }
                return true;
            }
        });
    }

    public void setFragment(@NonNull SettingsFragment fragment) {
        this.global = (Global) ((SettingsActivity) fragment.requireActivity()).getApplication();
        setChecked(global.isEnhancedPersianSpeechRecognition());
    }
}
