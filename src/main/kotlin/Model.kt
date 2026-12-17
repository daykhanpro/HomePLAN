package oy.plan

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

// Ähli ölçegler santimetrde
data class Open(val at: Int, val door: Boolean, val side: Boolean = false, val hinge: Boolean = false, val w: Int = if (door) 90 else 120)
// t: diwaryň öz galyňlygy; null bolsa planyňky (Plan.thick)
data class Wall(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val opens: List<Open> = emptyList(), val t: Int? = null) {
    val hor get() = y1 == y2
    val vert get() = x1 == x2
    val straight get() = hor || vert
    val len get() = hypot((x2 - x1).toFloat(), (y2 - y1).toFloat()).roundToInt()
    private val raw get() = hypot((x2 - x1).toDouble(), (y2 - y1).toDouble()).coerceAtLeast(1e-9)
    val ux get() = (x2 - x1) / raw // diwaryň ugry
    val uy get() = (y2 - y1) / raw
    // (x, y) nokadyň diwaryň başyndan diwar boýunça uzaklygy
    fun along(x: Double, y: Double) = (x - x1) * ux + (y - y1) * uy
    // Diwaryň çyzygyndan uzaklyk
    fun off(x: Double, y: Double) = abs((y - y1) * ux - (x - x1) * uy)
    fun dist(x: Double, y: Double): Double {
        val a = along(x, y).coerceIn(0.0, raw)
        return hypot(x - x1 - ux * a, y - y1 - uy * a)
    }
    fun parallel(k: Wall) = abs(ux * k.uy - uy * k.ux) < 0.01
}
const val TOL = 1.5 // sm, tegeleklemek ýalňyşlygy
// Iki çyzygyň kesişýän nokady (parallel bolsa null)
fun cross(a: Wall, b: Wall): Pair<Double, Double>? {
    if (a.parallel(b)) return null
    val t = ((b.x1 - a.x1) * b.uy - (b.y1 - a.y1) * b.ux) / (a.ux * b.uy - a.uy * b.ux)
    return a.x1 + a.ux * t to a.y1 + a.uy * t
}
fun overlap(a: Wall, b: Wall) = a.off(b.x1.toDouble(), b.y1.toDouble()) <= TOL && a.off(b.x2.toDouble(), b.y2.toDouble()) <= TOL && run {
    val p = a.along(b.x1.toDouble(), b.y1.toDouble())
    val q = a.along(b.x2.toDouble(), b.y2.toDouble())
    minOf(a.len.toDouble(), maxOf(p, q)) - maxOf(0.0, minOf(p, q)) > TOL
}
fun wall(ax: Int, ay: Int, bx: Int, by: Int, o: List<Open> = emptyList(), t: Int? = null) =
    if (ax < bx || (ax == bx && ay <= by)) Wall(ax, ay, bx, by, o, t) else Wall(bx, by, ax, ay, o, t)
const val T = 14 // diwaryň ilkibaşdaky galyňlygy (sm); plan boýunça Plan.thick

// Beýleki gapy/penjireleriň we başga diwar birikýän ýerleriň üstüne düşmeýän iň ýakyn ýer
fun Wall.fit(want: Int, width: Int, skip: Int = -1, joints: List<Pair<Int, Int>> = emptyList()): Int? = (0..len - width)
    .filter { a ->
        opens.indices.none { it != skip && a < opens[it].at + opens[it].w && a + width > opens[it].at } &&
            joints.none { (at, half) -> a < at + half && a + width > at - half }
    }
    .minByOrNull { kotlin.math.abs(it - want) }

// Diwar gysgalanda gapy/penjireleri täzeden ýerleşdirýär, sygmasa null
fun Wall.refit(): Wall? {
    var rest = opens.sumOf { it.w }
    if (rest > len) return null
    var end = 0
    return copy(opens = opens.sortedBy { it.at }.map {
        val a = it.at.coerceIn(end, len - rest)
        rest -= it.w
        end = a + it.w
        it.copy(at = a)
    })
}

data class Label(val x: Int, val y: Int, val name: String)
data class Plan(val walls: List<Wall> = emptyList(), val labels: List<Label> = emptyList(), val thick: Int = T)

fun Plan.th(w: Wall) = w.t ?: thick

// Diwaryň ujy näçe uzaldylyp çyzylmaly: burçda birikýän diwaryň ýarym galyňlygy
fun Plan.cap(w: Wall, x: Int, y: Int): Float =
    (walls.filter { !it.parallel(w) && it.dist(x.toDouble(), y.toDouble()) <= TOL }.maxOfOrNull { th(it) } ?: th(w)) / 2f

