package net.kitagy.taprepeat.model

import net.kitagy.taprepeat.R

data class ClickSettings(
    val minIntervalMs: Long,
    val maxIntervalMs: Long,
    val clickCount: Int,
    val startDelaySeconds: Int = 3,
    val maxRuntimeMinutes: Int = 0,
    val stopOnScreenOff: Boolean = true,
    val autoCollapsePanel: Boolean = true,
    val hapticFeedbackEnabled: Boolean = false,
)

data class ClickPreset(
    val minIntervalMs: Long,
    val maxIntervalMs: Long,
    val clickCount: Int,
)

object BuiltInPresets {
    val FAST = ClickPreset(250L, 450L, 0)
    val STANDARD = ClickPreset(800L, 1_200L, 0)
    val SLOW = ClickPreset(2_000L, 3_000L, 0)
}

enum class SettingsField {
    MIN_INTERVAL,
    MAX_INTERVAL,
    CLICK_COUNT,
    START_DELAY,
    MAX_RUNTIME,
}

sealed interface SettingsValidationResult {
    data class Valid(val settings: ClickSettings) : SettingsValidationResult
    data class Invalid(val errors: Map<SettingsField, Int>) : SettingsValidationResult
}

object SettingsValidator {
    const val MIN_INTERVAL_MS = 1L
    const val MAX_INTERVAL_MS = 3_600_000L
    const val MAX_CLICK_COUNT = 1_000_000
    const val MAX_RUNTIME_MINUTES = 1_440
    val VALID_START_DELAYS = setOf(0, 3, 5)

    fun validate(
        minIntervalText: String,
        maxIntervalText: String,
        clickCountText: String,
        maxRuntimeText: String = "0",
        startDelaySeconds: Int = 3,
        stopOnScreenOff: Boolean = true,
        autoCollapsePanel: Boolean = true,
        hapticFeedbackEnabled: Boolean = false,
    ): SettingsValidationResult {
        val errors = linkedMapOf<SettingsField, Int>()
        val minInterval = minIntervalText.trim().toLongOrNull()
        val maxInterval = maxIntervalText.trim().toLongOrNull()
        val clickCount = clickCountText.trim().toIntOrNull()
        val maxRuntime = maxRuntimeText.trim().toIntOrNull()

        if (minInterval == null || minInterval !in MIN_INTERVAL_MS..MAX_INTERVAL_MS) {
            errors[SettingsField.MIN_INTERVAL] = R.string.error_interval_range
        }
        if (maxInterval == null || maxInterval !in MIN_INTERVAL_MS..MAX_INTERVAL_MS) {
            errors[SettingsField.MAX_INTERVAL] = R.string.error_interval_range
        }
        if (clickCount == null || clickCount !in 0..MAX_CLICK_COUNT) {
            errors[SettingsField.CLICK_COUNT] = R.string.error_click_count_range
        }
        if (maxRuntime == null || maxRuntime !in 0..MAX_RUNTIME_MINUTES) {
            errors[SettingsField.MAX_RUNTIME] = R.string.error_runtime_range
        }
        if (startDelaySeconds !in VALID_START_DELAYS) {
            errors[SettingsField.START_DELAY] = R.string.error_start_delay
        }
        if (
            minInterval != null &&
            maxInterval != null &&
            minInterval in MIN_INTERVAL_MS..MAX_INTERVAL_MS &&
            maxInterval in MIN_INTERVAL_MS..MAX_INTERVAL_MS &&
            minInterval > maxInterval
        ) {
            errors[SettingsField.MAX_INTERVAL] = R.string.error_interval_order
        }

        return if (errors.isEmpty()) {
            SettingsValidationResult.Valid(
                ClickSettings(
                    minIntervalMs = checkNotNull(minInterval),
                    maxIntervalMs = checkNotNull(maxInterval),
                    clickCount = checkNotNull(clickCount),
                    startDelaySeconds = startDelaySeconds,
                    maxRuntimeMinutes = checkNotNull(maxRuntime),
                    stopOnScreenOff = stopOnScreenOff,
                    autoCollapsePanel = autoCollapsePanel,
                    hapticFeedbackEnabled = hapticFeedbackEnabled,
                ),
            )
        } else {
            SettingsValidationResult.Invalid(errors)
        }
    }

    fun isValid(settings: ClickSettings): Boolean =
        settings.minIntervalMs in MIN_INTERVAL_MS..MAX_INTERVAL_MS &&
            settings.maxIntervalMs in MIN_INTERVAL_MS..MAX_INTERVAL_MS &&
            settings.minIntervalMs <= settings.maxIntervalMs &&
            settings.clickCount in 0..MAX_CLICK_COUNT &&
            settings.startDelaySeconds in VALID_START_DELAYS &&
            settings.maxRuntimeMinutes in 0..MAX_RUNTIME_MINUTES
}
