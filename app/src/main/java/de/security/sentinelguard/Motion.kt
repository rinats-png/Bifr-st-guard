package de.security.sentinelguard

import kotlin.math.abs

enum class UsbMode(val title: String) {
    OFF("Aus"), LOCKED("Bei Sperre blockieren"), ALWAYS("Dauerhaft nur laden")
}

fun usbDataAllowed(mode: UsbMode, baseline: Boolean, interactive: Boolean, locked: Boolean, unlocked: Boolean): Boolean =
    baseline && when (mode) {
        UsbMode.OFF -> true
        UsbMode.LOCKED -> interactive && !locked && unlocked
        UsbMode.ALWAYS -> false
    }

data class Thresholds(
    val peak: Float = 28f, val jerk: Float = 45f, val rotation: Float = 6.5f,
    val low: Float = 1.8f, val impact: Float = 22f
)
enum class Incident { SNATCH, FALL }

class Motion(
    private val t: Thresholds = Thresholds(),
    private val snatch: Boolean = true,
    private val fall: Boolean = true
) {
    private var lastTime: Long? = null
    private var lastAcceleration = 0f
    private var lowStart: Long? = null
    private var lowEnd: Long? = null

    fun sample(a: Float, time: Long, rotation: Float = 0f, rotationTime: Long = -1): Incident? {
        val previous = lastTime
        if (!a.isFinite() || a < 0 || time < 0 || previous != null && time <= previous) return null
        val dt = previous?.let { time - it }
        if (dt != null && dt > 500) { lowStart = null; lowEnd = null }
        val jerk = if (dt != null && dt in 1..500) abs(a - lastAcceleration) * 1000 / dt else 0f
        lastTime = time
        lastAcceleration = a
        if (fall) {
            if (lowStart?.let { time - it > 1500 } == true) { lowStart = null; lowEnd = null }
            if (a < t.low) {
                if (lowStart == null || lowEnd != null) { lowStart = time; lowEnd = null }
            } else {
                val start = lowStart
                if (start != null) {
                    val end = lowEnd ?: time
                    lowEnd = end
                    if (end - start < 120) { lowStart = null; lowEnd = null }
                    else if (a > t.impact) { lowStart = null; lowEnd = null; return Incident.FALL }
                }
            }
        }
        val fresh = rotation.isFinite() && rotationTime >= 0 && time - rotationTime in 0..250
        return if (snatch && a > t.peak && (jerk > t.jerk || fresh && rotation > t.rotation)) Incident.SNATCH else null
    }
}
