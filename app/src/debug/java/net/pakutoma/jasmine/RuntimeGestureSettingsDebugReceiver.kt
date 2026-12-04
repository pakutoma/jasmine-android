package net.pakutoma.jasmine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.preference.PreferenceManager
import net.pakutoma.jasmine.core.domain.flick.RuntimeGestureSettings
import net.pakutoma.jasmine.setting_activity.AppPreference

/**
 * Debug-build-only device-test entry point.
 *
 * It writes the existing production preference keys so the real SharedPreferences listener and
 * IME runtime path are exercised while the keyboard remains visible. No production component or
 * additional preference store is introduced.
 */
class RuntimeGestureSettingsDebugReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SET_RUNTIME_GESTURE) return

        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val editor = preferences.edit()
        val changed = mutableListOf<String>()

        if (intent.hasExtra(EXTRA_FLICK_SENSITIVITY)) {
            val sensitivity = intent.getIntExtra(
                EXTRA_FLICK_SENSITIVITY,
                RuntimeGestureSettings.DEFAULT_FLICK_SENSITIVITY
            ).coerceIn(
                RuntimeGestureSettings.MIN_FLICK_SENSITIVITY,
                RuntimeGestureSettings.MAX_FLICK_SENSITIVITY
            )
            editor.putInt(AppPreference.FLICK_SENSITIVITY_KEY, sensitivity)
            changed += "sensitivity=$sensitivity"
        }

        if (intent.hasExtra(EXTRA_FLICK_INPUT_ONLY)) {
            val flickOnly = intent.getBooleanExtra(EXTRA_FLICK_INPUT_ONLY, true)
            editor.putBoolean("toggle_input_enable_preference", !flickOnly)
            changed += "flickInputOnly=$flickOnly"
        }

        if (intent.hasExtra(EXTRA_ZENZ_ENABLE)) {
            val enabled = intent.getBooleanExtra(EXTRA_ZENZ_ENABLE, true)
            editor.putBoolean("enable_ai_conversion_zenz_preference", enabled)
            changed += "zenzEnable=$enabled"
        }

        if (intent.hasExtra(EXTRA_ZENZ_DEBOUNCE_MS)) {
            val debounceMs = intent.getIntExtra(EXTRA_ZENZ_DEBOUNCE_MS, 0).coerceAtLeast(0)
            editor.putInt("zenz_debounce_time_preference", debounceMs)
            changed += "zenzDebounceMs=$debounceMs"
        }

        check(editor.commit()) { "Failed to persist debug runtime gesture settings" }
        Log.i(TAG, "Published existing preferences: ${changed.joinToString()}")
    }

    companion object {
        const val ACTION_SET_RUNTIME_GESTURE =
            "net.pakutoma.jasmine.DEBUG_SET_RUNTIME_GESTURE"
        const val EXTRA_FLICK_SENSITIVITY = "flick_sensitivity"
        const val EXTRA_FLICK_INPUT_ONLY = "flick_input_only"
        const val EXTRA_ZENZ_ENABLE = "zenz_enable"
        const val EXTRA_ZENZ_DEBOUNCE_MS = "zenz_debounce_ms"
        private const val TAG = "RuntimeGestureDebug"
    }
}
