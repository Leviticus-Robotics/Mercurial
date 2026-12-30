package dev.frozenmilk.dairy.mercurial

import dev.frozenmilk.dairy.mercurial.processes.EventManager
import dev.frozenmilk.dairy.mercurial.processes.PollHook
import org.junit.Assert.assertEquals
import org.junit.Test

class SchedulerTest {
    init { Mercurial.initialiseThread() }

    private val scheduler = Mercurial.scheduler
    private val events = mutableListOf<String>()

    private fun fiber(name: String) = object : EventManager<Unit>() {
        override fun eventSource() { events.add(name) }
    }

    @Test
    fun hooksRunInOrderAroundAllFibers() {
        fiber("first")
        scheduler.addPrePoll { events.add("clear") }
        scheduler.addPrePoll { events.add("start") }
        scheduler.addPostPoll { events.add("finish") }
        scheduler.addPostPoll { events.add("report") }
        fiber("second")

        repeat(2) { scheduler.poll() }
        val poll = listOf("clear", "start", "first", "second", "finish", "report")
        assertEquals(poll + poll, events)
    }

    @Test
    fun duplicateCallbacksHaveIndependentHandles() {
        val callback = Runnable { events.add("call") }
        val first = scheduler.addPrePoll(callback)
        val second = scheduler.addPrePoll(callback)
        scheduler.poll()
        first.remove()
        first.remove()
        scheduler.poll()
        second.remove()
        scheduler.poll()
        assertEquals(listOf("call", "call", "call"), events)
    }

    @Test
    fun changesDuringPollApplyToBothPhasesNextTime() {
        lateinit var setup: PollHook
        lateinit var pre: PollHook
        val post = scheduler.addPostPoll { events.add("old post") }
        setup = scheduler.addPrePoll {
            setup.remove()
            pre.remove()
            post.remove()
            scheduler.addPrePoll { events.add("new pre") }
            scheduler.addPostPoll { events.add("new post") }
        }
        pre = scheduler.addPrePoll { events.add("old pre") }

        repeat(2) { scheduler.poll() }
        scheduler.shutdown()
        scheduler.poll()
        assertEquals(listOf("old pre", "old post", "new pre", "new post"), events)
    }
}
