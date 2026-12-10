package studio.touchline.core

import java.util.Random
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteSmootherTest {
    private fun body(x: Float, vx: Float = 0f, y: Float = 300f, vy: Float = 0f) = Body(x, y, vx, vy)

    @Test
    fun keepsMovingDuringAStallThenStopsAtTheCap() {
        val smoother = RemoteSmoother(maxExtrapolation = 0.15f)
        smoother.snap(body(100f, vx = 100f), 0.0)
        smoother.sample(0.10)
        assertEquals(110f, smoother.x, 0.01f)
        smoother.sample(0.50)
        assertEquals(115f, smoother.x, 0.01f)
    }

    @Test
    fun lateSnapshotDoesNotJumpAndThenConverges() {
        val smoother = RemoteSmoother(maxExtrapolation = 0.15f, decay = 0.09f)
        smoother.snap(body(100f, vx = 100f), 0.0)
        smoother.sample(0.15)
        val before = smoother.x
        // The host says the body kept going farther than the capped extrapolation reached.
        smoother.accept(body(130f, vx = 100f), 0.15)
        assertEquals("no jump on the frame the snapshot arrives", before, smoother.x, 0.01f)
        smoother.sample(0.15 + 0.09 * 6)
        assertEquals(130f + 100f * 0.15f, smoother.x, 0.2f)
    }

    @Test
    fun largeDifferenceIsAppliedAtOnce() {
        val smoother = RemoteSmoother(snapDistance = 48f)
        smoother.snap(body(100f), 0.0)
        smoother.accept(body(300f), 0.05)
        assertEquals(300f, smoother.x, 0.01f)
    }

    @Test
    fun neverLeavesThePitchWhileExtrapolating() {
        val smoother = RemoteSmoother()
        smoother.snap(body(Pitch.RIGHT - Pitch.PLAYER_RADIUS - 1f, vx = 900f), 0.0)
        smoother.sample(0.15)
        assertTrue(smoother.x <= Pitch.RIGHT - Pitch.PLAYER_RADIUS + 0.001f)
    }

    private class Result(val freezes: Int, val jumps: Int, val maxStep: Float, val meanStale: Float)

    /**
     * A rival moves back and forth at 150 units a second. The host sends every 36 ms. About one snapshot in twenty
     * starts a stall of 80 to 300 ms, and everything sent during it arrives together when it ends.
     */
    private fun simulate(smooth: Boolean, cap: Float = 0.15f): Result {
        val interval = 0.036
        val owd = 0.05
        val rng = Random(7)
        fun truthX(t: Double): Float {
            val phase = ((t / 0.8).toInt()) % 2
            val into = (t % 0.8)
            return (if (phase == 0) 100.0 + 150.0 * into else 220.0 - 150.0 * into).toFloat()
        }
        fun truthVx(t: Double) = if (((t / 0.8).toInt()) % 2 == 0) 150f else -150f

        val arrivals = ArrayList<Pair<Double, Body>>()
        var stallEnd = 0.0
        var previous = 0.0
        var k = 0
        while (k * interval < 20.0) {
            val sent = k * interval
            if (sent > stallEnd && rng.nextInt(20) == 0) stallEnd = sent + 0.08 + rng.nextDouble() * 0.22
            val nominal = sent + owd + rng.nextDouble() * 0.006
            val arrival = maxOf(previous, nominal, if (sent <= stallEnd) stallEnd + owd else 0.0)
            previous = arrival
            arrivals.add(arrival to body(truthX(sent), truthVx(sent).toFloat()))
            k++
        }

        val smoother = RemoteSmoother(maxExtrapolation = cap)
        var legacyX = truthX(0.0)
        var shownX = legacyX
        var lastShown = shownX
        var next = 0
        var latest: Body? = null
        var freezes = 0
        var jumps = 0
        var maxStep = 0f
        var staleSum = 0.0
        var frames = 0
        val dt = 1.0 / 120.0
        var t = 0.0
        while (t < 19.0) {
            var arrived = false
            while (next < arrivals.size && arrivals[next].first <= t) {
                latest = arrivals[next].second
                arrived = true
                next++
            }
            val target = latest
            if (target != null) {
                if (smooth) {
                    if (arrived) smoother.accept(target, t)
                    smoother.sample(t)
                    shownX = smoother.x
                } else {
                    legacyX += (target.x - legacyX) * (dt * 25).coerceIn(0.0, 1.0).toFloat()
                    shownX = legacyX
                }
            }
            if (t > 2.0) {
                val step = abs(shownX - lastShown)
                if (step < 0.05f) freezes++
                if (step > 4f) jumps++
                if (step > maxStep) maxStep = step
                staleSum += abs(shownX - truthX(t - owd))
                frames++
            }
            lastShown = shownX
            t += dt
        }
        return Result(freezes, jumps, maxStep, (staleSum / frames).toFloat())
    }

    @Test
    fun smoothingBeatsLerpToLatestOnABurstyLink() {
        val legacy = simulate(smooth = false)
        val smoothed = simulate(smooth = true)
        println("legacy   freezes=${legacy.freezes} jumps=${legacy.jumps} maxStep=${legacy.maxStep} stale=${legacy.meanStale}")
        println("smoothed freezes=${smoothed.freezes} jumps=${smoothed.jumps} maxStep=${smoothed.maxStep} stale=${smoothed.meanStale}")
        // Freezes that remain are stalls longer than the extrapolation cap, where holding still is deliberate.
        // A longer cap trades them for larger mistakes when the rival changes direction during the stall.
        val longer = simulate(smooth = true, cap = 0.25f)
        println("cap 0.25 freezes=${longer.freezes} jumps=${longer.jumps} maxStep=${longer.maxStep} stale=${longer.meanStale}")
        assertTrue("fewer freezes", smoothed.freezes < legacy.freezes)
        assertTrue("no more visible jumps", smoothed.jumps <= legacy.jumps)
        assertTrue("closer to the host's true position", smoothed.meanStale < legacy.meanStale)
    }
}
