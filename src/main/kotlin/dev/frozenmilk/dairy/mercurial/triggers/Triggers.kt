package dev.frozenmilk.dairy.mercurial.triggers

import java.util.function.BooleanSupplier

object Triggers {
    @JvmStatic
    fun condition(condition: BooleanSupplier): Trigger = Trigger(condition)

    /** Creates a scheduler-driven queue. Bind actions before yielding to the scheduler. */
    @JvmStatic
    fun triggerQueue(): TriggerQueue = TriggerQueue()
}
