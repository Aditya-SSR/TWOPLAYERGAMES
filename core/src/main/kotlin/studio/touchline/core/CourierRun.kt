package studio.touchline.core

import kotlin.random.Random

/** A bounded, deterministic track. One crossing at most can occur in a rendered frame. */
class CourierRun(seed: Int) {
    data class Gate(val distance: Double, val signalLane: Int, val detourLane: Int?)
    enum class Crossing { SIGNAL, DETOUR, SHIELD, CRASH }

    private val random = Random(seed)
    private val track = ArrayDeque<Gate>(4)
    val gates: List<Gate> get() = track

    var distance = 0.0
        private set
    var lane = 1
        private set
    var score = 0
        private set
    var cleared = 0
        private set
    var streak = 0
        private set
    var shield = false
        private set
    var crashed = false
        private set

    val speed: Double get() = (0.78 + cleared * 0.032).coerceAtMost(1.88)

    init {
        track.addLast(Gate(1.05, signalLane = 1, detourLane = 0))
        repeat(3) { extendTrack() }
    }

    fun choose(lane: Int) {
        if (!crashed && lane in 0 until LANES) this.lane = lane
    }

    fun step(seconds: Double): Crossing? {
        if (crashed || !seconds.isFinite() || seconds <= 0.0) return null
        val gate = track.first()
        distance += seconds.coerceAtMost(0.05) * speed
        if (distance < gate.distance) return null
        val crossing = when (lane) {
            gate.signalLane -> {
                streak++
                score += 10 + 5 * streak.coerceAtMost(5)
                if (streak % SIGNALS_PER_SHIELD == 0) shield = true
                Crossing.SIGNAL
            }
            gate.detourLane -> {
                streak = 0
                score += 10
                Crossing.DETOUR
            }
            else -> {
                streak = 0
                if (shield) {
                    shield = false
                    Crossing.SHIELD
                } else {
                    distance = gate.distance
                    crashed = true
                    return Crossing.CRASH
                }
            }
        }
        cleared++
        track.removeFirst()
        extendTrack()
        return crossing
    }

    private fun extendTrack() {
        val previous = track.last()
        val index = cleared + track.size
        val signal = (previous.signalLane + random.nextInt(1, LANES)) % LANES
        val hasDetour = index < 6 || index % 3 != 2
        val detour = if (hasDetour) (signal + random.nextInt(1, LANES)) % LANES else null
        track.addLast(Gate(previous.distance + 0.86, signal, detour))
    }

    companion object {
        const val LANES = 3
        const val SIGNALS_PER_SHIELD = 5
    }
}
