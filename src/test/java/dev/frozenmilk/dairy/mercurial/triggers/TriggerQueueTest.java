package dev.frozenmilk.dairy.mercurial.triggers;

import dev.frozenmilk.dairy.mercurial.Mercurial;
import dev.frozenmilk.dairy.mercurial.processes.EventManager;
import dev.frozenmilk.dairy.mercurial.processes.Fiber;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class TriggerQueueTest {
    @Before
    public void initialise() {
        Mercurial.initialiseThread();
    }

    @Test
    public void runsOutgoingActionBeforeIncomingActionAndThenNotifiesObservers() {
        boolean[] held = new boolean[2];
        List<String> events = new ArrayList<>();
        List<TriggerQueue.Handoff> handoffs = new ArrayList<>();
        Runnable b = () -> events.add("B start");
        Runnable endB = () -> events.add("B end");
        Runnable x = () -> events.add("X start");
        Runnable idle = () -> events.add("idle");
        TriggerQueue queue = Triggers.triggerQueue()
            .bind(Triggers.condition(() -> held[1]), x)
            .bind(() -> held[0], b, endB)
            .whenIdle(idle);
        queue.addHandler(handoff -> {
            assertSame(queue.fiber(), Fiber.current());
            handoffs.add(handoff);
            events.add("handoff");
            return EventManager.EventHandled.ok();
        });

        poll();
        assertTrue(events.isEmpty());
        held[0] = true;
        poll();
        held[1] = true;
        poll();
        assertEquals(Arrays.asList("B start", "handoff"), events);
        events.clear();

        held[0] = false;
        poll();
        assertEquals(Arrays.asList("B end", "X start", "handoff"), events);
        assertEquals(2, handoffs.size());
        TriggerQueue.Handoff handoff = handoffs.get(1);
        assertSame(handoffs.get(0).getTo(), handoff.getFrom());
        assertSame(b, handoff.getFrom().getOnEnter());
        assertSame(endB, handoff.getFrom().getOnExit());
        assertSame(x, handoff.getTo().getOnEnter());

        events.clear();
        held[1] = false;
        poll();
        assertEquals(Arrays.asList("idle", "handoff"), events);
        assertSame(idle, handoffs.get(2).getTo().getOnEnter());
    }

    @Test
    public void keepsObservedPressOrderAndDropsReleasedWaiters() {
        boolean[] held = {true, false, false};
        List<String> events = new ArrayList<>();
        Triggers.triggerQueue()
            .bind(() -> held[0], () -> events.add("A start"))
            .bind(() -> held[1], () -> events.add("B start"), () -> events.add("B end"))
            .bind(() -> held[2], () -> events.add("X start"));

        poll();
        assertEquals(Arrays.asList("A start"), events);
        held[1] = true;
        poll();
        held[1] = false;
        held[2] = true;
        poll();
        held[1] = true;
        poll();
        held[0] = false;
        poll();
        assertEquals(Arrays.asList("A start", "X start"), events);
        held[2] = false;
        poll();
        assertEquals(Arrays.asList("A start", "X start", "B start"), events);
    }

    private void poll() {
        Mercurial.scheduler().poll();
    }
}
