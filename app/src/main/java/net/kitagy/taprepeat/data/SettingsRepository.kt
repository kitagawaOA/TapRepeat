package net.kitagy.taprepeat.data

import android.content.Context
import net.kitagy.taprepeat.model.ClickPreset
import net.kitagy.taprepeat.model.ClickSettings
import net.kitagy.taprepeat.model.SettingsValidator

/** Persists validated automation settings and overlay positions on the device. */
class SettingsRepository(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): ClickSettings {
        val loaded = ClickSettings(
            minIntervalMs = longPreference(KEY_MIN_INTERVAL, DEFAULT_MIN_INTERVAL),
            maxIntervalMs = longPreference(KEY_MAX_INTERVAL, DEFAULT_MAX_INTERVAL),
            clickCount = intPreference(KEY_CLICK_COUNT, DEFAULT_CLICK_COUNT),
            startDelaySeconds = intPreference(KEY_START_DELAY, DEFAULT_START_DELAY_SECONDS),
            maxRuntimeMinutes = intPreference(KEY_MAX_RUNTIME, DEFAULT_MAX_RUNTIME_MINUTES),
            stopOnScreenOff = booleanPreference(KEY_STOP_ON_SCREEN_OFF, true),
            autoCollapsePanel = booleanPreference(KEY_AUTO_COLLAPSE_PANEL, true),
            hapticFeedbackEnabled = booleanPreference(KEY_HAPTIC_FEEDBACK, false),
        )
        if (SettingsValidator.isValid(loaded)) return loaded

