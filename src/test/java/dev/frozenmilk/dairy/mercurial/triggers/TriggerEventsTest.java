package dev.frozenmilk.dairy.mercurial.triggers;

import dev.frozenmilk.dairy.mercurial.Mercurial;
import dev.frozenmilk.dairy.mercurial.processes.EventManager;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class TriggerEventsTest {
    @Before
    public void initialise() {
        Mercurial.initialiseThread();
    }

    @Test
    public void usesJavaSuppliersAndShortCircuitsComposition() {
        AtomicInteger rightSamples = new AtomicInteger();
        BooleanSupplier right = () -> rightSamples.incrementAndGet() > 0;
        Trigger off = Triggers.condition(() -> false);
        BooleanSupplier composed = off.and(right).negate().or(right);

        assertTrue(composed.getAsBoolean());
        assertEquals(0, rightSamples.get());
        assertTrue(off.or(right).getAsBoolean());
        assertEquals(1, rightSamples.get());
    }

    @Test
    public void sharesOneSamplerAndBothEdgeStreamsAcrossRegistrationForms() {
        AtomicBoolean pressed = new AtomicBoolean(true);
        AtomicInteger samples = new AtomicInteger();
        Trigger trigger = Triggers.condition(() -> {
            samples.incrementAndGet();
            return pressed.get();
        });
        List<String> rises = new ArrayList<>();
        List<String> falls = new ArrayList<>();
        List<Boolean> changes = new ArrayList<>();

        trigger.onTrue().addHandler(event -> {
            rises.add("manager");
            return EventManager.EventHandled.ok();
        });
        trigger.onFalse().addHandler(event -> {
            falls.add("manager");
            return EventManager.EventHandled.ok();
        });
        assertSame(trigger.onTrue(), trigger.onTrue());
        assertSame(trigger.onFalse(), trigger.onFalse());
        assertSame(trigger.onChange(), trigger.onChange());
        assertSame(trigger, trigger.onEdges(() -> rises.add("callback"), () -> falls.add("callback")));
        assertSame(trigger, trigger.onChange(changes::add));

        Mercurial.scheduler().poll(); // Baseline, already held.
        assertTrue(rises.isEmpty());
        assertTrue(falls.isEmpty());
        assertTrue(changes.isEmpty());

        pressed.set(false);
        Mercurial.scheduler().poll();
        pressed.set(true);
        Mercurial.scheduler().poll();
        Mercurial.scheduler().poll();

        assertEquals(Arrays.asList("manager", "callback"), rises);
        assertEquals(Arrays.asList("manager", "callback"), falls);
        assertEquals(Arrays.asList(false, true), changes);
        assertEquals(4, samples.get());
    }

    @Test
    public void defaultEventManagerCanBeConstructedAndDrivenFromJava() {
        EventManager<String> defaultManager = new EventManager<>();
        List<String> events = new ArrayList<>();
        defaultManager.addHandler(event -> {
            events.add(event);
            return EventManager.EventHandled.ok();
        });
        defaultManager.notify("queued");
        assertTrue(events.isEmpty());

        Mercurial.scheduler().poll();
        assertEquals(Arrays.asList("queued"), events);
    }
}
