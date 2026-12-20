package dev.frozenmilk.dairy.mercurial.triggers

import dev.frozenmilk.dairy.mercurial.Mercurial
import dev.frozenmilk.dairy.mercurial.processes.EventManager
import dev.frozenmilk.dairy.mercurial.processes.EventManager.EventHandled
import dev.frozenmilk.dairy.mercurial.processes.ExitReason
import dev.frozenmilk.dairy.mercurial.processes.Fiber
import dev.frozenmilk.dairy.mercurial.processes.Spawnable
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.UnaryOperator
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** A boolean condition with shared edge events. */
class Trigger internal constructor(
    private val condition: BooleanSupplier,
    private val sampleEdges: Boolean = true,
) : BooleanSupplier {
    override fun getAsBoolean(): Boolean = condition.asBoolean

    /** Applies [transformer] to this trigger once and returns its result. */
    fun transform(transformer: UnaryOperator<Trigger>): Trigger = transformer.apply(this)

    /** Returns a trigger that applies [mapper] to the current value on each read. */
    fun map(mapper: UnaryOperator<Boolean>): Trigger = Triggers.condition { mapper.apply(asBoolean) }

    fun and(other: BooleanSupplier): Trigger =
        Triggers.condition { asBoolean && other.asBoolean }

    fun or(other: BooleanSupplier): Trigger =
        Triggers.condition { asBoolean || other.asBoolean }

    fun negate(): Trigger = Triggers.condition { !asBoolean }

    /**
     * Starts polling this trigger and spawns [task] once per hold. Releasing cancels a live fiber.
     * The returned trigger is true while that fiber is alive.
     */
    fun whileTrue(task: Spawnable<*>): Trigger {
        var running: Fiber<*>? = null
        var wasHeld = false

        val _ = object : EventManager<Unit>() {
            override fun eventSource() {
                val held = this@Trigger.asBoolean
                if (held == wasHeld) return
                wasHeld = held

                if (held) {
                    running = task.spawn()
                } else {
                    running?.takeIf { it.status.alive }?.exit(ExitReason.Kill)
                    running = null
                }
            }
        }

        return Triggers.condition { running?.status?.alive == true }
    }

    /** Applies the same delay to both edges. */
    fun debounce(seconds: Double): Trigger = debounce(seconds, seconds)

    /** Delays rising and falling edges independently. A zero delay takes effect on the current sample. */
    fun debounce(risingSeconds: Double, fallingSeconds: Double): Trigger {
        require(risingSeconds.isFinite() && risingSeconds >= 0) { "Rising delay must be finite and nonnegative" }
        require(fallingSeconds.isFinite() && fallingSeconds >= 0) { "Falling delay must be finite and nonnegative" }
        if (risingSeconds == 0.0 && fallingSeconds == 0.0) return this

        val risingDelay = risingSeconds.seconds
        val fallingDelay = fallingSeconds.seconds
        val clock = if (Mercurial.initialised) Mercurial.timeSource else TimeSource.Monotonic
        var stable = false
        var pendingSince: TimeMark? = null

        return Triggers.condition {
            val raw = asBoolean
            val delay = if (raw) risingDelay else fallingDelay
            if (raw == stable) {
                pendingSince = null
            } else if (delay == Duration.ZERO) {
                stable = raw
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

    private val changeEvents = lazy {
        if (sampleEdges) {
            object : EventManager<Boolean>() {
                private var previous: Boolean? = null

                override fun eventSource() {
                    val current = this@Trigger.asBoolean
                    val last = previous
                    previous = current
                    if (last != null && last != current) notify(current)
                }
            }
        } else {
            EventManager<Boolean>()
        }
    }

    /** Publishes the new value on either edge. Standalone triggers use the first sample as a baseline. */
    fun changes(): EventManager<Boolean> = changeEvents.value

    fun onChange(action: Consumer<Boolean>): Trigger = apply {
        changes().addHandler { active ->
            action.accept(active)
            EventHandled.Ok
        }
    }

    fun onTrue(action: Runnable): Trigger = onChange { active ->
        if (active) action.run()
    }

    fun onFalse(action: Runnable): Trigger = onChange { active ->
        if (!active) action.run()
    }

    fun onEdges(onRise: Runnable, onFall: Runnable): Trigger = onChange { active ->
        if (active) onRise.run() else onFall.run()
    }

    internal fun publishEdge(active: Boolean) {
        if (changeEvents.isInitialized()) changeEvents.value.notify(active)
    }
}