        // A malformed value from an older build must never prevent the app
        // from opening. Keep harmless toggles and restore numeric defaults.
        return ClickSettings(
            minIntervalMs = DEFAULT_MIN_INTERVAL,
            maxIntervalMs = DEFAULT_MAX_INTERVAL,
            clickCount = DEFAULT_CLICK_COUNT,
            startDelaySeconds = DEFAULT_START_DELAY_SECONDS,
            maxRuntimeMinutes = DEFAULT_MAX_RUNTIME_MINUTES,
            stopOnScreenOff = loaded.stopOnScreenOff,
            autoCollapsePanel = loaded.autoCollapsePanel,
            hapticFeedbackEnabled = loaded.hapticFeedbackEnabled,
        )
    }

    fun saveSettings(settings: ClickSettings) {
        require(SettingsValidator.isValid(settings)) { "Invalid click settings" }
        preferences.edit()
            .putLong(KEY_MIN_INTERVAL, settings.minIntervalMs)
            .putLong(KEY_MAX_INTERVAL, settings.maxIntervalMs)
            .putInt(KEY_CLICK_COUNT, settings.clickCount)
            .putInt(KEY_START_DELAY, settings.startDelaySeconds)
            .putInt(KEY_MAX_RUNTIME, settings.maxRuntimeMinutes)
            .putBoolean(KEY_STOP_ON_SCREEN_OFF, settings.stopOnScreenOff)
            .putBoolean(KEY_AUTO_COLLAPSE_PANEL, settings.autoCollapsePanel)
            .putBoolean(KEY_HAPTIC_FEEDBACK, settings.hapticFeedbackEnabled)
            .apply()
    }

    fun saveCustomPreset(settings: ClickSettings) {
        require(SettingsValidator.isValid(settings)) { "Invalid click settings" }
        preferences.edit()
            .putBoolean(KEY_CUSTOM_PRESET_EXISTS, true)
            .putLong(KEY_CUSTOM_MIN_INTERVAL, settings.minIntervalMs)
            .putLong(KEY_CUSTOM_MAX_INTERVAL, settings.maxIntervalMs)
            .putInt(KEY_CUSTOM_CLICK_COUNT, settings.clickCount)
            .apply()
    }

    fun loadCustomPreset(): ClickPreset? {
        if (!booleanPreference(KEY_CUSTOM_PRESET_EXISTS, false)) return null
        val preset = ClickPreset(
            minIntervalMs = longPreference(KEY_CUSTOM_MIN_INTERVAL, DEFAULT_MIN_INTERVAL),
            maxIntervalMs = longPreference(KEY_CUSTOM_MAX_INTERVAL, DEFAULT_MAX_INTERVAL),
            clickCount = intPreference(KEY_CUSTOM_CLICK_COUNT, DEFAULT_CLICK_COUNT),
        )
        val settings = ClickSettings(
            minIntervalMs = preset.minIntervalMs,
            maxIntervalMs = preset.maxIntervalMs,
            clickCount = preset.clickCount,
        )
        return preset.takeIf { SettingsValidator.isValid(settings) }
    }

    fun loadMarkerPosition(defaultX: Int, defaultY: Int): Pair<Int, Int> =
        intPreference(KEY_MARKER_X, defaultX) to
            intPreference(KEY_MARKER_Y, defaultY)

    fun saveMarkerPosition(x: Int, y: Int) {
        preferences.edit()
            .putInt(KEY_MARKER_X, x)
            .putInt(KEY_MARKER_Y, y)
            .apply()
    }

    fun isMarkerLocked(): Boolean = booleanPreference(KEY_MARKER_LOCKED, false)

    fun saveMarkerLocked(locked: Boolean) {
        preferences.edit().putBoolean(KEY_MARKER_LOCKED, locked).apply()
    }

    fun loadControlPosition(defaultX: Int, defaultY: Int): Pair<Int, Int> =
        intPreference(KEY_CONTROL_X, defaultX) to
            intPreference(KEY_CONTROL_Y, defaultY)

    fun saveControlPosition(x: Int, y: Int) {
        preferences.edit()
            .putInt(KEY_CONTROL_X, x)
            .putInt(KEY_CONTROL_Y, y)
            .apply()
    }

    private fun rawPreference(key: String): Any? = runCatching {
        preferences.all[key]
    }.getOrNull()

    private fun longPreference(key: String, defaultValue: Long): Long =
        when (val value = rawPreference(key)) {
            is Long -> value
            is Int -> value.toLong()
            is Number -> value.toLong()
            is String -> value.toLongOrNull() ?: defaultValue
            else -> defaultValue
        }

    private fun intPreference(key: String, defaultValue: Int): Int {
        val parsed = when (val value = rawPreference(key)) {
            is Int -> value.toLong()
            is Long -> value
            is Number -> value.toLong()
            is String -> value.toLongOrNull()
            else -> null
        } ?: return defaultValue
        return parsed.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt() ?: defaultValue
    }

    private fun booleanPreference(key: String, defaultValue: Boolean): Boolean =
        when (val value = rawPreference(key)) {
            is Boolean -> value
            is String -> value.toBooleanStrictOrNull() ?: defaultValue
            else -> defaultValue
        }

    companion object {
        private const val PREFERENCES_NAME = "taprepeat_settings"
        private const val KEY_MIN_INTERVAL = "min_interval_ms"
        private const val KEY_MAX_INTERVAL = "max_interval_ms"
        private const val KEY_CLICK_COUNT = "click_count"
        private const val KEY_START_DELAY = "start_delay_seconds"
        private const val KEY_MAX_RUNTIME = "max_runtime_minutes"
        private const val KEY_STOP_ON_SCREEN_OFF = "stop_on_screen_off"
        private const val KEY_AUTO_COLLAPSE_PANEL = "auto_collapse_panel"
        private const val KEY_HAPTIC_FEEDBACK = "haptic_feedback"
        private const val KEY_CUSTOM_PRESET_EXISTS = "custom_preset_exists"
        private const val KEY_CUSTOM_MIN_INTERVAL = "custom_min_interval_ms"
        private const val KEY_CUSTOM_MAX_INTERVAL = "custom_max_interval_ms"
        private const val KEY_CUSTOM_CLICK_COUNT = "custom_click_count"
        private const val KEY_MARKER_X = "marker_x"
        private const val KEY_MARKER_Y = "marker_y"
        private const val KEY_MARKER_LOCKED = "marker_locked"
        private const val KEY_CONTROL_X = "control_x"
        private const val KEY_CONTROL_Y = "control_y"

        const val DEFAULT_MIN_INTERVAL = 800L
        const val DEFAULT_MAX_INTERVAL = 1_200L
        const val DEFAULT_CLICK_COUNT = 0
        const val DEFAULT_START_DELAY_SECONDS = 3
        const val DEFAULT_MAX_RUNTIME_MINUTES = 0
    }
}
