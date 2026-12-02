package dev.sigil.android.core

import kotlin.math.*

enum class CaptureStage { SEARCH, ALIGN, FOCUS, STEADY, CAPTURE, DECODE, VERIFY, COMPLETE, RETRY }
data class CaptureStatus(val stage: CaptureStage = CaptureStage.SEARCH, val progress: Float = .04f, val sharpness: Float = 0f, val stability: Float = 0f)
data class FocusMeasure(val found: Boolean, val x: Double = .5, val y: Double = .5, val scale: Double = 0.0, val sharpness: Double = 0.0, val contrast: Double = 0.0, val brightness: Double = 0.0)
data class CaptureDecision(val status: CaptureStatus, val focus: Boolean = false, val capture: Boolean = false, val keep: Boolean = false)

/** A deterministic quality gate; no timers or percentages claim an unattainable perfect focus. */
class CaptureGate {
    private var previous: FocusMeasure? = null
    private var stable = 0
    private var focusAt = -1L
    private var focused = false
    private var best = 0.0
    private val recent = ArrayDeque<Double>()
    @Synchronized fun reset() { previous = null; stable = 0; focusAt = -1; focused = false; best = 0.0; recent.clear() }
    @Synchronized fun focused() { focused = true }
    @Synchronized fun update(measure: FocusMeasure, now: Long, armed: Boolean): CaptureDecision {
        if (!measure.found) { reset(); return CaptureDecision(CaptureStatus()) }
        if (measure.scale < .23) { reset(); return CaptureDecision(CaptureStatus(CaptureStage.ALIGN, .12f)) }
        val last = previous
        val still = last != null && hypot(measure.x - last.x, measure.y - last.y) < .018 && abs(measure.scale - last.scale) < .035
        stable = if (still) (stable + 1).coerceAtMost(5) else 0
        if (!still && last != null) { focusAt = -1; focused = false; best = 0.0; recent.clear() }
        previous = measure
        if (focusAt < 0 && armed) {
            focusAt = now; return CaptureDecision(CaptureStatus(CaptureStage.FOCUS, .24f), focus = true)
        }
        val good = measure.sharpness >= 120 && measure.contrast >= 18 && measure.brightness in 35.0..245.0
        val keep = good && measure.sharpness >= best && stable >= 1
        if (keep) best = measure.sharpness
        recent.addLast(measure.sharpness); while (recent.size > 3) recent.removeFirst()
        val age = if (focusAt >= 0) now - focusAt else 0
        val settled = focused || age >= 1400
        val plateau = recent.size == 3 && recent.min() >= recent.max() * .72
        val relativeSharpness = if (best > 0) (measure.sharpness / best).toFloat().coerceIn(0f, 1f) else 0f
        val stability = (stable / 4f).coerceIn(0f, 1f)
        if (armed && settled && good && stable >= 3 && age >= 550 && relativeSharpness >= .88f && (plateau || age >= 1800))
            return CaptureDecision(CaptureStatus(CaptureStage.CAPTURE, .66f, relativeSharpness, stability), capture = true, keep = keep)
        if (armed && age > 3200 && !good) { focusAt = now; focused = false; best = 0.0; recent.clear(); return CaptureDecision(CaptureStatus(CaptureStage.FOCUS, .25f, 0f, stability), focus = true) }
        return CaptureDecision(CaptureStatus(if (!settled && armed) CaptureStage.FOCUS else CaptureStage.STEADY, .28f + stability * .29f, relativeSharpness, stability), keep = keep)
    }
}
