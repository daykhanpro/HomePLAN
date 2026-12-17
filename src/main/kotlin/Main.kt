package oy.plan

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import android.widget.Toast
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    var open by remember { mutableStateOf<File?>(null) }
                    Box(Modifier.safeDrawingPadding()) {
                        val f = open
                        if (f == null) Home { open = it } else Editor(f, { open = it }) { open = null }
                    }
                }
            }
        }
    }
}

private const val MIN_SCALE = 0.02f // uly planlar hem sygar ýaly
private const val MAX_SCALE = 3f

@Composable
fun Home(onOpen: (File) -> Unit) {
    val dir = LocalContext.current.filesDir
    fun load() = dir.listFiles { f -> f.extension == "json" }.orEmpty().sortedByDescending { it.lastModified() }
    var files by remember { mutableStateOf(load()) }
    var remove by remember { mutableStateOf<File?>(null) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Öý Plan", style = MaterialTheme.typography.headlineMedium)
        LazyColumn(Modifier.weight(1f)) {
            items(files) { f ->
                Row(Modifier.fillMaxWidth().clickable { onOpen(f) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(f.nameWithoutExtension, Modifier.weight(1f))
                    TextButton({ remove = f }) { Text("Poz") }
                }
            }
        }
        Button({
            var n = 1
            while (File(dir, "Plan $n.json").exists()) n++
            onOpen(File(dir, "Plan $n.json").apply { writeText(Plan().toJson()) })
        }, Modifier.fillMaxWidth()) { Text("Täze plan") }
    }
    remove?.let { f ->
        AlertDialog(onDismissRequest = { remove = null },
            title = { Text("${f.nameWithoutExtension} pozulsynmy?") },
            confirmButton = { TextButton({ f.delete(); files = load(); remove = null }) { Text("Hawa") } },
            dismissButton = { TextButton({ remove = null }) { Text("Ýok") } })
    }
}

@Composable
fun Editor(file: File, onRename: (File) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var plan by remember { mutableStateOf(planOf(file.readText())) }
    val undo = remember { mutableStateListOf<Plan>() }
    val redo = remember { mutableStateListOf<Plan>() }
    var tool by remember { mutableIntStateOf(0) }
    var scale by remember { mutableFloatStateOf(0.7f) }
    var off by remember { mutableStateOf(Offset(60f, 60f)) }
    var draft by remember { mutableStateOf<Wall?>(null) }
    var picked by remember { mutableStateOf<Int?>(null) }
    var naming by remember { mutableStateOf<Offset?>(null) }
    var input by remember { mutableStateOf("") }
    var opening by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var moving by remember { mutableStateOf<Plan?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var thicking by remember { mutableStateOf(false) }
    var thickInput by remember { mutableStateOf("") }
    BackHandler { onBack() }
    // Plany ekranyň ortasyna sygdyrýar (töwereginde boşluk: gapy we ölçeg ýazgylary üçin)
    fun fit(width: Int, height: Int) {
        if (plan.walls.isEmpty() || width <= 0 || height <= 0) return
        val xs = plan.walls.flatMap { listOf(it.x1, it.x2) }
        val ys = plan.walls.flatMap { listOf(it.y1, it.y2) }
        val wide = xs.max() - xs.min() + 2 * plan.margin()
        val high = ys.max() - ys.min() + 2 * plan.margin()
        scale = minOf(width / wide, height / high).coerceIn(MIN_SCALE, MAX_SCALE)
        off = Offset(width / 2f - (xs.min() + xs.max()) / 2f * scale, height / 2f - (ys.min() + ys.max()) / 2f * scale)
    }
    fun toast(t: String) = Toast.makeText(ctx, t, Toast.LENGTH_SHORT).show()

    fun set(p: Plan) { plan = p; file.writeText(p.toJson()) }
    fun change(p: Plan) { undo.add(plan); redo.clear(); set(p) }
    fun world(o: Offset) = (o - off) / scale
    fun snap(v: Float, known: List<Int>) =
        known.minByOrNull { abs(it - v) }?.takeIf { abs(it - v) < 30 } ?: ((v / 50).roundToInt() * 50)
    fun vertex(p: Offset) = plan.walls.flatMap { listOf(it.x1 to it.y1, it.x2 to it.y2) }
        .minByOrNull { hypot(it.first - p.x, it.second - p.y) }?.takeIf { hypot(it.first - p.x, it.second - p.y) < 30 }
    fun point(o: Offset) = world(o).let { w ->
        vertex(w) ?: (snap(w.x, plan.walls.flatMap { listOf(it.x1, it.x2) }) to snap(w.y, plan.walls.flatMap { listOf(it.y1, it.y2) }))
    }
    // Täze diwar: tekize/dike ýakyn bolsa göni, bolmasa gyşyk
    fun drawn(from: Offset, to: Offset): Wall {
        val a = point(from)
        var b = point(to)
        val d = to - from
        val atVertex = vertex(world(to)) != null
        val hor = !atVertex && abs(d.y) < abs(d.x) * 0.18f
        val ver = !atVertex && abs(d.x) < abs(d.y) * 0.18f
        if (hor) b = b.first to a.second
        if (ver) b = a.first to b.second
        // Ujy gyşyk diwara ýakyn bolsa, oňa birikdirýär
        if (!atVertex) plan.walls.firstOrNull { !it.straight && it.dist(b.first.toDouble(), b.second.toDouble()) < 30 }?.let { k ->
            val c = if (hor || ver) cross(k, wall(a.first, a.second, b.first, b.second))
                else k.along(b.first.toDouble(), b.second.toDouble()).let { k.x1 + k.ux * it to k.y1 + k.uy * it }
            if (c != null && k.dist(c.first, c.second) <= TOL) b = c.first.roundToInt() to c.second.roundToInt()
        }
        return wall(a.first, a.second, b.first, b.second)
    }
    fun along(w: Wall, p: Offset) = w.along(p.x.toDouble(), p.y.toDouble()).roundToInt()
    fun dist(w: Wall, p: Offset) = w.dist(p.x.toDouble(), p.y.toDouble())
    // Basylan ýerdäki gapy/penjire: (diwar, deşik)
    fun hit(o: Offset, reach: Float): Pair<Int, Int>? {
        val p = world(o)
        plan.walls.forEachIndexed { i, w ->
            val off = w.off(p.x.toDouble(), p.y.toDouble())
            val j = w.opens.indexOfFirst { along(w, p) in it.at..it.at + it.w }
            if (j >= 0 && off <= reach / scale) return i to j
        }
        return null
    }
    // Basylan ýere iň ýakyn diwar
    fun near(o: Offset, reach: Float): Int? {
        val p = world(o)
        return plan.walls.indices.minByOrNull { dist(plan.walls[it], p) }?.takeIf { dist(plan.walls[it], p) <= reach / scale }
    }
    fun edit(at: Pair<Int, Int>, f: (Open) -> Open?) = plan.copy(walls = plan.walls.mapIndexed { i, w ->
        if (i != at.first) w else w.copy(opens = w.opens.mapIndexedNotNull { j, q -> if (j == at.second) f(q) else q })
    })
    fun tap(o: Offset, reach: Float) {
        val p = world(o)
        if (tool == 3) {
            if (plan.rooms().any { it.has(p.x, p.y) }) { input = ""; naming = p }
            return
        }
        if (tool == 4) hit(o, reach)?.let { opening = it; input = plan.walls[it.first].opens[it.second].w.toString(); return }
        val i = near(o, reach) ?: return
        val w = plan.walls[i]
        if (tool == 4) {
            input = "%.2f".format(w.len / 100f); thickInput = plan.th(w).toString(); picked = i
        } else if (tool != 0) {
            val new = Open(0, tool == 1)
            val at = w.fit(along(w, p) - new.w / 2, new.w, joints = plan.joints(w)) ?: return toast("Bu diwarda boş ýer ýok")
            change(plan.copy(walls = plan.walls.toMutableList().also { it[i] = w.copy(opens = w.opens + new.copy(at = at)) }))
        }
    }
    // Uzynlyk üýtgände diňe şu diwara hakykatdan birikýän diwarlar süýşýär.
    // Şol bir çyzykda ýatan, ýöne degmeýän diwarlara el degmeýär.
    fun fail(t: String): Plan? { toast(t); return null }
    fun resize(plan: Plan, i: Int, len: Int): Plan? {
        val w = plan.walls[i]
        if (!w.straight) {
            return plan.stretch(i, len)?.relabel(plan) ?: fail("Bu uzynlyk mümkin däl")
        }
        val hor = w.hor
        val old = if (hor) w.x2 else w.y2
        val new = old + len - w.len
        val c0 = if (hor) w.y1 else w.x1 // diwaryň ikinji koordinatasy
        fun m(v: Int) = if (v == old) new else v
        fun s1(k: Wall) = if (hor) k.y1 else k.x1 // perpendikulýar diwaryň aralygy
        fun s2(k: Wall) = if (hor) k.y2 else k.x2
        // 1) Ujuna degýän perpendikulýar diwarlar (we olara zynjyr bolup ýalanýanlar)
        val group = mutableSetOf<Int>()
        var grew = true
        while (grew) {
            grew = false
            plan.walls.forEachIndexed { j, k ->
                if (j in group || !k.straight || k.hor == hor || (if (hor) k.x1 else k.y1) != old) return@forEachIndexed
                val touch = c0 in s1(k)..s2(k) || group.any { g -> s1(k) <= s2(plan.walls[g]) && s2(k) >= s1(plan.walls[g]) }
                if (touch) { group += j; grew = true }
            }
        }
        fun onGroup(c: Int) = c == c0 || group.any { c in s1(plan.walls[it])..s2(plan.walls[it]) }
        val next = plan.walls.mapIndexed { j, k ->
            val moved = when {
                j == i -> if (hor) wall(k.x1, k.y1, new, k.y2, k.opens, k.t) else wall(k.x1, k.y1, k.x2, new, k.opens, k.t)
                j in group -> if (hor) wall(new, k.y1, new, k.y2, k.opens, k.t) else wall(k.x1, new, k.x2, new, k.opens, k.t)
                k.straight && k.hor == hor && onGroup(if (hor) k.y1 else k.x1) ->
                    if (hor) wall(m(k.x1), k.y1, m(k.x2), k.y2, k.opens, k.t) else wall(k.x1, m(k.y1), k.x2, m(k.y2), k.opens, k.t)
                !k.straight -> {
                    // gyşyk diwaryň süýşýän diwara degýän ujy hem bile süýşýär
                    fun end(x: Int, y: Int): Pair<Int, Int> {
                        val on = (if (hor) x else y) == old &&
                            (group + i).any { plan.walls[it].dist(x.toDouble(), y.toDouble()) <= TOL }
                        return if (!on) x to y else if (hor) new to y else x to new
                    }
                    val a = end(k.x1, k.y1)
                    val b = end(k.x2, k.y2)
                    wall(a.first, a.second, b.first, b.second, k.opens, k.t)
                }
                else -> k
            }
            if (moved == k) k else moved.refit() ?: return fail("Gapy/penjire sygmaýar")
        }
        if (next.indices.any { next[it] != plan.walls[it] && next[it].len <= 0 }) return fail("Birikýän diwar nola düşýär")
        // Öň döreden görünmeýän (uzynlygy 0) diwarlary hem arassalaýar
        return plan.copy(walls = next.filter { it.len > 0 }).fixOpens()?.relabel(plan) ?: fail("Gapy/penjire sygmaýar")
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onBack) { Text("‹") }
            Text(file.nameWithoutExtension + " ✎", Modifier.weight(1f).clickable { input = file.nameWithoutExtension; renaming = true }, maxLines = 1)
            TextButton({ input = plan.thick.toString(); thicking = true }) { Text("▮${plan.thick}") }
            TextButton({ redo.add(plan); set(undo.removeAt(undo.lastIndex)) }, enabled = undo.isNotEmpty()) { Text("↶") }
            TextButton({ undo.add(plan); set(redo.removeAt(redo.lastIndex)) }, enabled = redo.isNotEmpty()) { Text("↷") }
            TextButton({ export(ctx, plan, file.nameWithoutExtension, false) }) { Text("PNG") }
            TextButton({ export(ctx, plan, file.nameWithoutExtension, true) }) { Text("PDF") }
        }
        Canvas(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { fit(it.width, it.height) }.pointerInput(tool, file) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var multi = false
                var moved = false
                var last = down.position
                val held = if (tool == 4) hit(down.position, 24.dp.toPx()) else null
                val grab = held?.let { (i, j) -> along(plan.walls[i], world(down.position)) - plan.walls[i].opens[j].at } ?: 0
                // Gapy/penjire däl ýerden tutulsa, diwaryň özi süýşýär
                val dragged = if (tool == 4 && held == null) near(down.position, 24.dp.toPx()) else null
                while (true) {
                    val e = awaitPointerEvent()
                    val count = e.changes.count { it.pressed }
                    if (count == 0) break
                    if (count > 1) {
                        multi = true
                        draft = null
                        moving = null
                        val c = e.calculateCentroid()
                        val next = (scale * e.calculateZoom()).coerceIn(MIN_SCALE, MAX_SCALE)
                        off = c - (c - off) * (next / scale) + e.calculatePan()
                        scale = next
                    } else if (!multi) {
                        val p = e.changes.first { it.pressed }.position
                        if ((p - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                        if (moved && tool == 0) {
                            draft = drawn(down.position, p)
                        } else if (moved && held != null) {
                            val (i, j) = held
                            val w = plan.walls[i]
                            val want = (along(w, world(p)) - grab) / 5 * 5
                            w.fit(want, w.opens[j].w, j, plan.joints(w))?.let { at -> moving = edit(held) { it.copy(at = at) } }
                        } else if (moved && dragged != null) {
                            val w = plan.walls[dragged]
                            val delta = (p - down.position) / scale
                            val d = ((delta.y * w.ux - delta.x * w.uy) / 5).roundToInt() * 5.0
                            plan.moveWall(dragged, d)?.let { moving = it.relabel(plan) }
                        } else if (moved) off += p - last
                        last = p
                    }
                    e.changes.forEach { it.consume() }
                }
                val d = draft
                if (!multi && d != null && d.len >= 50) {
                    val np = plan.addWall(d)
                    if (np == null) toast("Bu ýerde diwar eýýäm bar")
                    else np.fixOpens()?.let { change(it.relabel(plan)) } ?: toast("Gapy/penjire bilen gabat gelýär")
                }
                else if (!multi && !moved) tap(down.position, 24.dp.toPx())
                moving?.let { if (!multi && it != plan) change(it) }
                draft = null
                moving = null
            }
        }) {
            var step = 50 * scale
            while (step < 16f) step *= 2 // kiçeldilende tor gür bolmaz ýaly
            var x = off.x.mod(step)
            while (x < size.width) { drawLine(Color(0xFFE3E8EF), Offset(x, 0f), Offset(x, size.height)); x += step }
            var y = off.y.mod(step)
            while (y < size.height) { drawLine(Color(0xFFE3E8EF), Offset(0f, y), Offset(size.width, y)); y += step }
            val shown = moving ?: draft?.let { plan.copy(walls = plan.walls + it) } ?: plan
            drawIntoCanvas { render(it.nativeCanvas, shown, scale, off.x, off.y) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Diwar", "Gapy", "Penjire", "Otag ady", "Düzet").forEachIndexed { i, t ->
                FilterChip(selected = tool == i, onClick = { tool = i }, label = { Text(t) })
            }
        }
    }

    opening?.let { at ->
        val q = plan.walls[at.first].opens[at.second]
        AlertDialog(onDismissRequest = { opening = null },
            title = { Text(if (q.door) "Gapy" else "Penjire") },
            text = { Column {
                OutlinedTextField(input, { input = it }, label = { Text("Ini (sm)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (q.door) {
                    TextButton({ change(edit(at) { it.copy(side = !it.side) }) }) { Text("Içine / daşyna açylsyn") }
                    TextButton({ change(edit(at) { it.copy(hinge = !it.hinge) }) }) { Text("Petläni beýleki tarapa geçir") }
                }
                TextButton({ opening = null; change(edit(at) { null }) }) { Text("Poz") }
            } },
            confirmButton = { TextButton({
                val range = if (q.door) 50..200 else 30..400
                val size = input.trim().toIntOrNull()
                if (size == null || size !in range) { toast("${range.first}-den ${range.last} sm-e çenli san giriziň"); return@TextButton }
                if (size != q.w) {
                    val w = plan.walls[at.first]
                    // merkezi öz ýerinde galar ýaly
                    val place = w.fit(q.at + (q.w - size) / 2, size, at.second, plan.joints(w))
                    if (place == null) { toast("Bu in diwara sygmaýar"); return@TextButton }
                    change(edit(at) { it.copy(at = place, w = size) })
                }
                opening = null
            }) { Text("Bolýar") } },
            dismissButton = { TextButton({ opening = null }) { Text("Ýap") } })
    }
    if (thicking) AlertDialog(onDismissRequest = { thicking = false },
        title = { Text("Ähli diwarlaryň galyňlygy (sm)") },
        text = { OutlinedTextField(input, { input = it }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) },
        confirmButton = { TextButton({
            val t = input.trim().toIntOrNull()
            if (t == null || t !in 5..50) toast("5-den 50 sm-e çenli san giriziň")
            else {
                if (t != plan.thick || plan.walls.any { it.t != null }) {
                    val np = plan.copy(thick = t, walls = plan.walls.map { it.copy(t = null) }).fixOpens()
                    if (np == null) { toast("Gapy/penjire sygmaýar"); return@TextButton }
                    change(np)
                }
                thicking = false
            }
        }) { Text("Bolýar") } })
    if (renaming) AlertDialog(onDismissRequest = { renaming = false },
        title = { Text("Planyň ady") },
        text = { OutlinedTextField(input, { input = it }, singleLine = true) },
        confirmButton = { TextButton({
            val name = input.trim()
            val to = File(file.parentFile, "$name.json")
            if (name == file.nameWithoutExtension) renaming = false
            else if (name.isEmpty() || '/' in name || to.exists() || !file.renameTo(to)) toast("Bu ady ulanyp bolmaýar")
            else { renaming = false; onRename(to) }
        }) { Text("Bolýar") } })
    picked?.let { i ->
        AlertDialog(onDismissRequest = { picked = null },
            title = { Text("Diwar") },
            text = { Column {
                OutlinedTextField(input, { input = it }, label = { Text("Uzynlygy (m)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(thickInput, { thickInput = it }, label = { Text("Galyňlygy (sm)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            } },
            confirmButton = { TextButton({
                val cm = input.replace(',', '.').toFloatOrNull()?.times(100)?.roundToInt()
                val t = thickInput.trim().toIntOrNull()
                if (cm == null || cm !in 10..10000) { toast("Uzynlyk 0,1-den 100 m-e çenli bolmaly"); return@TextButton }
                if (t == null || t !in 5..50) { toast("Galyňlyk 5-den 50 sm-e çenli bolmaly"); return@TextButton }
                val w = plan.walls[i]
                var np = plan
                if (t != plan.th(w)) np = np.copy(walls = np.walls.mapIndexed { n, k -> if (n == i) k.copy(t = t) else k })
                    .fixOpens() ?: run { toast("Gapy/penjire sygmaýar"); return@TextButton }
                if (cm != w.len) np = resize(np, i, cm) ?: return@TextButton
                if (np != plan) change(np)
                picked = null
            }) { Text("Bolýar") } },
            dismissButton = { TextButton({ change(plan.copy(walls = plan.walls.filterIndexed { n, _ -> n != i })); picked = null }) { Text("Diwary poz") } })
    }
    naming?.let { p ->
        AlertDialog(onDismissRequest = { naming = null },
            title = { Text("Otagyň ady") },
            text = { OutlinedTextField(input, { input = it }, singleLine = true) },
            confirmButton = { TextButton({
                val room = plan.rooms().firstOrNull { it.has(p.x, p.y) }
                val rest = plan.labels.filterNot { room?.has(it.x.toFloat(), it.y.toFloat()) == true }
                change(plan.copy(labels = rest + Label(p.x.toInt(), p.y.toInt(), input.trim())))
                naming = null
            }) { Text("Bolýar") } })
    }
}
