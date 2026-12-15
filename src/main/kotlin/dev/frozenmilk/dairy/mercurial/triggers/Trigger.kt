package dev.frozenmilk.dairy.mercurial.triggers

import dev.frozenmilk.dairy.mercurial.Mercurial
import dev.frozenmilk.dairy.mercurial.processes.EventManager
import dev.frozenmilk.dairy.mercurial.processes.EventManager.EventHandled
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** A boolean condition with shared, sampled edge events. */
class Trigger internal constructor(
    private val condition: BooleanSupplier,
) : BooleanSupplier {
    override fun getAsBoolean(): Boolean = condition.asBoolean

    fun and(other: BooleanSupplier): Trigger =
        Triggers.condition { asBoolean && other.asBoolean }

    fun or(other: BooleanSupplier): Trigger =
        Triggers.condition { asBoolean || other.asBoolean }

    fun negate(): Trigger = Triggers.condition { !asBoolean }

    /** Requires the raw value to persist for [seconds] before either edge takes effect. */
    fun debounce(seconds: Double): Trigger {
        require(seconds.isFinite() && seconds >= 0) { "Debounce delay must be finite and nonnegative" }
        if (seconds == 0.0) return this

        val delay = seconds.seconds
        val clock = if (Mercurial.initialised) Mercurial.timeSource else TimeSource.Monotonic
        var stable = false
        var pendingSince: TimeMark? = null

        return Triggers.condition {
            val raw = asBoolean
            if (raw == stable) {
                pendingSince = null
            } else {
                val since = pendingSince ?: clock.markNow().also { pendingSince = it }
                if (since.elapsedNow() >= delay) {
                    stable = raw
                    pendingSince = null
                }
            }
            stable
        }
    }

    private var sampler: EventManager<Unit>? = null
    private var rising: EventManager<Unit>? = null
    private var falling: EventManager<Unit>? = null
    private var changes: EventManager<Boolean>? = null

    fun onTrue(): EventManager<Unit> = rising ?: edgeManager<Unit>().also { rising = it }

    fun onFalse(): EventManager<Unit> = falling ?: edgeManager<Unit>().also { falling = it }

    fun onChange(): EventManager<Boolean> = changes ?: edgeManager<Boolean>().also { changes = it }

    fun onTrue(action: Runnable): Trigger = apply {
        onTrue().addHandler {
            action.run()
            EventHandled.Ok
        }
    }

    fun onFalse(action: Runnable): Trigger = apply {
        onFalse().addHandler {
            action.run()
            EventHandled.Ok
        }
    }

    fun onChange(action: Consumer<Boolean>): Trigger = apply {
        onChange().addHandler { active ->
            action.accept(active)
            EventHandled.Ok
        }
    }

    fun onEdges(onRise: Runnable, onFall: Runnable): Trigger = onTrue(onRise).onFalse(onFall)

    private fun <T : Any> edgeManager(): EventManager<T> {
        if (sampler == null) {
            sampler = object : EventManager<Unit>() {
                private var previous: Boolean? = null

                override fun eventSource() {
                    val current = asBoolean
                    val last = previous
                    previous = current
                    if (last != null && last != current) publishEdge(current)
                }
            }
        }
        return EventManager()
    }

    private fun publishEdge(active: Boolean) {
        (if (active) rising else falling)?.notify(Unit)
        changes?.notify(active)
    }
}