// Diwara başga diwar birikýän ýerler: (diwaryň başyndan uzaklyk, birikýän diwaryň ýarym galyňlygy), sm
fun Plan.joints(w: Wall): List<Pair<Int, Int>> = walls.mapNotNull { k ->
    val c = cross(w, k) ?: return@mapNotNull null
    if (w.dist(c.first, c.second) > TOL || k.dist(c.first, c.second) > TOL) null else w.along(c.first, c.second).roundToInt() to th(k) / 2
}

// Birikýän ýere düşen gapy/penjireleri ýakyn boş ýere geçirýär, sygmasa null
fun Plan.fixOpens(): Plan? = copy(walls = walls.map { w ->
    val js = joints(w)
    var cur = w
    w.opens.indices.forEach { idx ->
        val o = cur.opens[idx]
        if (js.any { (at, half) -> o.at < at + half && o.at + o.w > at - half }) {
            val at = cur.fit(o.at, o.w, idx, js) ?: return null
            cur = cur.copy(opens = cur.opens.mapIndexed { n, q -> if (n == idx) q.copy(at = at) else q })
        }
    }
    cur
})

// i-nji diwary (we şol çyzykda oňa uç-uça birikýänleri) d sm gapdala süýşürýär.
// Ujy degýän diwarlar uzalýar/gysgalýar, burçlary saklanýar. Mümkin däl bolsa null
fun Plan.moveWall(i: Int, d: Double): Plan? {
    val w = walls[i]
    fun Wall.touches(x: Int, y: Int) = dist(x.toDouble(), y.toDouble()) <= TOL
    val chain = mutableSetOf(i)
    var grew = true
    while (grew) {
        grew = false
        walls.forEachIndexed { j, k ->
            if (j !in chain && k.parallel(w) && w.off(k.x1.toDouble(), k.y1.toDouble()) <= TOL &&
                chain.any { c -> val q = walls[c]; q.touches(k.x1, k.y1) || q.touches(k.x2, k.y2) }
            ) {
                chain += j
                grew = true
            }
        }
    }
    val sx = (-w.uy * d).roundToInt()
    val sy = (w.ux * d).roundToInt()
    val line = w.copy(x1 = w.x1 + sx, y1 = w.y1 + sy, x2 = w.x2 + sx, y2 = w.y2 + sy)
    // Süýşen diwardaky nokadyň täze ýeri
    fun moved(x: Int, y: Int): Pair<Int, Int>? {
        val k = walls.indices.firstOrNull { it !in chain && !walls[it].parallel(w) && walls[it].touches(x, y) }
            ?: return x + sx to y + sy
        val q = walls[k]
        val c = cross(q, line) ?: return null
        val inside = !q.touches(x, y) || (q.along(x.toDouble(), y.toDouble()).let { it <= TOL || it >= q.len - TOL }) ||
            q.dist(c.first, c.second) <= TOL
        return if (inside) c.first.roundToInt() to c.second.roundToInt() else null
    }
    val next = walls.mapIndexed { j, k ->
        fun on(x: Int, y: Int) = j in chain || chain.any { walls[it].touches(x, y) }
        val a = if (on(k.x1, k.y1)) moved(k.x1, k.y1) ?: return null else k.x1 to k.y1
        val b = if (on(k.x2, k.y2)) moved(k.x2, k.y2) ?: return null else k.x2 to k.y2
        if (a == k.x1 to k.y1 && b == k.x2 to k.y2) k else {
            if ((b.first - a.first) * k.ux + (b.second - a.second) * k.uy <= 0) return null
            // gapy/penjire öz ýerinde galar ýaly
            val shift = k.along(a.first.toDouble(), a.second.toDouble()).roundToInt()
            val o = if (j in chain && a.first - k.x1 == sx && a.second - k.y1 == sy) k.opens
                else k.opens.map { it.copy(at = it.at - shift) }
            Wall(a.first, a.second, b.first, b.second, o, k.t).refit() ?: return null
        }
    }
    // Süýşen diwar başga diwaryň üstüne düşmeli däl
    val bad = next.indices.any { p -> next[p] != walls[p] && next.indices.any { q -> p != q && overlap(next[p], next[q]) } }
    return if (bad) null else copy(walls = next).fixOpens()
}

// Gyşyk diwaryň uzynlygyny üýtgedýär: ujundaky diwar burçuny üýtgetmän süýşýär
fun Plan.stretch(i: Int, len: Int): Plan? {
    val w = walls[i]
    val x = w.x1 + w.ux * len
    val y = w.y1 + w.uy * len
    val ends = walls.indices.filter { !walls[it].parallel(w) && walls[it].dist(w.x2.toDouble(), w.y2.toDouble()) <= TOL }
    val j = ends.firstOrNull { walls[it].straight } ?: ends.firstOrNull()
    if (j == null) {
        val n = w.copy(x2 = x.roundToInt(), y2 = y.roundToInt()).refit() ?: return null
        return copy(walls = walls.toMutableList().also { it[i] = n }).fixOpens()
    }
    val k = walls[j]
    return moveWall(j, (y - w.y2) * k.ux - (x - w.x2) * k.uy)
}

