package studio.touchline.core

/** A monotonic send deadline that keeps its phase across render frames and skips missed periods. */
class SendCadence(private val intervalNs: Long) {
    private var deadline = 0L
    private var scheduled = false

    init {
        require(intervalNs > 0)
    }

    fun reset() {
        scheduled = false
    }

    fun due(now: Long, urgent: Boolean = false): Boolean {
        if (!scheduled || urgent) {
            scheduled = true
            deadline = now + intervalNs
            return true
        }
        val late = now - deadline
        if (late < 0) return false
        deadline = now + (intervalNs - late % intervalNs)
        return true
    }
}
