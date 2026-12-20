package dev.frozenmilk.dairy.mercurial.triggers;

import dev.frozenmilk.dairy.mercurial.Mercurial;
import dev.frozenmilk.dairy.mercurial.processes.EventManager;
import dev.frozenmilk.dairy.mercurial.processes.Fiber;
import dev.frozenmilk.dairy.mercurial.processes.Spawnable;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.exec;
import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
    public void transformsTheTriggerOnceAndMapsValuesOnRead() {
        AtomicBoolean pressed = new AtomicBoolean();
        AtomicInteger samples = new AtomicInteger();
        AtomicInteger mappedValues = new AtomicInteger();
        AtomicInteger transformations = new AtomicInteger();
        Trigger button = Triggers.condition(() -> {
            samples.incrementAndGet();
            return pressed.get();
        });
        Trigger inverted = button.map(value -> {
            mappedValues.incrementAndGet();
            return !value;
        });

        Trigger result = button.transform(trigger -> {
            assertSame(button, trigger);
            transformations.incrementAndGet();
            return inverted;
        });
        assertSame(inverted, result);
        assertEquals(0, samples.get());
        assertEquals(0, mappedValues.get());

        assertTrue(result.getAsBoolean());
        pressed.set(true);
        assertFalse(result.getAsBoolean());
        assertEquals(2, samples.get());
        assertEquals(2, mappedValues.get());
        assertEquals(1, transformations.get());
    }

    @Test
    public void sharesOneChangeStreamAcrossRegistrationForms() {
        AtomicBoolean pressed = new AtomicBoolean(true);
        AtomicInteger samples = new AtomicInteger();
        Trigger trigger = Triggers.condition(() -> {
            samples.incrementAndGet();
            return pressed.get();
        });
        List<String> rises = new ArrayList<>();
        List<String> falls = new ArrayList<>();
        List<Boolean> changes = new ArrayList<>();

        EventManager<Boolean> stream = trigger.changes();
        stream.addHandler(active -> {
            (active ? rises : falls).add("manager");
            return EventManager.EventHandled.ok();
        });
        assertSame(stream, trigger.changes());
        assertSame(trigger, trigger.onTrue(() -> rises.add("onTrue")));
        assertSame(trigger, trigger.onFalse(() -> falls.add("onFalse")));
        assertSame(trigger, trigger.onEdges(() -> rises.add("onEdges"), () -> falls.add("onEdges")));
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

        assertEquals(Arrays.asList("manager", "onTrue", "onEdges"), rises);
        assertEquals(Arrays.asList("manager", "onFalse", "onEdges"), falls);
        assertEquals(Arrays.asList(false, true), changes);
        assertEquals(4, samples.get());
    }

    @Test
    public void whileTrueTracksTheWorkerAndStartsOnlyOncePerHold() {
        AtomicBoolean pressed = new AtomicBoolean();
        AtomicBoolean finish = new AtomicBoolean();
        AtomicInteger starts = new AtomicInteger();
        AtomicReference<Fiber<?>> worker = new AtomicReference<>();
        Spawnable<?> task = exec(() -> {
            starts.incrementAndGet();
            worker.set(Fiber.current());
        }).then(waitUntil(finish::get)).spawnable();
        List<Boolean> changes = new ArrayList<>();
        Trigger running = Triggers.condition(pressed::get).whileTrue(task).onChange(changes::add);

        pollScheduler();
        assertFalse(running.getAsBoolean());
        pressed.set(true);
        pollScheduler();
        assertTrue(running.getAsBoolean());
        assertEquals(1, starts.get());

        finish.set(true);
        pollScheduler();
        assertFalse(running.getAsBoolean());
        assertEquals(1, starts.get());

        pressed.set(false);
        pollScheduler();
        finish.set(false);
        pressed.set(true);
        pollScheduler();
        assertTrue(running.getAsBoolean());
        assertEquals(2, starts.get());

        pressed.set(false);
        pollScheduler();
        assertFalse(worker.get().status().alive());
        assertFalse(running.getAsBoolean());
        assertEquals(Arrays.asList(true, false, true, false), changes);
    }

    private void pollScheduler() {
        for (int step = 0; step < 16; step++) {
            Mercurial.scheduler().poll();
        }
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
