package net.kitagy.taprepeat.overlay

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import net.kitagy.taprepeat.BuildConfig
import net.kitagy.taprepeat.R
import net.kitagy.taprepeat.automation.EngineSnapshot
import net.kitagy.taprepeat.automation.EngineState
import net.kitagy.taprepeat.automation.RunPhase
import net.kitagy.taprepeat.data.SettingsRepository
import net.kitagy.taprepeat.localization.localizedForApp
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Owns the draggable tap target and the floating start and stop controls. */
class OverlayController(
    context: Context,
    private val onToggleRequested: () -> Unit,
    private val onImmediateStopRequested: () -> Unit,
) {
    private val baseContext = context
    private var themedContext = ContextThemeWrapper(
        context.localizedForApp(),
        R.style.Theme_TapRepeat,
    )
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val repository = SettingsRepository(context)

    private var markerView: FrameLayout? = null
    private var markerTargetView: TargetMarkerView? = null
    private var markerLayoutParams: WindowManager.LayoutParams? = null
    private var markerLocked = false
    private var controlRoot: FrameLayout? = null
    private var fullPanel: MaterialCardView? = null
    private var compactPanel: FrameLayout? = null
    private var controlLayoutParams: WindowManager.LayoutParams? = null
    private var markerLockGlyph: LockGlyphView? = null
    private var statusOrb: StatusOrbView? = null
    private var statusText: TextView? = null
    private var progressText: TextView? = null
    private var toggleButton: MaterialButton? = null
    private var lastSnapshot = EngineState.current
    private var isCollapsed = false
    private var autoCollapseHandledForRun = false
    private var controlEdge = ControlEdge.RIGHT

    val isShowing: Boolean
        get() = markerView != null && controlRoot != null

    fun show(): Boolean {
        if (isShowing) return true
        if (!Settings.canDrawOverlays(themedContext)) return false

        return try {
            addMarker()
            addControls()
            update(lastSnapshot)
            true
        } catch (_: SecurityException) {
            hide()
            false
        } catch (_: WindowManager.BadTokenException) {
            hide()
            false
        }
    }

    fun hide() {
        markerView?.let { removeViewSafely(it) }
        controlRoot?.let { removeViewSafely(it) }
        markerView = null
        markerTargetView = null
        markerLayoutParams = null
        controlRoot = null
        fullPanel = null
        compactPanel = null
        controlLayoutParams = null
        markerLockGlyph = null
        statusOrb = null
        statusText = null
        progressText = null
        toggleButton = null
        isCollapsed = false
        autoCollapseHandledForRun = false
    }

    fun refreshLocale() {
        val wasShowing = isShowing
        if (wasShowing) hide()
        themedContext = ContextThemeWrapper(
            baseContext.localizedForApp(),
            R.style.Theme_TapRepeat,
        )
        if (wasShowing) show()
    }

    fun update(snapshot: EngineSnapshot) {
        lastSnapshot = snapshot
        statusOrb?.setPhase(snapshot.phase)
        statusText?.apply {
            text = snapshot.message(themedContext)
            setTextColor(
                ContextCompat.getColor(
                    themedContext,
                    when (snapshot.phase) {
                        RunPhase.COUNTDOWN, RunPhase.COMPLETED -> R.color.accent_violet
                        RunPhase.WAITING, RunPhase.DISPATCHING -> R.color.accent_cyan
                        RunPhase.ERROR -> R.color.accent_rose
                        RunPhase.STOPPED -> R.color.control_text_primary
                    },
                ),
            )
        }
        progressText?.text = if (snapshot.targetClicks == 0) {
            themedContext.getString(R.string.overlay_count_unlimited, snapshot.completedClicks)
        } else {
            themedContext.getString(
                R.string.overlay_count_limited,
                snapshot.completedClicks,
                snapshot.targetClicks,
            )
        }
        toggleButton?.apply {
            setText(if (snapshot.isRunning) R.string.overlay_stop else R.string.overlay_start)
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(
                    themedContext,
                    if (snapshot.isRunning) R.color.control_toggle_stop else R.color.control_primary,
                ),
            )
            setTextColor(
                ContextCompat.getColor(
                    themedContext,
                    if (snapshot.isRunning) R.color.control_text_primary else R.color.on_control_drag_handle,
                ),
            )
        }

        if (!snapshot.isRunning) {
            autoCollapseHandledForRun = false
            setCollapsed(false)
        } else if (
            snapshot.phase != RunPhase.COUNTDOWN &&
            !autoCollapseHandledForRun
        ) {
            autoCollapseHandledForRun = true
            if (repository.loadSettings().autoCollapsePanel) setCollapsed(true)
        }
        setMarkerInteraction()
    }

    fun markerCenterOnScreen(): Pair<Float, Float>? {
        val marker = markerView ?: return null
        if (!marker.isAttachedToWindow) return null
        val location = IntArray(2)
        marker.getLocationOnScreen(location)
        return (location[0] + marker.width / 2f) to (location[1] + marker.height / 2f)
    }

    private fun addMarker() {
        markerLocked = repository.isMarkerLocked()
        val size = dp(MARKER_TOUCH_SIZE_DP)
        val visualSize = dp(MARKER_VISUAL_SIZE_DP)
        val target = TargetMarkerView(themedContext).apply { setLocked(markerLocked) }
        val marker = FrameLayout(themedContext).apply {
            contentDescription = themedContext.getString(
                if (markerLocked) R.string.marker_locked_description else R.string.marker_description,
            )
            alpha = if (markerLocked) MARKER_LOCKED_ALPHA else MARKER_STOPPED_ALPHA
            isClickable = true
            addView(
                target,
                FrameLayout.LayoutParams(visualSize, visualSize, Gravity.CENTER),
            )
        }

        val metrics = themedContext.resources.displayMetrics
        val defaultX = metrics.widthPixels / 2 - size / 2
        val defaultY = metrics.heightPixels / 3 - size / 2
        val saved = repository.loadMarkerPosition(defaultX, defaultY)
        val params = baseLayoutParams(size, size).apply {
            gravity = Gravity.TOP or Gravity.START
            x = saved.first.coerceIn(0, (metrics.widthPixels - size).coerceAtLeast(0))
            y = saved.second.coerceIn(0, (metrics.heightPixels - size).coerceAtLeast(0))
        }

        installMarkerDragListener(marker, params)
        windowManager.addView(marker, params)
        markerView = marker
        markerTargetView = target
        markerLayoutParams = params
    }

    private fun installMarkerDragListener(
        marker: View,
        params: WindowManager.LayoutParams,
    ) {
        var startRawX = 0f
        var startRawY = 0f
        var startX = 0
        var startY = 0

        marker.setOnTouchListener { _, event ->
            if (lastSnapshot.isRunning || markerLocked) return@setOnTouchListener false

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val metrics = themedContext.resources.displayMetrics
                    val markerWidth = marker.width.coerceAtLeast(dp(MARKER_TOUCH_SIZE_DP))
                    val markerHeight = marker.height.coerceAtLeast(dp(MARKER_TOUCH_SIZE_DP))
                    params.x = (startX + event.rawX - startRawX).roundToInt()
                        .coerceIn(0, (metrics.widthPixels - markerWidth).coerceAtLeast(0))
                    params.y = (startY + event.rawY - startRawY).roundToInt()
                        .coerceIn(0, (metrics.heightPixels - markerHeight).coerceAtLeast(0))
                    windowManager.updateViewLayout(marker, params)
                    true
                }

                MotionEvent.ACTION_UP -> {
                    repository.saveMarkerPosition(params.x, params.y)
                    marker.performClick()
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    repository.saveMarkerPosition(params.x, params.y)
                    true
                }

                else -> false
            }
        }
    }

    private fun addControls() {
        isCollapsed = false
        val root = FrameLayout(themedContext)
        val full = createFullPanel()
        val compact = createCompactPanel()
        root.addView(full)
        root.addView(compact)
        compact.visibility = View.GONE

        val safeInsets = safeScreenInsets()
        val params = baseLayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val metrics = themedContext.resources.displayMetrics
            val defaultX = metrics.widthPixels - dp(CONTROL_PANEL_WIDTH_DP) - safeInsets.right - dp(8)
            val defaultY = safeInsets.top + dp(14)
            val saved = repository.loadControlPosition(defaultX, defaultY)
            controlEdge = if (saved.first + dp(CONTROL_PANEL_WIDTH_DP) / 2 < metrics.widthPixels / 2) {
                ControlEdge.LEFT
            } else {
                ControlEdge.RIGHT
            }
            x = saved.first
            y = saved.second
        }

        val dragHandle = full.getTag(R.id.overlay_drag_handle_tag) as View
        val compactStop = compact.getTag(R.id.overlay_compact_stop_tag) as View
        installControlDragListener(dragHandle, root, params)
        installCompactDragListener(compactStop, root, params)
        windowManager.addView(root, params)
        controlRoot = root
        fullPanel = full
        compactPanel = compact
        controlLayoutParams = params
        root.post { snapControlToNearestEdge(root, params, save = false) }
    }

    private fun createFullPanel(): MaterialCardView {
        val content = LinearLayout(themedContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = panelGradient(dp(24))
        }
        val headerRow = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dragHandle = DragHandleView(themedContext).apply {
            id = R.id.overlay_drag_handle_tag
            isClickable = true
            contentDescription = themedContext.getString(R.string.drag_panel_description)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    ContextCompat.getColor(themedContext, R.color.control_drag_handle),
                    ContextCompat.getColor(themedContext, R.color.accent_cyan_dark),
                ),
            ).apply {
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), color(R.color.control_panel_outline))
            }
        }
        headerRow.addView(dragHandle, LinearLayout.LayoutParams(dp(38), dp(32)))
        headerRow.addView(View(themedContext), LinearLayout.LayoutParams(0, 1, 1f))
        headerRow.addView(
            TextView(themedContext).apply {
                text = themedContext.getString(R.string.app_version, BuildConfig.VERSION_NAME)
                textSize = 8.5f
                gravity = Gravity.CENTER
                letterSpacing = 0.1f
                setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
                setTextColor(color(R.color.control_text_secondary))
                setPadding(dp(7), 0, dp(7), 0)
                background = iconSurface(dp(10), R.color.control_drag_handle)
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(26)),
        )

        markerLockGlyph = LockGlyphView(themedContext).apply {
            isClickable = true
            setLocked(markerLocked)
            contentDescription = themedContext.getString(R.string.marker_lock_description)
            background = iconSurface(dp(15), R.color.control_drag_handle)
            setOnClickListener { toggleMarkerLock() }
        }.also {
            headerRow.addView(it, iconLayoutParams())
        }

        headerRow.addView(
            CollapseGlyphView(themedContext).apply {
                isClickable = true
                contentDescription = themedContext.getString(R.string.collapse_panel_description)
                background = iconSurface(dp(15), R.color.control_drag_handle)
                setOnClickListener { setCollapsed(true) }
            },
            iconLayoutParams(),
        )
        headerRow.addView(
            CloseGlyphView(themedContext).apply {
                isClickable = true
                contentDescription = themedContext.getString(R.string.close_overlay_description)
                background = iconSurface(dp(15), android.R.color.transparent)
                setOnClickListener {
                    performConfiguredHaptic(this)
                    onImmediateStopRequested()
                    hide()
                }
            },
            iconLayoutParams(),
        )
        content.addView(
            headerRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        val stateSurface = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(8), dp(11), dp(8))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(color(R.color.surface_status), Color.TRANSPARENT),
            ).apply {
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), color(R.color.outline_soft))
            }
        }
        statusOrb = StatusOrbView(themedContext).also {
            stateSurface.addView(it, LinearLayout.LayoutParams(dp(14), dp(14)))
        }
        val stateCopy = LinearLayout(themedContext).apply { orientation = LinearLayout.VERTICAL }
        statusText = TextView(themedContext).apply {
            textSize = 12.5f
            setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
            gravity = Gravity.START
            maxLines = 2
            setTextColor(color(R.color.control_text_primary))
        }.also {
            stateCopy.addView(
                it,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        progressText = TextView(themedContext).apply {
            textSize = 10.5f
            gravity = Gravity.START
            letterSpacing = 0.04f
            setTextColor(color(R.color.control_text_secondary))
        }.also {
            stateCopy.addView(
                it,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(2) },
            )
        }
        stateSurface.addView(
            stateCopy,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(9)
            },
        )
        content.addView(
            stateSurface,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(7) },
        )

        val buttonRow = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        toggleButton = actionButton(
            textRes = R.string.overlay_start,
            backgroundColor = R.color.control_primary,
            textColor = R.color.on_control_drag_handle,
        ).apply {
            contentDescription = themedContext.getString(R.string.toggle_clicker_description)
            setOnClickListener {
                performConfiguredHaptic(this)
                onToggleRequested()
            }
        }.also {
            buttonRow.addView(it, LinearLayout.LayoutParams(0, dp(43), 1f))
        }
        buttonRow.addView(
            actionButton(
                textRes = R.string.overlay_quick_stop,
                backgroundColor = R.color.control_safe_background,
                textColor = R.color.on_danger,
            ).apply {
                strokeColor = ColorStateList.valueOf(color(R.color.accent_rose))
                contentDescription = themedContext.getString(R.string.quick_stop_description)
                setOnClickListener {
                    performConfiguredHaptic(this)
                    onImmediateStopRequested()
                }
            },
            LinearLayout.LayoutParams(0, dp(43), 1f).apply { marginStart = dp(7) },
        )
        content.addView(
            buttonRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(7) },
        )

        return MaterialCardView(themedContext).apply {
            radius = dp(24).toFloat()
            cardElevation = dp(10).toFloat()
            strokeWidth = dp(1)
            strokeColor = color(R.color.control_panel_outline)
            setCardBackgroundColor(Color.TRANSPARENT)
            alpha = CONTROL_PANEL_REST_ALPHA
            addView(
                content,
                FrameLayout.LayoutParams(
                    dp(CONTROL_PANEL_WIDTH_DP),
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            setTag(R.id.overlay_drag_handle_tag, dragHandle)
        }
    }

    private fun createCompactPanel(): FrameLayout {
        val compact = FrameLayout(themedContext).apply {
            layoutParams = FrameLayout.LayoutParams(dp(COMPACT_PANEL_WIDTH_DP), dp(COMPACT_PANEL_HEIGHT_DP))
        }
        val stopCard = MaterialCardView(themedContext).apply {
            radius = dp(28).toFloat()
            cardElevation = dp(10).toFloat()
            strokeWidth = dp(1)
            strokeColor = color(R.color.accent_rose)
            setCardBackgroundColor(color(R.color.control_safe_background))
            isClickable = true
            contentDescription = themedContext.getString(R.string.compact_stop_description)
            addView(
                StopGlyphView(themedContext),
                FrameLayout.LayoutParams(dp(56), dp(56)),
            )
            setOnClickListener {
                if (lastSnapshot.isRunning) {
                    performConfiguredHaptic(this)
                    onImmediateStopRequested()
                } else {
                    setCollapsed(false)
                }
            }
        }
        compact.addView(
            stopCard,
            FrameLayout.LayoutParams(dp(56), dp(56), Gravity.START or Gravity.BOTTOM),
        )
        val expandCard = MaterialCardView(themedContext).apply {
            radius = dp(13).toFloat()
            cardElevation = dp(6).toFloat()
            strokeWidth = dp(1)
            strokeColor = color(R.color.control_panel_outline)
            setCardBackgroundColor(color(R.color.accent_violet))
            isClickable = true
            contentDescription = themedContext.getString(R.string.expand_panel_description)
            addView(
                ExpandGlyphView(themedContext),
                FrameLayout.LayoutParams(dp(26), dp(26)),
            )
            setOnClickListener { setCollapsed(false) }
        }
        compact.addView(
            expandCard,
            FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP or Gravity.END),
        )
        compact.setTag(R.id.overlay_compact_stop_tag, stopCard)
        return compact
    }

    private fun installControlDragListener(
        handle: View,
        panel: View,
        params: WindowManager.LayoutParams,
    ) {
        var startRawX = 0f
        var startRawY = 0f
        var startX = 0
        var startY = 0
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    panel.alpha = CONTROL_PANEL_DRAG_ALPHA
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = (startX + event.rawX - startRawX).roundToInt()
                    params.y = (startY + event.rawY - startRawY).roundToInt()
                    clampControlPosition(panel, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    panel.alpha = CONTROL_ROOT_ALPHA
                    snapControlToNearestEdge(panel, params, save = true)
                    handle.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    panel.alpha = CONTROL_ROOT_ALPHA
                    snapControlToNearestEdge(panel, params, save = true)
                    true
                }
                else -> false
            }
        }
    }

    private fun installCompactDragListener(
        handle: View,
        panel: View,
        params: WindowManager.LayoutParams,
    ) {
        var startRawX = 0f
        var startRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (
                        abs(event.rawX - startRawX) > dp(DRAG_THRESHOLD_DP) ||
                        abs(event.rawY - startRawY) > dp(DRAG_THRESHOLD_DP)
                    ) {
                        moved = true
                    }
                    if (moved) {
                        panel.alpha = CONTROL_PANEL_DRAG_ALPHA
                        params.x = (startX + event.rawX - startRawX).roundToInt()
                        params.y = (startY + event.rawY - startRawY).roundToInt()
                        clampControlPosition(panel, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    panel.alpha = CONTROL_ROOT_ALPHA
                    if (moved) {
                        snapControlToNearestEdge(panel, params, save = true)
                    } else {
                        handle.performClick()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    panel.alpha = CONTROL_ROOT_ALPHA
                    if (moved) snapControlToNearestEdge(panel, params, save = true)
                    true
                }
                else -> false
            }
        }
    }

    private fun setCollapsed(collapsed: Boolean) {
        val root = controlRoot ?: return
        if (isCollapsed == collapsed) return
        isCollapsed = collapsed
        fullPanel?.visibility = if (collapsed) View.GONE else View.VISIBLE
        compactPanel?.visibility = if (collapsed) View.VISIBLE else View.GONE
        root.requestLayout()
        root.post {
            val params = controlLayoutParams ?: return@post
            positionControlAtEdge(root, params, save = true)
        }
    }

    private fun clampControlPosition(
        panel: View,
        params: WindowManager.LayoutParams,
    ) {
        val metrics = themedContext.resources.displayMetrics
        val insets = safeScreenInsets()
        val width = expectedControlWidth()
        val measuredHeight = if (isCollapsed) compactPanel?.height else fullPanel?.height
        val height = measuredHeight?.takeIf { it > 0 } ?: expectedControlHeight()
        val margin = dp(EDGE_MARGIN_DP)
        val minX = insets.left + margin
        val minY = insets.top + margin
        val maxX = (metrics.widthPixels - width - insets.right - margin).coerceAtLeast(minX)
        val maxY = (metrics.heightPixels - height - insets.bottom - margin).coerceAtLeast(minY)
        params.x = params.x.coerceIn(minX, maxX)
        params.y = params.y.coerceIn(minY, maxY)
        runCatching { windowManager.updateViewLayout(panel, params) }
    }

    private fun snapControlToNearestEdge(
        panel: View,
        params: WindowManager.LayoutParams,
        save: Boolean,
    ) {
        val metrics = themedContext.resources.displayMetrics
        val width = expectedControlWidth()
        controlEdge = if (params.x + width / 2 < metrics.widthPixels / 2) {
            ControlEdge.LEFT
        } else {
            ControlEdge.RIGHT
        }
        positionControlAtEdge(panel, params, save)
    }

    private fun positionControlAtEdge(
        panel: View,
        params: WindowManager.LayoutParams,
        save: Boolean,
    ) {
        val metrics = themedContext.resources.displayMetrics
        val insets = safeScreenInsets()
        val width = expectedControlWidth()
        val margin = dp(EDGE_MARGIN_DP)
        params.x = if (controlEdge == ControlEdge.LEFT) {
            insets.left + margin
        } else {
            (metrics.widthPixels - width - insets.right - margin).coerceAtLeast(insets.left + margin)
        }
        clampControlPosition(panel, params)
        if (save) repository.saveControlPosition(params.x, params.y)
    }

    private fun toggleMarkerLock() {
        markerLocked = !markerLocked
        repository.saveMarkerLocked(markerLocked)
        markerLockGlyph?.setLocked(markerLocked)
        markerTargetView?.setLocked(markerLocked)
        setMarkerInteraction()
    }

    private fun setMarkerInteraction() {
        val marker = markerView ?: return
        val params = markerLayoutParams ?: return
        val passThrough = lastSnapshot.isRunning || markerLocked
        val desiredFlags = BASE_FLAGS or if (passThrough) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            0
        }
        marker.alpha = when {
            lastSnapshot.isRunning -> MARKER_RUNNING_ALPHA
            markerLocked -> MARKER_LOCKED_ALPHA
            else -> MARKER_STOPPED_ALPHA
        }
        marker.contentDescription = themedContext.getString(
            if (markerLocked) R.string.marker_locked_description else R.string.marker_description,
        )
        markerLockGlyph?.setLocked(markerLocked)
        if (params.flags == desiredFlags) return
        params.flags = desiredFlags
        runCatching { windowManager.updateViewLayout(marker, params) }
    }

    private fun performConfiguredHaptic(view: View) {
        if (!repository.loadSettings().hapticFeedbackEnabled) return
        val feedback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        view.performHapticFeedback(feedback)
    }

    private fun safeScreenInsets(): SafeInsets {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return SafeInsets(0, dp(24), 0, dp(28))
        }
        val insets = windowManager.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        return SafeInsets(insets.left, insets.top, insets.right, insets.bottom)
    }

    private fun actionButton(
        textRes: Int,
        backgroundColor: Int,
        textColor: Int,
    ) = MaterialButton(themedContext).apply {
        setText(textRes)
        textSize = 12.5f
        setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
        letterSpacing = 0.03f
        minimumWidth = 0
        minimumHeight = 0
        insetTop = 0
        insetBottom = 0
        cornerRadius = dp(14)
        strokeWidth = dp(1)
        strokeColor = ColorStateList.valueOf(Color.argb(90, 255, 255, 255))
        rippleColor = ColorStateList.valueOf(Color.argb(54, 255, 255, 255))
        setPadding(dp(7), 0, dp(7), 0)
        backgroundTintList = ColorStateList.valueOf(color(backgroundColor))
        setTextColor(color(textColor))
    }

    private fun iconLayoutParams() = LinearLayout.LayoutParams(dp(30), dp(30)).apply {
        marginStart = dp(4)
    }

    private fun panelGradient(radius: Int) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(
            color(R.color.control_panel_background),
            color(R.color.control_panel_background_end),
        ),
    ).apply { cornerRadius = radius.toFloat() }

    private fun iconSurface(radius: Int, colorRes: Int) = GradientDrawable().apply {
        cornerRadius = radius.toFloat()
        setColor(if (colorRes == android.R.color.transparent) Color.TRANSPARENT else color(colorRes))
        setStroke(dp(1), color(R.color.outline_soft))
    }

    private fun expectedControlWidth(): Int =
        dp(if (isCollapsed) COMPACT_PANEL_WIDTH_DP else CONTROL_PANEL_WIDTH_DP)

    private fun expectedControlHeight(): Int =
        dp(if (isCollapsed) COMPACT_PANEL_HEIGHT_DP else CONTROL_PANEL_FALLBACK_HEIGHT_DP)

    private fun baseLayoutParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width,
        height,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        },
        BASE_FLAGS,
        PixelFormat.TRANSLUCENT,
    )

    private fun removeViewSafely(view: View) {
        runCatching { windowManager.removeViewImmediate(view) }
    }

    private fun color(resource: Int): Int = ContextCompat.getColor(themedContext, resource)

    private fun dp(value: Int): Int =
        (value * themedContext.resources.displayMetrics.density).roundToInt()

    private data class SafeInsets(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    )

    private enum class ControlEdge { LEFT, RIGHT }

    companion object {
        private const val CONTROL_PANEL_WIDTH_DP = 220
        private const val CONTROL_PANEL_FALLBACK_HEIGHT_DP = 164
        private const val COMPACT_PANEL_WIDTH_DP = 70
        private const val COMPACT_PANEL_HEIGHT_DP = 64
        private const val MARKER_TOUCH_SIZE_DP = 64
        private const val MARKER_VISUAL_SIZE_DP = 38
        private const val EDGE_MARGIN_DP = 5
        private const val DRAG_THRESHOLD_DP = 5
        private const val CONTROL_PANEL_REST_ALPHA = 0.98f
        private const val CONTROL_PANEL_DRAG_ALPHA = 0.72f

        // The full panel card already carries CONTROL_PANEL_REST_ALPHA, so the
        // window root must return to fully opaque after a drag instead of
        // compounding the two alpha values.
        private const val CONTROL_ROOT_ALPHA = 1f
        private const val MARKER_STOPPED_ALPHA = 0.94f
        private const val MARKER_LOCKED_ALPHA = 0.72f
        private const val MARKER_RUNNING_ALPHA = 0.46f
        private const val BASE_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
    }
}

