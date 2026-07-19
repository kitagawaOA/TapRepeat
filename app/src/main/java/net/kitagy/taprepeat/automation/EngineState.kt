package net.kitagy.taprepeat.automation

import android.content.Context
import net.kitagy.taprepeat.R
import java.util.concurrent.CopyOnWriteArraySet

enum class RunPhase {
    STOPPED,
    COUNTDOWN,
    WAITING,
    DISPATCHING,
    COMPLETED,
    ERROR,
}

data class EngineSnapshot(
    val phase: RunPhase,
    val messageResId: Int,
    val messageArgs: List<Any> = emptyList(),
    val completedClicks: Int = 0,
    val targetClicks: Int = 0,
) {
    val isRunning: Boolean
        get() = phase == RunPhase.COUNTDOWN ||
            phase == RunPhase.WAITING ||
            phase == RunPhase.DISPATCHING

    fun message(context: Context): String = context.getString(
        messageResId,
        *messageArgs.toTypedArray(),
    )
}

object EngineState {
    private val listeners = CopyOnWriteArraySet<(EngineSnapshot) -> Unit>()

    @Volatile
    var current: EngineSnapshot = EngineSnapshot(RunPhase.STOPPED, R.string.state_stopped)
        private set

    fun publish(snapshot: EngineSnapshot) {
        current = snapshot
        listeners.forEach { listener -> listener(snapshot) }
    }

    fun subscribe(listener: (EngineSnapshot) -> Unit) {
        listeners.add(listener)
        listener(current)
    }

    fun unsubscribe(listener: (EngineSnapshot) -> Unit) {
        listeners.remove(listener)
    }
}
