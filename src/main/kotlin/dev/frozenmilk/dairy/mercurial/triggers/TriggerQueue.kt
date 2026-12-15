package dev.frozenmilk.dairy.mercurial.triggers

import dev.frozenmilk.dairy.mercurial.processes.EventManager
import java.util.function.BooleanSupplier

/** Gives control to the first observed input still held. */
class TriggerQueue internal constructor() : EventManager<TriggerQueue.Handoff>() {
    class Binding internal constructor(val onEnter: Runnable, val onExit: Runnable?)

    /** The bindings losing and gaining control. An unconfigured idle side is null. */
    class Handoff internal constructor(val from: Binding?, val to: Binding?)

    private val inputs = hashMapOf<Binding, BooleanSupplier>()
    private val held = linkedSetOf<Binding>()
    private var winner: Binding? = null
    private var idle: Binding? = null

    init {
        addHandler { handoff ->
            handoff.from?.onExit?.run()
            handoff.to?.onEnter?.run()
            EventHandled.Ok
        }
    }

    /** Runs [onEnter] when [input] takes control and [onExit] when it loses control. */
    @JvmOverloads
    fun bind(input: BooleanSupplier, onEnter: Runnable, onExit: Runnable? = null): TriggerQueue = apply {
        inputs[Binding(onEnter, onExit)] = input
    }

    /** Runs [onEnter] when the last owner releases and no other input takes over. */
    fun whenIdle(onEnter: Runnable): TriggerQueue = apply { idle = Binding(onEnter, null) }

    override fun eventSource() {
        for ((binding, input) in inputs) {
            if (input.asBoolean) held.add(binding)
            else held.remove(binding)
        }

        val previous = winner
        val next = held.firstOrNull()
        if (next === previous) return

        winner = next
        notify(Handoff(previous ?: idle, next ?: idle))
    }
}
