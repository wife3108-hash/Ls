package com.example.tetrisbot

const val COLS = 10
const val ROWS = 20
const val SPAWN_ROWS = 4          // 頂部 4 列視為「正在掉落的方塊」區

typealias Cells = List<Pair<Int, Int>>   // (x, y)

fun normalize(c: Cells): Cells {
    val mx = c.minOf { it.first }; val my = c.minOf { it.second }
    return c.map { (it.first - mx) to (it.second - my) }
        .sortedWith(compareBy({ it.second }, { it.first }))
}

/** 順時針轉 90°（螢幕座標 y 向下） */
fun rotateCW(c: Cells): Cells = normalize(c.map { (x, y) -> (-y) to x })

private val BASES: List<Cells> = listOf(
    listOf(0 to 1, 1 to 1, 2 to 1, 3 to 1),   // I
    listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1),   // O
    listOf(1 to 0, 0 to 1, 1 to 1, 2 to 1),   // T
    listOf(1 to 0, 2 to 0, 0 to 1, 1 to 1),   // S
    listOf(0 to 0, 1 to 0, 1 to 1, 2 to 1),   // Z
    listOf(0 to 0, 0 to 1, 1 to 1, 2 to 1),   // J
    listOf(2 to 0, 0 to 1, 1 to 1, 2 to 1),   // L
)

private val ALL_SHAPES: Set<Cells> = BASES.flatMap { b ->
    var s = normalize(b); (0..3).map { s.also { _ -> s = rotateCW(s) } }
}.toSet()

fun isTetromino(c: Cells) = c.size == 4 && normalize(c) in ALL_SHAPES

data class Move(val rotations: Int, val col: Int, val score: Double)

private fun collides(b: Array<BooleanArray>, s: Cells, x: Int, y: Int) =
    s.any { (dx, dy) ->
        val cx = x + dx; val cy = y + dy
        cx !in 0 until COLS || cy >= ROWS || (cy >= 0 && b[cy][cx])
    }

private fun evaluate(b: Array<BooleanArray>, lines: Int): Double {
    val h = IntArray(COLS); var holes = 0
    for (x in 0 until COLS) {
        var seen = false
        for (y in 0 until ROWS) {
            if (b[y][x]) { if (!seen) { h[x] = ROWS - y; seen = true } }
            else if (seen) holes++
        }
    }
    val agg = h.sum()
    val bump = (0 until COLS - 1).sumOf { Math.abs(h[it] - h[it + 1]) }
    return -0.510066 * agg + 0.760666 * lines - 0.35663 * holes - 0.184483 * bump
}

/** 枚舉所有 旋轉×欄位，回傳最佳落點。rotations = 順時針旋轉次數 */
fun bestMove(board: Array<BooleanArray>, current: Cells): Move? {
    var best: Move? = null
    var s = normalize(current)
    val seen = HashSet<Cells>()
    for (k in 0..3) {
        if (seen.add(s)) {
            val w = s.maxOf { it.first } + 1
            for (x in 0..COLS - w) {
                if (collides(board, s, x, 0)) continue
                var y = 0
                while (!collides(board, s, x, y + 1)) y++
                val nb = Array(ROWS) { board[it].copyOf() }
                s.forEach { (dx, dy) -> nb[y + dy][x + dx] = true }
                val kept = nb.filter { row -> !row.all { it } }
                val lines = ROWS - kept.size
                val result = Array(ROWS) { i ->
                    if (i < lines) BooleanArray(COLS) else kept[i - lines]
                }
                val sc = evaluate(result, lines)
                if (best == null || sc > best.score) best = Move(k, x, sc)
            }
        }
        s = rotateCW(s)
    }
    return best
}

fun lockedOf(screen: Array<BooleanArray>) =
    Array(ROWS) { r -> if (r < SPAWN_ROWS) BooleanArray(COLS) else screen[r].copyOf() }

fun fallingAtSpawn(screen: Array<BooleanArray>): Cells =
    (0 until SPAWN_ROWS).flatMap { r -> (0 until COLS).filter { screen[r][it] }.map { it to r } }

fun diffCells(screen: Array<BooleanArray>, locked: Array<BooleanArray>): Cells =
    (0 until ROWS).flatMap { r -> (0 until COLS).filter { screen[r][it] && !locked[r][it] }.map { it to r } }
