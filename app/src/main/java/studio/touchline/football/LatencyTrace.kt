package studio.touchline.football

import java.io.File
import studio.touchline.core.MatchMessage

/** Opt-in, debug-only capture. All durations use a single device's monotonic clock. */
internal class LatencyTrace(val mode: Mode, val label: String) {
    private data class Sample(val metric: String, val value: Long, val sequence: Int, val time: Long)
    private val samples = ArrayList<Sample>()
    private val snapshotTimes = LinkedHashMap<Int, Long>()
    private var latestSnapshot = 0L
    private var captureEnded = false

    @Synchronized
    fun record(metric: String, value: Long, sequence: Int = 0, now: Long = System.nanoTime()) {
        if (!captureEnded && samples.size < CAPACITY) samples.add(Sample(metric, value, sequence, now))
    }

    fun elapsed(metric: String, since: Long, sequence: Int = 0, now: Long = System.nanoTime()) {
        if (since != 0L && now >= since) record(metric, now - since, sequence, now)
    }

    @Synchronized
    fun snapshotArrived(tick: Int, now: Long) {
        elapsed("snapshot_gap_ns", latestSnapshot, tick, now)
        latestSnapshot = now
        snapshotTimes[tick] = now
        if (snapshotTimes.size > 128) snapshotTimes.remove(snapshotTimes.keys.first())
    }

    @Synchronized
    fun snapshotDrawn(tick: Int, now: Long) {
        elapsed("guest_snapshot_age_ns", snapshotTimes.remove(tick) ?: 0L, tick, now)
    }

    @Synchronized
    fun seal() {
        captureEnded = true
    }

    fun export(cache: File) {
        val temporary = File(cache, "latency.csv.tmp")
        temporary.bufferedWriter().use { out ->
            out.appendLine("metric,value,sequence,monotonic_ns,role,label")
            for (row in samples) {
                out.appendLine("${row.metric},${row.value},${row.sequence},${row.time},$mode,$label")
            }
        }
        check(temporary.renameTo(File(cache, "latency.csv")))
    }

    companion object {
        const val EXTRA = "latency_trace"
        private const val CAPACITY = 60_000

        fun sequence(message: MatchMessage): Int = when (message) {
            is MatchMessage.Snapshot -> message.frame.tick
            is MatchMessage.Input -> message.clientTick
            else -> 0
        }
    }
}