private class TargetMarkerView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val arcBounds = RectF()
    private val innerBounds = RectF()
    private val corePath = Path()
    private var locked = false
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.marker_halo)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.1f)
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.marker_ring)
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.25f)
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.marker_accent)
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.marker_core)
    }

    fun setLocked(value: Boolean) {
        if (locked == value) return
        locked = value
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val centerX = width / 2f
        val centerY = height / 2f
        val radius = min(width, height) * 0.3f
        haloPaint.alpha = if (locked) 150 else 255
        accentPaint.alpha = if (locked) 255 else 205
        canvas.drawCircle(centerX, centerY, radius + dp(5f), haloPaint)
        arcBounds.set(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
        floatArrayOf(-80f, 10f, 100f, 190f).forEach { startAngle ->
            canvas.drawArc(arcBounds, startAngle, 48f, false, ringPaint)
        }
        val innerRadius = radius * 0.53f
        innerBounds.set(
            centerX - innerRadius,
            centerY - innerRadius,
            centerX + innerRadius,
            centerY + innerRadius,
        )
        canvas.drawArc(innerBounds, -45f, 270f, false, accentPaint)
        canvas.drawLine(centerX - dp(4f), centerY, centerX + dp(4f), centerY, accentPaint)
        canvas.drawLine(centerX, centerY - dp(4f), centerX, centerY + dp(4f), accentPaint)
        val diamond = dp(2.4f)
        corePath.reset()
        corePath.moveTo(centerX, centerY - diamond)
        corePath.lineTo(centerX + diamond, centerY)
        corePath.lineTo(centerX, centerY + diamond)
        corePath.lineTo(centerX - diamond, centerY)
        corePath.close()
        canvas.drawPath(corePath, corePaint)
        if (locked) {
            canvas.drawCircle(centerX + radius * 0.72f, centerY - radius * 0.72f, dp(1.5f), accentPaint)
        }
    }

    private fun dp(value: Float): Float = value * density
}