// Täze diwary goşýar; eýýäm bar bolan diwaryň üstüne düşýän bölegi kesýär. Hiç zat galmasa null
fun Plan.addWall(d: Wall): Plan? {
    val hi = d.len.toDouble()
    val cuts = walls.filter { overlap(d, it) }.map {
        val p = d.along(it.x1.toDouble(), it.y1.toDouble())
        val q = d.along(it.x2.toDouble(), it.y2.toDouble())
        minOf(p, q) to maxOf(p, q)
    }.sortedBy { it.first }
    val pieces = mutableListOf<Pair<Double, Double>>()
    var cur = 0.0
    for ((a, b) in cuts) {
        if (b <= cur) continue
        if (a >= hi) break
        if (a > cur + TOL) pieces += cur to a
        cur = maxOf(cur, b)
    }
    if (cur < hi - TOL) pieces += cur to hi
    if (pieces.isEmpty()) return null
    fun x(a: Double) = (d.x1 + d.ux * a).roundToInt()
    fun y(a: Double) = (d.y1 + d.uy * a).roundToInt()
    return copy(walls = walls + pieces.map { (a, b) -> wall(x(a), y(a), x(b), y(b)) })
}

// Diwarlar üýtgände otag atlaryny şol otagyň içinde saklaýar (köne meýdan boýunça gabat gelýän otagy tapýar)
fun Plan.relabel(old: Plan): Plan {
    val before = old.rooms()
    val after = rooms()
    if (after.isEmpty()) return this
    // umumy meýdany nokatlar arkaly çaklaýar
    fun inter(a: Room, b: Room) = a.samples().count { b.has(it.first, it.second) }
    return copy(labels = labels.map { l ->
        val r = before.firstOrNull { it.has(l.x.toFloat(), l.y.toFloat()) } ?: return@map l
        val best = after.maxByOrNull { inter(r, it) } ?: return@map l
        if (inter(r, best) == 0 || best.has(l.x.toFloat(), l.y.toFloat())) l
        else l.copy(x = best.cx.toInt(), y = best.cy.toInt())
    })
}

// area: diwaryň içki ölçegi boýunça (diwaryň ýarym galyňlygy aýrylan) m²
// rings: daşky araçäk we içindäki boşluklar (x, y, x, y, ...)
class Room(val rings: List<FloatArray>, val area: Double) {
    private fun xsAt(y: Float): List<Float> = rings.flatMap { r ->
        (0 until r.size / 2).mapNotNull { i ->
            val j = (i + 1) % (r.size / 2)
            val ay = r[2 * i + 1]
            val by = r[2 * j + 1]
            if ((ay > y) == (by > y)) null else r[2 * i] + (y - ay) / (by - ay) * (r[2 * j] - r[2 * i])
        }
    }.sorted()
    fun has(x: Float, y: Float) = xsAt(y).count { it > x } % 2 == 1
    private val ys = rings[0].filterIndexed { i, _ -> i % 2 == 1 }
    private val xs = rings[0].filterIndexed { i, _ -> i % 2 == 0 }
    val cy = (ys.min() + ys.max()) / 2f + 0.37f
    val cx = xsAt(cy).chunked(2).filter { it.size == 2 }.maxByOrNull { it[1] - it[0] }
        ?.let { (it[0] + it[1]) / 2f } ?: ((xs.min() + xs.max()) / 2f)
    fun samples(): List<Pair<Float, Float>> = (0 until 20).flatMap { i ->
        (0 until 20).map { j ->
            xs.min() + (xs.max() - xs.min()) * (i + 0.5f) / 20 to ys.min() + (ys.max() - ys.min()) * (j + 0.5f) / 20
        }
    }.filter { has(it.first, it.second) }
}

