package dev.frozenmilk.dairy.mercurial.triggers

import java.util.function.BooleanSupplier

object Triggers {
    @JvmStatic
    fun condition(condition: BooleanSupplier): Trigger = Trigger(condition)

    /**
     * Creates a scheduler-driven queue with at most one active binding. The first input
     * observed held keeps control until it is released, then the longest-waiting held
     * input takes over. Inputs first observed on the same poll have no guaranteed priority.
     * Bind actions before yielding to the scheduler.
     */
    @JvmStatic
    fun exclusive(): TriggerQueue = TriggerQueue()
}