private class DragHandleView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val cyanPaint = glyphPaint(context, R.color.marker_ring, 2f * density)
    private val violetPaint = glyphPaint(context, R.color.marker_accent, 2f * density)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val centerY = height / 2f
        val startX = width * 0.27f
        val endX = width * 0.73f
        val gap = 5f * density
        canvas.drawLine(startX, centerY - gap, endX, centerY - gap, cyanPaint)
        canvas.drawLine(startX + 3f * density, centerY, endX, centerY, violetPaint)
        canvas.drawLine(startX, centerY + gap, endX, centerY + gap, cyanPaint)
    }
}

private class CloseGlyphView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = glyphPaint(context, R.color.control_text_secondary, 1.5f * density)
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val inset = 10f * density
        canvas.drawLine(inset, inset, width - inset, height - inset, paint)
        canvas.drawLine(width - inset, inset, inset, height - inset, paint)
    }
}

private class CollapseGlyphView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = glyphPaint(context, R.color.control_text_secondary, 1.6f * density)
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val y = height / 2f
        canvas.drawLine(9f * density, y, width - 9f * density, y, paint)
    }
}

private class ExpandGlyphView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = glyphPaint(context, R.color.control_text_primary, 1.5f * density)
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val inset = 8f * density
        val short = 4f * density
        canvas.drawLine(inset, inset + short, inset, inset, paint)
        canvas.drawLine(inset, inset, inset + short, inset, paint)
        canvas.drawLine(width - inset - short, height - inset, width - inset, height - inset, paint)
        canvas.drawLine(width - inset, height - inset, width - inset, height - inset - short, paint)
    }
}

