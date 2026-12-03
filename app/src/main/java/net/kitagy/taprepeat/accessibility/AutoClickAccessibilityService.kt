package net.kitagy.taprepeat.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import net.kitagy.taprepeat.R
import net.kitagy.taprepeat.automation.EngineSnapshot
import net.kitagy.taprepeat.automation.EngineState
import net.kitagy.taprepeat.automation.RunPhase
import net.kitagy.taprepeat.data.SettingsRepository
import net.kitagy.taprepeat.model.ClickSettings
import net.kitagy.taprepeat.model.SettingsValidator
import net.kitagy.taprepeat.overlay.OverlayController
import kotlin.random.Random

/** Dispatches user-configured one-point tap gestures without reading screen content. */
class AutoClickAccessibilityService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var repository: SettingsRepository
    private lateinit var overlayController: OverlayController

    private var isRunning = false
    private var runGeneration = 0L
    private var completedClicks = 0
    private var screenReceiverRegistered = false
    private var activeSettings = ClickSettings(
        minIntervalMs = SettingsRepository.DEFAULT_MIN_INTERVAL,
        maxIntervalMs = SettingsRepository.DEFAULT_MAX_INTERVAL,
        clickCount = SettingsRepository.DEFAULT_CLICK_COUNT,
    )

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (
                intent?.action == Intent.ACTION_SCREEN_OFF &&
                isRunning &&
                activeSettings.stopOnScreenOff
            ) {
                stopClicking(R.string.state_screen_off_stopped)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        repository = SettingsRepository(this)
        overlayController = OverlayController(
            context = this,
            onToggleRequested = {
                if (isRunning) stopClicking() else startClicking()
            },
            onImmediateStopRequested = {
                // Closing the panel or pressing "Stop now" while idle must not
                // overwrite the last result (for example "Tap count completed").
                if (isRunning) stopClicking(R.string.state_quick_stopped)
            },
        )
        registerScreenStateReceiver()

        // AccessibilityService may reconnect after a reboot. It must always start stopped.
        isRunning = false
        runGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        publish(EngineSnapshot(RunPhase.STOPPED, R.string.state_stopped))
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Deliberately empty: this app never reads screen content or accessibility events.
    }

    override fun onInterrupt() {
        if (isRunning) stopClicking(R.string.state_accessibility_interrupted)
    }

    fun showOverlay(): Boolean {
        if (!::overlayController.isInitialized) return false
        val shown = overlayController.show()
        if (!shown) {
            publish(EngineSnapshot(RunPhase.ERROR, R.string.state_overlay_permission_required))
        }
        return shown
    }

    fun refreshOverlayLocale() {
        if (!::overlayController.isInitialized) return
        overlayController.refreshLocale()
        overlayController.update(EngineState.current)
    }

    fun startClicking() {
        if (isRunning || !::overlayController.isInitialized) return
        if (!overlayController.isShowing && !overlayController.show()) {
            publish(EngineSnapshot(RunPhase.ERROR, R.string.state_overlay_unavailable))
            return
        }

        val settings = repository.loadSettings()
        if (!SettingsValidator.isValid(settings)) {
            publish(EngineSnapshot(RunPhase.ERROR, R.string.state_invalid_saved_settings))
            return
        }

        activeSettings = settings
        completedClicks = 0
        isRunning = true
        val generation = ++runGeneration
        if (settings.startDelaySeconds > 0) {
            runCountdown(generation, settings.startDelaySeconds)
        } else {
            beginClicking(generation)
        }
    }

    fun stopClicking(messageResId: Int = R.string.state_stopped) {
        isRunning = false
        runGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        publish(
            EngineSnapshot(
                phase = RunPhase.STOPPED,
                messageResId = messageResId,
                completedClicks = completedClicks,
                targetClicks = activeSettings.clickCount,
            ),
        )
    }

    private fun runCountdown(generation: Long, secondsRemaining: Int) {
        if (!isCurrentRun(generation)) return
        publish(
            EngineSnapshot(
                phase = RunPhase.COUNTDOWN,
                messageResId = R.string.state_countdown,
                messageArgs = listOf(secondsRemaining),
                completedClicks = completedClicks,
                targetClicks = activeSettings.clickCount,
            ),
        )
        mainHandler.postDelayed(
            {
                if (!isCurrentRun(generation)) return@postDelayed
                if (secondsRemaining > 1) {
                    runCountdown(generation, secondsRemaining - 1)
                } else {
                    beginClicking(generation)
                }
            },
            ONE_SECOND_MS,
        )
    }

    private fun beginClicking(generation: Long) {
        if (!isCurrentRun(generation)) return
        if (shouldStopForScreenState()) {
            stopClicking(R.string.state_unlock_before_start)
            return
        }
        if (activeSettings.maxRuntimeMinutes > 0) {
            val maxRuntimeMs = activeSettings.maxRuntimeMinutes.toLong() * MINUTE_MS
            mainHandler.postDelayed(
                {
                    if (isCurrentRun(generation)) {
                        stopClicking(R.string.state_runtime_limit)
                    }
                },
                maxRuntimeMs,
            )
        }
        scheduleNextClick(generation)
    }

    private fun scheduleNextClick(generation: Long) {
        if (!isCurrentRun(generation)) return
        if (shouldStopForScreenState()) {
            stopClicking(R.string.state_screen_off_stopped)
            return
        }
        val delay = if (activeSettings.minIntervalMs == activeSettings.maxIntervalMs) {
            activeSettings.minIntervalMs
        } else {
            Random.nextLong(activeSettings.minIntervalMs, activeSettings.maxIntervalMs + 1)
        }

        publish(
            EngineSnapshot(
                phase = RunPhase.WAITING,
                messageResId = R.string.state_waiting,
                messageArgs = listOf(delay),
                completedClicks = completedClicks,
                targetClicks = activeSettings.clickCount,
            ),
        )
        mainHandler.postDelayed(
            { if (isCurrentRun(generation)) dispatchClick(generation) },
            delay,
        )
    }

    private fun dispatchClick(generation: Long) {
        if (!isCurrentRun(generation)) return
        if (shouldStopForScreenState()) {
            stopClicking(R.string.state_screen_off_stopped)
            return
        }
        val (x, y) = overlayController.markerCenterOnScreen() ?: run {
            stopWithError(R.string.state_target_unavailable)
            return
        }

        publish(
            EngineSnapshot(
                phase = RunPhase.DISPATCHING,
                messageResId = R.string.state_tapping,
                completedClicks = completedClicks,
                targetClicks = activeSettings.clickCount,
            ),
        )

        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, TAP_DURATION_MS))
            .build()

        val accepted = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (!isCurrentRun(generation)) return
                    completedClicks++
                    if (activeSettings.clickCount > 0 && completedClicks >= activeSettings.clickCount) {
                        finishNormally()
                    } else {
                        scheduleNextClick(generation)
                    }
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (isCurrentRun(generation)) {
                        stopWithError(R.string.state_gesture_cancelled)
                    }
                }
            },
            mainHandler,
        )

        if (!accepted) {
            stopWithError(R.string.state_gesture_failed)
        }
    }

    private fun shouldStopForScreenState(): Boolean {
        if (!activeSettings.stopOnScreenOff) return false
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        return !powerManager.isInteractive || keyguardManager.isKeyguardLocked
    }

    private fun finishNormally() {
        isRunning = false
        runGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        publish(
            EngineSnapshot(
                phase = RunPhase.COMPLETED,
                messageResId = R.string.state_completed,
                completedClicks = completedClicks,
                targetClicks = activeSettings.clickCount,
            ),
        )
    }

    private fun stopWithError(messageResId: Int) {
        isRunning = false
        runGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        publish(
            EngineSnapshot(
                phase = RunPhase.ERROR,
                messageResId = messageResId,
                completedClicks = completedClicks,
                targetClicks = activeSettings.clickCount,
            ),
        )
    }

    private fun isCurrentRun(generation: Long): Boolean =
        isRunning && generation == runGeneration

    private fun publish(snapshot: EngineSnapshot) {
        EngineState.publish(snapshot)
        if (::overlayController.isInitialized) {
            overlayController.update(snapshot)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::overlayController.isInitialized) {
            refreshOverlayLocale()
        }
    }

    private fun registerScreenStateReceiver() {
        if (screenReceiverRegistered) return
        ContextCompat.registerReceiver(
            this,
            screenStateReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_EXPORTED,
        )
        screenReceiverRegistered = true
    }

    private fun unregisterScreenStateReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { unregisterReceiver(screenStateReceiver) }
        screenReceiverRegistered = false
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanUp(R.string.state_accessibility_disabled)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanUp(R.string.state_service_stopped)
        super.onDestroy()
    }

    private fun cleanUp(messageResId: Int) {
        isRunning = false
        runGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        unregisterScreenStateReceiver()
        if (::overlayController.isInitialized) overlayController.hide()
        if (instance === this) instance = null
        EngineState.publish(
            EngineSnapshot(
                phase = RunPhase.STOPPED,
                messageResId = messageResId,
                completedClicks = completedClicks,
                targetClicks = activeSettings.clickCount,
            ),
        )
    }

    companion object {
        private const val TAP_DURATION_MS = 40L
        private const val ONE_SECOND_MS = 1_000L
        private const val MINUTE_MS = 60_000L

        @Volatile
        private var instance: AutoClickAccessibilityService? = null

        fun connectedInstance(): AutoClickAccessibilityService? = instance
    }
}
