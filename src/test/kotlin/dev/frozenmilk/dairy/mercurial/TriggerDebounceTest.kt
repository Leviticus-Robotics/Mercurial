package dev.frozenmilk.dairy.mercurial

import dev.frozenmilk.dairy.mercurial.triggers.Triggers
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerDebounceTest {
    @Test
    fun debounceDelaysOnlyTheSelectedEdge() {
        val clock = TestTimeSource()
        Mercurial.initialiseThread(Mercurial.Settings(timeSource = clock))
        var pressed = false
        val input = Triggers.condition { pressed }
        val rising = input.debounce(0.1, 0.0)
        val falling = input.debounce(0.0, 0.1)
        val asymmetric = input.debounce(0.05, 0.2)

        pressed = true
        assertFalse(rising.asBoolean)
        assertTrue(falling.asBoolean)
        assertFalse(asymmetric.asBoolean)
        clock += 50.milliseconds
        assertTrue(asymmetric.asBoolean)
        clock += 49.milliseconds
        assertFalse(rising.asBoolean)
        clock += 1.milliseconds
        assertTrue(rising.asBoolean)

        pressed = false
        assertFalse(rising.asBoolean)
        assertTrue(falling.asBoolean)
        assertTrue(asymmetric.asBoolean)
        clock += 50.milliseconds
        pressed = true
        assertTrue(falling.asBoolean)
        assertTrue(asymmetric.asBoolean)

        pressed = false
        assertTrue(falling.asBoolean)
        assertTrue(asymmetric.asBoolean)
        clock += 99.milliseconds
        assertTrue(falling.asBoolean)
        clock += 1.milliseconds
        assertFalse(falling.asBoolean)
        assertTrue(asymmetric.asBoolean)
        clock += 100.milliseconds
        assertFalse(asymmetric.asBoolean)
    }

    @Test
    fun debounceFiltersPulsesAndAppliesToBothEdges() {
        val clock = TestTimeSource()
        Mercurial.initialiseThread(Mercurial.Settings(timeSource = clock))
        var button = false
        var interlock = false
        val condition = Triggers.condition { button }
        val debounced = condition.debounce(0.1)
        val gated = debounced.and { interlock }

        button = true
        assertFalse(debounced.asBoolean)
        clock += 50.milliseconds
        button = false
        assertFalse(debounced.asBoolean)

        button = true
        assertFalse(gated.asBoolean)
        clock += 99.milliseconds
        assertFalse(debounced.asBoolean)
        clock += 1.milliseconds
        assertFalse(gated.asBoolean)
        interlock = true
        assertTrue(gated.asBoolean)

        button = false
        assertTrue(gated.asBoolean)
        clock += 100.milliseconds
        assertFalse(gated.asBoolean)

        button = true
        assertSame(condition, condition.debounce(0.0))
        assertSame(condition, condition.debounce(0.0, 0.0))
        for (invalid in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) {
                val _ = condition.debounce(invalid)
            }
            assertThrows(IllegalArgumentException::class.java) {
                val _ = condition.debounce(0.0, invalid)
            }
        }
    }
}