private class StopGlyphView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.accent_rose)
        alpha = 48
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.on_danger)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        canvas.drawCircle(cx, cy, 13f * density, halo)
        val half = 6f * density
        canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, 2f * density, 2f * density, paint)
    }
}

private class LockGlyphView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private var locked = false
    private val bounds = RectF()
    private val lockedColor = ContextCompat.getColor(context, R.color.accent_cyan)
    private val unlockedColor = ContextCompat.getColor(context, R.color.control_text_secondary)
    private val paint = glyphPaint(context, R.color.control_text_secondary, 1.5f * density)
    fun setLocked(value: Boolean) {
        locked = value
        paint.color = if (locked) lockedColor else unlockedColor
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = 10f * density
        val right = width - 10f * density
        val bodyTop = 14f * density
        val bottom = height - 9f * density
        bounds.set(left, bodyTop, right, bottom)
        canvas.drawRoundRect(bounds, 2f * density, 2f * density, paint)
        val shackleLeft = 12f * density + if (locked) 0f else 3f * density
        val shackleRight = width - 12f * density + if (locked) 0f else 3f * density
        bounds.set(shackleLeft, 7f * density, shackleRight, 17f * density)
        canvas.drawArc(bounds, 180f, if (locked) 180f else 132f, false, paint)
    }
}

private class StatusOrbView(context: Context) : View(context) {
    private var phase = RunPhase.STOPPED
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cyan = ContextCompat.getColor(context, R.color.accent_cyan)
    private val violet = ContextCompat.getColor(context, R.color.accent_violet)
    private val rose = ContextCompat.getColor(context, R.color.accent_rose)
    private val idle = ContextCompat.getColor(context, R.color.control_text_secondary)
    fun setPhase(newPhase: RunPhase) {
        if (phase == newPhase) return
        phase = newPhase
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val color = when (phase) {
            RunPhase.COUNTDOWN, RunPhase.COMPLETED -> violet
            RunPhase.WAITING, RunPhase.DISPATCHING -> cyan
            RunPhase.ERROR -> rose
            RunPhase.STOPPED -> idle
        }
        val centerX = width / 2f
        val centerY = height / 2f
        haloPaint.color = color
        haloPaint.alpha = 54
        corePaint.color = color
        canvas.drawCircle(centerX, centerY, min(width, height) * 0.46f, haloPaint)
        canvas.drawCircle(centerX, centerY, min(width, height) * 0.23f, corePaint)
    }
}

private fun glyphPaint(context: Context, colorRes: Int, width: Float) =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = ContextCompat.getColor(context, colorRes)
    }
