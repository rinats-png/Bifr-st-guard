package de.security.sentinelguard

import org.junit.Assert.*
import org.junit.Test

class GuardTest {
    @Test fun motionThresholdIsStrict() {
        val m = Motion()
        m.sample(9.8f, 1000)
        assertNull(m.sample(28f, 1050))
        assertEquals(Incident.SNATCH, m.sample(31f, 1100))
    }
    @Test fun gyroRequiresFreshSample() {
        assertNull(Motion().sample(31f, 1000, 7f, 749))
        assertNull(Motion().sample(31f, 1000, 7f, 1001))
        assertEquals(Incident.SNATCH, Motion().sample(31f, 1000, 7f, 750))
    }
    @Test fun freeFallMinimumAndImpactThreshold() {
        val m = Motion(snatch = false)
        m.sample(.5f, 1000)
        m.sample(.5f, 1100)
        assertNull(m.sample(22f, 1120))
        assertEquals(Incident.FALL, m.sample(23f, 1125))
    }
    @Test fun shortFallDoesNotTrigger() {
        val m = Motion(snatch = false)
        m.sample(.5f, 1000)
        assertNull(m.sample(26f, 1119))
        assertNull(m.sample(26f, 1160))
    }
    @Test fun longFallExpires() {
        val m = Motion(snatch = false)
        repeat(16) { m.sample(.5f, 1000 + it * 100L) }
        assertNull(m.sample(26f, 2501))
    }
    @Test fun invalidInputAndLongGapDontCreateJerk() {
        val m = Motion()
        m.sample(9.8f, 1000)
        assertNull(m.sample(100f, 999))
        assertNull(m.sample(Float.NaN, 1100))
        assertNull(m.sample(31f, 1501))
    }
    @Test fun disabledMotionRulesDoNotReact() {
        val m = Motion(snatch = false, fall = false)
        m.sample(.5f, 1000)
        assertNull(m.sample(31f, 1200, 7f, 1200))
    }
    @Test fun usbStateMatrix() {
        val bits = listOf(false, true)
        for (baseline in bits) for (interactive in bits) for (locked in bits) for (unlocked in bits) {
            assertEquals(baseline, usbDataAllowed(UsbMode.OFF, baseline, interactive, locked, unlocked))
            assertEquals(baseline && interactive && !locked && unlocked,
                usbDataAllowed(UsbMode.LOCKED, baseline, interactive, locked, unlocked))
            assertFalse(usbDataAllowed(UsbMode.ALWAYS, baseline, interactive, locked, unlocked))
        }
    }
}
