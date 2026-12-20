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
import static org.junit.Assert.assertFalse;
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
        TriggerQueue queue = Triggers.exclusive()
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
    public void boundTriggerPublishesOwnershipEdgesAfterHandoffActions() {
        boolean[] held = {true, false};
        List<String> events = new ArrayList<>();
        List<Boolean> ownership = new ArrayList<>();
        TriggerQueue queue = Triggers.exclusive().whenIdle(() -> events.add("idle"));
        Trigger first = queue.bindTrigger(() -> held[0], () -> events.add("first"));
        Trigger waiting = queue.bindTrigger(() -> held[1],
            () -> events.add("enter"), () -> events.add("exit"));
        EventManager<Boolean> changes = waiting.changes();
        changes.addHandler(active -> {
            assertSame(changes.fiber(), Fiber.current());
            if (active) events.add("rise");
            return EventManager.EventHandled.ok();
        });
        waiting.onFalse(() -> events.add("fall"));
        waiting.onChange(ownership::add);

        assertFalse(first.getAsBoolean());
        poll();
        assertTrue(first.getAsBoolean());
        held[1] = true;
        poll();
        assertFalse(waiting.getAsBoolean());
        held[1] = false;
        poll();
        assertEquals(Arrays.asList("first"), events);
        assertTrue(ownership.isEmpty());

        held[1] = true;
        poll();
        held[0] = false;
        poll();
        assertFalse(first.getAsBoolean());
        assertTrue(waiting.getAsBoolean());
        poll();
        assertEquals(Arrays.asList("first", "enter", "rise"), events);

        held[1] = false;
        poll();
        assertFalse(waiting.getAsBoolean());
        assertEquals(Arrays.asList("first", "enter", "rise", "exit", "idle", "fall"), events);
        assertEquals(Arrays.asList(true, false), ownership);
    }

    @Test
    public void keepsObservedPressOrderAndDropsReleasedWaiters() {
        boolean[] held = {true, false, false};
        List<String> events = new ArrayList<>();
        Triggers.exclusive()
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
