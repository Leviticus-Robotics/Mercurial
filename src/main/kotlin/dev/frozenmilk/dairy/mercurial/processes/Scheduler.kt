package dev.frozenmilk.dairy.mercurial.processes

import dev.frozenmilk.dairy.mercurial.Mercurial
import dev.frozenmilk.util.collections.Q
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.measureTime

fun interface PollHook {
    /** Removes this registration from future polls. Repeated calls have no effect. */
    fun remove()
}

interface Scheduler {
    fun schedule(fiber: Fiber<*>)
    fun poll()
    fun shutdown()

    /** Runs before fibers, in registration order. Changes during a poll apply to the next poll. */
    fun addPrePoll(callback: Runnable): PollHook

    /** Runs after fibers, in registration order. Changes during a poll apply to the next poll. */
    fun addPostPoll(callback: Runnable): PollHook

    val pollDuration: Duration
    val pollDurationSeconds: Double
        get() = pollDuration.toDouble(DurationUnit.SECONDS)
    val averageFiberDuration: Duration
    val averageFiberDurationSeconds: Double
        get() = averageFiberDuration.toDouble(DurationUnit.SECONDS)

    class Standard : Scheduler {
        private val q = Q<Fiber<*>>()
        private val prePollHooks = CopyOnWriteArrayList<Runnable>()
        private val postPollHooks = CopyOnWriteArrayList<Runnable>()

        override fun addPrePoll(callback: Runnable) = addHook(prePollHooks, callback)

        override fun addPostPoll(callback: Runnable) = addHook(postPollHooks, callback)

        private fun addHook(hooks: CopyOnWriteArrayList<Runnable>, callback: Runnable): PollHook {
            val entry = Runnable { callback.run() }
            hooks.add(entry)
            return PollHook { hooks.remove(entry) }
        }

        override fun schedule(fiber: Fiber<*>) {
            q.append(fiber)
        }

        override var pollDuration = Duration.ZERO
            private set
        override var averageFiberDuration = Duration.ZERO
            private set

        override fun poll() {
            val root = Fiber.root
            when (val status = root.status) {
                is ExitReason.Normally -> shutdown()
                is ExitReason.Exceptionally -> {
                    shutdown()
                    throw IllegalStateException("root fiber exited exceptionally", status.e)
                }

                is ExitReason -> {
                    shutdown()
                    throw IllegalStateException("root fiber exited abnormally, $status")
                }

                ProcessStatus.Alive -> pollDuration = Mercurial.timeSource.measureTime {
                    val postPoll = postPollHooks.iterator()
                    for (hook in prePollHooks) hook.run()
                    q.append(root)
                    while (true) {
                        val fiber = q.pop()
                        if (fiber === root) break
                        if (fiber.poll().alive) q.append(fiber)
                        averageFiberDuration *= 0.99
                        averageFiberDuration += fiber.pollDuration * 0.01
                    }
                    for (hook in postPoll) hook.run()
                }
            }
        }

        override fun shutdown() {
            prePollHooks.clear()
            postPollHooks.clear()
            while (!q.empty) {
                val fiber = q.pop()
                if (fiber.status.alive) fiber.exit(ExitReason.Kill)
            }
        }

        override fun toString() = q.toString()
    }
}
