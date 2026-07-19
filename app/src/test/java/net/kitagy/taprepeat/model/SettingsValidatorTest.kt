package net.kitagy.taprepeat.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsValidatorTest {
    @Test
    fun acceptsValidFiniteSettings() {
        val result = SettingsValidator.validate("800", "1200", "25")
        assertTrue(result is SettingsValidationResult.Valid)
        assertEquals(
            ClickSettings(800, 1200, 25),
            (result as SettingsValidationResult.Valid).settings,
        )
    }

    @Test
    fun acceptsZeroAsUnlimitedCount() {
        val result = SettingsValidator.validate("1", "1", "0")
        assertTrue(result is SettingsValidationResult.Valid)
    }

    @Test
    fun acceptsSafetyAndCountdownSettings() {
        val result = SettingsValidator.validate(
            minIntervalText = "800",
            maxIntervalText = "1200",
            clickCountText = "10",
            maxRuntimeText = "30",
            startDelaySeconds = 5,
            stopOnScreenOff = true,
            autoCollapsePanel = true,
            hapticFeedbackEnabled = true,
        )
        assertEquals(
            ClickSettings(800, 1200, 10, 5, 30, true, true, true),
            (result as SettingsValidationResult.Valid).settings,
        )
    }

    @Test
    fun rejectsMinimumGreaterThanMaximum() {
        val result = SettingsValidator.validate("1201", "1200", "1")
        assertTrue(result is SettingsValidationResult.Invalid)
        assertTrue(
            (result as SettingsValidationResult.Invalid).errors.containsKey(
                SettingsField.MAX_INTERVAL,
            ),
        )
    }

    @Test
    fun rejectsBlankAndNonNumericValues() {
        val result = SettingsValidator.validate("", "abc", "-")
        assertTrue(result is SettingsValidationResult.Invalid)
        assertEquals(3, (result as SettingsValidationResult.Invalid).errors.size)
    }

    @Test
    fun rejectsInvalidCountdownAndRuntime() {
        val result = SettingsValidator.validate(
            minIntervalText = "800",
            maxIntervalText = "1200",
            clickCountText = "0",
            maxRuntimeText = "1441",
            startDelaySeconds = 2,
        )
        val errors = (result as SettingsValidationResult.Invalid).errors
        assertTrue(errors.containsKey(SettingsField.MAX_RUNTIME))
        assertTrue(errors.containsKey(SettingsField.START_DELAY))
    }

    @Test
    fun validatesStoredValueBounds() {
        assertTrue(SettingsValidator.isValid(ClickSettings(800, 1200, 0)))
        assertFalse(SettingsValidator.isValid(ClickSettings(0, 1200, 1)))
        assertFalse(SettingsValidator.isValid(ClickSettings(1200, 800, 1)))
        assertFalse(SettingsValidator.isValid(ClickSettings(800, 1200, -1)))
        assertFalse(SettingsValidator.isValid(ClickSettings(800, 1200, 0, 2)))
        assertFalse(SettingsValidator.isValid(ClickSettings(800, 1200, 0, 3, 1_441)))
    }
}