// Diwarlardan emele gelýän ýapyk meýdanlary tapýar (gyşyk diwarlar bilen hem)
fun Plan.rooms(): List<Room> {
    val px = mutableListOf<Double>()
    val py = mutableListOf<Double>()
    fun node(x: Double, y: Double) {
        if (px.indices.none { hypot(px[it] - x, py[it] - y) <= 2.0 }) { px += x; py += y }
    }
    walls.forEach { node(it.x1.toDouble(), it.y1.toDouble()); node(it.x2.toDouble(), it.y2.toDouble()) }
    walls.forEachIndexed { i, a ->
        for (j in i + 1 until walls.size) {
            val c = cross(a, walls[j]) ?: continue
            if (a.dist(c.first, c.second) <= TOL && walls[j].dist(c.first, c.second) <= TOL) node(c.first, c.second)
        }
    }
    val near = List(px.size) { mutableSetOf<Int>() }
    val halves = mutableMapOf<Pair<Int, Int>, Double>() // gapdalyň ýarym galyňlygy
    walls.forEach { w ->
        px.indices.filter { w.dist(px[it], py[it]) <= 2.0 }.sortedBy { w.along(px[it], py[it]) }
            .zipWithNext().forEach { (a, b) -> near[a] += b; near[b] += a; halves[a to b] = th(w) / 2.0; halves[b to a] = th(w) / 2.0 }
    }
    // Ujy boş diwarlar otag emele getirmeýär
    var again = true
    while (again) {
        again = false
        near.indices.forEach { v ->
            if (near[v].size == 1) {
                near[near[v].first()] -= v
                near[v].clear()
                again = true
            }
        }
    }
    val comp = IntArray(px.size) { -1 }
    fun mark(v: Int, c: Int) {
        if (comp[v] >= 0) return
        comp[v] = c
        near[v].forEach { mark(it, c) }
    }
    px.indices.forEach { mark(it, it) }
    fun angle(a: Int, b: Int) = atan2(py[b] - py[a], px[b] - px[a])
    val order = near.indices.map { v -> near[v].sortedBy { angle(v, it) } }
    class Face(val ids: List<Int>) {
        val ring = FloatArray(ids.size * 2) { (if (it % 2 == 0) px[ids[it / 2]] else py[ids[it / 2]]).toFloat() }
        val signed: Double
        val inner: Double
        init {
            var a = 0.0
            var strip = 0.0
            var corner = 0.0
            ids.indices.forEach { n ->
                val u = ids[n]
                val v = ids[(n + 1) % ids.size]
                val q = ids[(n + 2) % ids.size]
                a += (px[u] * py[v] - px[v] * py[u]) / 2
                val h = halves.getValue(u to v)
                val g = halves.getValue(v to q)
                strip += hypot(px[v] - px[u], py[v] - py[u]) * h
                var turn = angle(v, q) - angle(u, v)
                if (turn > PI) turn -= 2 * PI
                if (turn < -PI) turn += 2 * PI
                // burçda iki gezek aýrylan bölegi yzyna goşýar
                if (abs(turn) < 3.0) corner += when {
                    h == g -> h * h * tan(turn / 2)
                    abs(turn) < 0.15 -> 0.0
                    else -> (h * g - (h * h + g * g) * cos(turn) / 2) / sin(turn)
                }
            }
            signed = a
            inner = a - strip + corner
        }
    }
    val seen = mutableSetOf<Pair<Int, Int>>()
    val faces = mutableListOf<Face>()
    near.indices.forEach { a ->
        order[a].forEach { b ->
            var u = a
            var v = b
            val ids = mutableListOf<Int>()
            while (seen.add(u to v)) {
                ids += u
                val o = order[v]
                val w = o[(o.indexOf(u) - 1 + o.size) % o.size]
                u = v
                v = w
            }
            if (ids.isNotEmpty()) faces += Face(ids)
        }
    }
    val inside = faces.filter { it.signed > 1.0 }
    val holes = faces.filter { it.signed < -1.0 }.groupBy { hole ->
        val v = hole.ids.first()
        inside.filter { comp[it.ids.first()] != comp[v] && Room(listOf(it.ring), 0.0).has(px[v].toFloat(), py[v].toFloat()) }
            .minByOrNull { it.signed }
    }
    return inside.map { f ->
        val own = holes[f].orEmpty()
        Room(listOf(f.ring) + own.map { it.ring }, maxOf(0.0, f.inner + own.sumOf { it.inner }) / 10000)
    }
}

fun Plan.toJson(): String = JSONObject()
    .put("walls", JSONArray(walls.map { w ->
        JSONObject().put("p", JSONArray(listOf(w.x1, w.y1, w.x2, w.y2)))
            .put("o", JSONArray(w.opens.map { JSONArray(listOf(it.at, it.door, it.side, it.hinge, it.w)) }))
            .putOpt("t", w.t)
    }))
    .put("labels", JSONArray(labels.map { JSONArray(listOf(it.x, it.y, it.name)) }))
    .put("t", thick)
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
            d.list { d.getJSONArray(it).let { a ->
                val door = a.getBoolean(1)
                Open(a.getInt(0), door, a.optBoolean(2), a.optBoolean(3), a.optInt(4, if (door) 90 else 120))
            } },
            if (o.has("t")) o.getInt("t").coerceIn(5, 50) else null)
    }, l.list { l.getJSONArray(it).let { a -> Label(a.getInt(0), a.getInt(1), a.getString(2)) } }, thick = j.optInt("t", T).coerceIn(5, 50))
}.getOrDefault(Plan())
