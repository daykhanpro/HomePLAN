package oy.plan

import org.json.JSONArray
import org.json.JSONObject

// Ähli ölçegler santimetrde
data class Open(val at: Int, val door: Boolean) { val w get() = if (door) 90 else 120 }
data class Wall(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val opens: List<Open> = emptyList()) {
    val hor get() = y1 == y2
    val len get() = (x2 - x1) + (y2 - y1)
}
fun wall(ax: Int, ay: Int, bx: Int, by: Int, o: List<Open> = emptyList()) =
    Wall(minOf(ax, bx), minOf(ay, by), maxOf(ax, bx), maxOf(ay, by), o)
data class Label(val x: Int, val y: Int, val name: String)
data class Plan(val walls: List<Wall> = emptyList(), val labels: List<Label> = emptyList())

class Room(private val cells: List<IntArray>) {
    val area = cells.sumOf { (it[2] - it[0]).toDouble() * (it[3] - it[1]) } / 10000
    private val big = cells.maxBy { (it[2] - it[0]).toLong() * (it[3] - it[1]) }
    val cx = (big[0] + big[2]) / 2f
    val cy = (big[1] + big[3]) / 2f
    fun has(x: Float, y: Float) = cells.any { x >= it[0] && x <= it[2] && y >= it[1] && y <= it[3] }
}

fun Plan.rooms(): List<Room> {
    val xs = walls.flatMap { listOf(it.x1, it.x2) }.distinct().sorted()
    val ys = walls.flatMap { listOf(it.y1, it.y2) }.distinct().sorted()
    val nx = xs.size - 1
    val ny = ys.size - 1
    if (nx < 1 || ny < 1) return emptyList()
    fun vert(i: Int, j: Int) = walls.any { !it.hor && it.x1 == xs[i] && it.y1 <= ys[j] && it.y2 >= ys[j + 1] }
    fun horz(i: Int, j: Int) = walls.any { it.hor && it.y1 == ys[j] && it.x1 <= xs[i] && it.x2 >= xs[i + 1] }
    val seen = Array(nx) { BooleanArray(ny) }
    val out = mutableListOf<Room>()
    for (a in 0 until nx) for (b in 0 until ny) {
        if (seen[a][b]) continue
        seen[a][b] = true
        var closed = true
        val cells = mutableListOf<IntArray>()
        val queue = ArrayDeque(listOf(a to b))
        while (queue.isNotEmpty()) {
            val (i, j) = queue.removeFirst()
            cells += intArrayOf(xs[i], ys[j], xs[i + 1], ys[j + 1])
            fun go(u: Int, v: Int, blocked: Boolean) {
                if (blocked) return
                if (u !in 0 until nx || v !in 0 until ny) closed = false
                else if (!seen[u][v]) { seen[u][v] = true; queue.add(u to v) }
            }
            go(i - 1, j, vert(i, j))
            go(i + 1, j, vert(i + 1, j))
            go(i, j - 1, horz(i, j))
            go(i, j + 1, horz(i, j + 1))
        }
        if (closed) out += Room(cells)
    }
    return out
}

fun Plan.toJson(): String = JSONObject()
    .put("walls", JSONArray(walls.map { w ->
        JSONObject().put("p", JSONArray(listOf(w.x1, w.y1, w.x2, w.y2)))
            .put("o", JSONArray(w.opens.map { JSONArray(listOf(it.at, it.door)) }))
    }))
    .put("labels", JSONArray(labels.map { JSONArray(listOf(it.x, it.y, it.name)) }))
    .toString()

private fun <T> JSONArray.list(f: (Int) -> T) = List(length(), f)

fun planOf(s: String): Plan = runCatching {
    val j = JSONObject(s)
    val w = j.getJSONArray("walls")
    val l = j.getJSONArray("labels")
    Plan(w.list { i ->
        val o = w.getJSONObject(i)
        val p = o.getJSONArray("p")
        val d = o.getJSONArray("o")
        Wall(p.getInt(0), p.getInt(1), p.getInt(2), p.getInt(3),
            d.list { Open(d.getJSONArray(it).getInt(0), d.getJSONArray(it).getBoolean(1)) })
    }, l.list { l.getJSONArray(it).let { a -> Label(a.getInt(0), a.getInt(1), a.getString(2)) } })
}.getOrDefault(Plan())
