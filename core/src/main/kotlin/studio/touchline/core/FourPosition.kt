package studio.touchline.core

/** Immutable, gravity-checked board. Rows are numbered from the top. */
class FourPosition private constructor(
    val first: Int,
    val moves: List<Int>,
    private val cells: IntArray,
    val winningCells: List<Int>,
) {
    val winner: Int? get() = winningCells.firstOrNull()?.let { cells[it] }
    val finished: Boolean get() = winningCells.isNotEmpty() || moves.size == SIZE
    val turn: Int get() = (first + moves.size) % 2

    fun cell(column: Int, row: Int): Int = cells[row * COLUMNS + column]

    fun canDrop(column: Int): Boolean = column in 0 until COLUMNS && !finished && cells[column] == EMPTY

    fun drop(column: Int, player: Int = turn, ply: Int = moves.size): FourPosition? {
        if (player != turn || ply != moves.size || !canDrop(column)) return null
        val row = (ROWS - 1 downTo 0).first { cell(column, it) == EMPTY }
        val updated = cells.copyOf()
        updated[row * COLUMNS + column] = player
        val line = DIRECTIONS.firstNotNullOfOrNull { (dx, dy) ->
            fun scan(step: Int): List<Int> {
                val run = mutableListOf<Int>()
                var x = column + step * dx
                var y = row + step * dy
                while (x in 0 until COLUMNS && y in 0 until ROWS && updated[y * COLUMNS + x] == player) {
                    run.add(y * COLUMNS + x)
                    x += step * dx
                    y += step * dy
                }
                return run
            }
            val before = scan(-1).take(3)
            val after = scan(1).take(3 - before.size)
            if (before.size + after.size == 3) before.asReversed() + (row * COLUMNS + column) + after else null
        }.orEmpty()
        return FourPosition(first, moves + column, updated, line)
    }

    companion object {
        const val COLUMNS = 7
        const val ROWS = 6
        const val SIZE = COLUMNS * ROWS
        const val EMPTY = -1
        private val DIRECTIONS = listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1)

        fun start(first: Int = 0): FourPosition = FourPosition(first, emptyList(), IntArray(SIZE) { EMPTY }, emptyList())

        fun replay(first: Int, moves: List<Int>): FourPosition? {
            if (first !in 0..1 || moves.size > SIZE) return null
            var position = start(first)
            for (column in moves) position = position.drop(column) ?: return null
            return position
        }
    }
}
