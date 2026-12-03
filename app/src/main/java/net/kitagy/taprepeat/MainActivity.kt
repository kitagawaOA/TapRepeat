package net.kitagy.taprepeat

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import net.kitagy.taprepeat.accessibility.AutoClickAccessibilityService
import net.kitagy.taprepeat.automation.EngineSnapshot
import net.kitagy.taprepeat.automation.EngineState
import net.kitagy.taprepeat.data.SettingsRepository
import net.kitagy.taprepeat.databinding.ActivityMainBinding
import net.kitagy.taprepeat.model.BuiltInPresets
import net.kitagy.taprepeat.model.ClickPreset
import net.kitagy.taprepeat.model.SettingsField
import net.kitagy.taprepeat.model.SettingsValidationResult
import net.kitagy.taprepeat.model.SettingsValidator
import kotlin.math.max

/** Hosts the settings form and guides the user through the required Android permissions. */
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: SettingsRepository
    private val mainHandler = Handler(Looper.getMainLooper())
    private var permissionFlowActive = false
    private var selectedStartDelaySeconds = SettingsRepository.DEFAULT_START_DELAY_SECONDS
    private var applyingPreset = false

    private val stateListener: (EngineSnapshot) -> Unit = { snapshot ->
        runOnUiThread { showEngineState(snapshot) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (AppCompatDelegate.getApplicationLocales().isEmpty) {
            AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.forLanguageTags(DEFAULT_LANGUAGE_TAG),
            )
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySafeAreaInsets()
        repository = SettingsRepository(this)

        binding.versionText.text = getString(R.string.app_version, BuildConfig.VERSION_NAME)

        configureFormListeners()
        loadSettingsIntoForm()
        binding.saveButton.setOnClickListener {
            saveSettings(showConfirmation = true, saveAsCustomPreset = true)
        }
        binding.showOverlayButton.setOnClickListener {
            if (saveSettings(showConfirmation = false, saveAsCustomPreset = false)) {
                permissionFlowActive = true
                continuePermissionFlow()
            }
        }
        refreshPermissionStatus()
        showEngineState(EngineState.current)
    }

    override fun onStart() {
        super.onStart()
        EngineState.subscribe(stateListener)
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatus()
        if (permissionFlowActive && isAccessibilityServiceEnabled()) {
            continuePermissionFlow()
        }
    }

    override fun onStop() {
        EngineState.unsubscribe(stateListener)
        super.onStop()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun configureFormListeners() {
        configureLanguageSelector()
        binding.startDelayGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            selectedStartDelaySeconds = when (checkedId) {
                R.id.delayZeroButton -> 0
                R.id.delayFiveButton -> 5
                else -> 3
            }
        }
        binding.presetFastButton.setOnClickListener {
            applyPreset(BuiltInPresets.FAST, R.id.presetFastButton)
        }
        binding.presetStandardButton.setOnClickListener {
            applyPreset(BuiltInPresets.STANDARD, R.id.presetStandardButton)
        }
        binding.presetSlowButton.setOnClickListener {
            applyPreset(BuiltInPresets.SLOW, R.id.presetSlowButton)
        }
        binding.presetMyButton.setOnClickListener {
            val preset = repository.loadCustomPreset()
            if (preset == null) {
                binding.presetGroup.clearChecked()
                toast(getString(R.string.my_preset_missing))
            } else {
                applyPreset(preset, R.id.presetMyButton)
            }
        }
        // Keep the highlighted preset in sync with the values actually entered,
        // so a manual edit never leaves a stale preset selected.
        listOf(
            binding.minIntervalInput,
            binding.maxIntervalInput,
            binding.clickCountInput,
        ).forEach { input ->
            input.doAfterTextChanged {
                if (!applyingPreset) selectPresetMatchingInputs()
            }
        }
    }

    private fun configureLanguageSelector() {
        val currentLanguage = AppCompatDelegate.getApplicationLocales()
            .get(0)
            ?.language
            ?: DEFAULT_LANGUAGE_TAG
        binding.languageGroup.check(
            if (currentLanguage == JAPANESE_LANGUAGE_TAG) {
                R.id.languageJapaneseButton
            } else {
                R.id.languageEnglishButton
            },
        )
        binding.languageGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val languageTag = if (checkedId == R.id.languageJapaneseButton) {
                JAPANESE_LANGUAGE_TAG
            } else {
                DEFAULT_LANGUAGE_TAG
            }
            val selectedLanguage = AppCompatDelegate.getApplicationLocales()
                .get(0)
                ?.language
            if (selectedLanguage == languageTag) return@addOnButtonCheckedListener
            AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.forLanguageTags(languageTag),
            )
            AutoClickAccessibilityService.connectedInstance()?.refreshOverlayLocale()
        }
    }

    private fun loadSettingsIntoForm() {
        val settings = repository.loadSettings()
        binding.minIntervalInput.setText(getString(R.string.integer_value, settings.minIntervalMs))
        binding.maxIntervalInput.setText(getString(R.string.integer_value, settings.maxIntervalMs))
        binding.clickCountInput.setText(getString(R.string.integer_value, settings.clickCount))
        binding.maxRuntimeInput.setText(
            getString(R.string.integer_value, settings.maxRuntimeMinutes),
        )
        binding.stopOnScreenOffSwitch.isChecked = settings.stopOnScreenOff
        binding.autoCollapseSwitch.isChecked = settings.autoCollapsePanel
        binding.hapticFeedbackSwitch.isChecked = settings.hapticFeedbackEnabled
        binding.startDelayGroup.check(
            when (settings.startDelaySeconds) {
                0 -> R.id.delayZeroButton
                5 -> R.id.delayFiveButton
                else -> R.id.delayThreeButton
            },
        )
    }

    private fun selectPresetMatchingInputs() {
        val minInterval = binding.minIntervalInput.text?.toString()?.trim()?.toLongOrNull()
        val maxInterval = binding.maxIntervalInput.text?.toString()?.trim()?.toLongOrNull()
        val clickCount = binding.clickCountInput.text?.toString()?.trim()?.toIntOrNull()
        if (minInterval == null || maxInterval == null || clickCount == null) {
            binding.presetGroup.clearChecked()
            return
        }
        selectMatchingPreset(ClickPreset(minInterval, maxInterval, clickCount))
    }

    private fun selectMatchingPreset(current: ClickPreset) {
        val matchingButtons = listOf(
            R.id.presetFastButton to BuiltInPresets.FAST,
            R.id.presetStandardButton to BuiltInPresets.STANDARD,
            R.id.presetSlowButton to BuiltInPresets.SLOW,
            R.id.presetMyButton to repository.loadCustomPreset(),
        ).filter { (_, preset) -> preset == current }.map { (buttonId, _) -> buttonId }

        // Keep the user's choice when a custom preset equals a built-in one.
        if (binding.presetGroup.checkedButtonId in matchingButtons) return
        val presetButton = matchingButtons.firstOrNull()
        if (presetButton == null) {
            binding.presetGroup.clearChecked()
        } else {
            binding.presetGroup.check(presetButton)
        }
    }

    private fun applyPreset(preset: ClickPreset, presetButtonId: Int) {
        applyingPreset = true
        try {
            binding.minIntervalInput.setText(getString(R.string.integer_value, preset.minIntervalMs))
            binding.maxIntervalInput.setText(getString(R.string.integer_value, preset.maxIntervalMs))
            binding.clickCountInput.setText(getString(R.string.integer_value, preset.clickCount))
        } finally {
            applyingPreset = false
        }
        // Tapping an already selected preset would otherwise toggle it off.
        binding.presetGroup.check(presetButtonId)
        clearInputErrors()
    }

    private fun saveSettings(
        showConfirmation: Boolean,
        saveAsCustomPreset: Boolean,
    ): Boolean {
        clearInputErrors()
        return when (
            val result = SettingsValidator.validate(
                minIntervalText = binding.minIntervalInput.text?.toString().orEmpty(),
                maxIntervalText = binding.maxIntervalInput.text?.toString().orEmpty(),
                clickCountText = binding.clickCountInput.text?.toString().orEmpty(),
                maxRuntimeText = binding.maxRuntimeInput.text?.toString().orEmpty(),
                startDelaySeconds = selectedStartDelaySeconds,
                stopOnScreenOff = binding.stopOnScreenOffSwitch.isChecked,
                autoCollapsePanel = binding.autoCollapseSwitch.isChecked,
                hapticFeedbackEnabled = binding.hapticFeedbackSwitch.isChecked,
            )
        ) {
            is SettingsValidationResult.Valid -> {
                repository.saveSettings(result.settings)
                if (saveAsCustomPreset) {
                    repository.saveCustomPreset(result.settings)
                    binding.presetGroup.check(R.id.presetMyButton)
                }
                if (showConfirmation) toast(getString(R.string.saved))
                true
            }

            is SettingsValidationResult.Invalid -> {
                result.errors.forEach { (field, error) ->
                    when (field) {
                        SettingsField.MIN_INTERVAL -> binding.minIntervalLayout.error = getString(error)
                        SettingsField.MAX_INTERVAL -> binding.maxIntervalLayout.error = getString(error)
                        SettingsField.CLICK_COUNT -> binding.clickCountLayout.error = getString(error)
                        SettingsField.MAX_RUNTIME -> binding.maxRuntimeLayout.error = getString(error)
                        SettingsField.START_DELAY -> toast(getString(error))
                    }
                }
                false
            }
        }
    }

    private fun clearInputErrors() {
        binding.minIntervalLayout.error = null
        binding.maxIntervalLayout.error = null
        binding.clickCountLayout.error = null
        binding.maxRuntimeLayout.error = null
    }

    private fun continuePermissionFlow() {
        refreshPermissionStatus()
        if (!isAccessibilityServiceEnabled()) {
            toast(getString(R.string.permission_accessibility_prompt))
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            toast(getString(R.string.permission_overlay_prompt))
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName"),
            )
            startActivity(intent)
            return
        }

        showOverlayWithRetry(remainingAttempts = 12)
    }

    private fun showOverlayWithRetry(remainingAttempts: Int) {
        val service = AutoClickAccessibilityService.connectedInstance()
        if (service != null) {
            permissionFlowActive = false
            if (service.showOverlay()) {
                toast(getString(R.string.overlay_shown))
            } else {
                toast(getString(R.string.overlay_show_failed))
            }
            refreshPermissionStatus()
            return
        }

        if (remainingAttempts <= 0) {
            permissionFlowActive = false
            toast(getString(R.string.service_connecting))
            return
        }
        mainHandler.postDelayed(
            { showOverlayWithRetry(remainingAttempts - 1) },
            SERVICE_RETRY_DELAY_MS,
        )
    }

    private fun refreshPermissionStatus() {
        val accessibilityEnabled = isAccessibilityServiceEnabled()
        val overlayGranted = Settings.canDrawOverlays(this)
        binding.accessibilityStatusText.text = getString(
            R.string.status_value,
            getString(R.string.accessibility_status),
            getString(if (accessibilityEnabled) R.string.enabled else R.string.disabled),
        )
        binding.overlayStatusText.text = getString(
            R.string.status_value,
            getString(R.string.overlay_status),
            getString(if (overlayGranted) R.string.granted else R.string.not_granted),
        )
        binding.accessibilityStatusText.setTextColor(statusColor(accessibilityEnabled))
        binding.overlayStatusText.setTextColor(statusColor(overlayGranted))
    }

    private fun showEngineState(snapshot: EngineSnapshot) {
        binding.executionStatusText.text = getString(
            R.string.status_value,
            getString(R.string.execution_status),
            snapshot.message(this),
        )
        binding.executionStatusText.setTextColor(
            ContextCompat.getColor(
                this,
                if (snapshot.isRunning) R.color.accent_cyan else R.color.text_secondary,
            ),
        )
    }

    private fun applySafeAreaInsets() {
        val root = binding.rootScroll
        val initialLeft = root.paddingLeft
        val initialTop = root.paddingTop
        val initialRight = root.paddingRight
        val initialBottom = root.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
            val safeInsets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout(),
            )
            val imeInsets = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
            view.updatePadding(
                left = initialLeft + safeInsets.left,
                top = initialTop + safeInsets.top,
                right = initialRight + safeInsets.right,
                bottom = initialBottom + max(safeInsets.bottom, imeInsets.bottom),
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun statusColor(isReady: Boolean): Int = ContextCompat.getColor(
        this,
        if (isReady) R.color.accent_cyan else R.color.accent_rose,
    )

    private fun isAccessibilityServiceEnabled(): Boolean {
        val manager = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val expected = ComponentName(this, AutoClickAccessibilityService::class.java)
        return manager
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { info ->
                val serviceInfo = info.resolveInfo.serviceInfo
                ComponentName(serviceInfo.packageName, serviceInfo.name) == expected
            }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val SERVICE_RETRY_DELAY_MS = 250L
        private const val DEFAULT_LANGUAGE_TAG = "en"
        private const val JAPANESE_LANGUAGE_TAG = "ja"
    }
}
