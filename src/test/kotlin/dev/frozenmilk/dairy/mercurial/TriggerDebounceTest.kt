package dev.frozenmilk.dairy.mercurial

import dev.frozenmilk.dairy.mercurial.triggers.Triggers
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerDebounceTest {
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
        assertTrue(condition.debounce(0.0).asBoolean)
        for (invalid in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) {
                val _ = condition.debounce(invalid)
            }
        }
    }
}
