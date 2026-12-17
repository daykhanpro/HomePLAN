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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.abs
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
                        if (f == null) Home { open = it } else Editor(f) { open = null }
                    }
                }
            }
        }
    }
}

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
fun Editor(file: File, onBack: () -> Unit) {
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
    BackHandler { onBack() }

    fun set(p: Plan) { plan = p; file.writeText(p.toJson()) }
    fun change(p: Plan) { undo.add(plan); redo.clear(); set(p) }
    fun world(o: Offset) = (o - off) / scale
    fun snap(v: Float, known: List<Int>) =
        known.minByOrNull { abs(it - v) }?.takeIf { abs(it - v) < 30 } ?: ((v / 50).roundToInt() * 50)
    fun point(o: Offset) = world(o).let { w ->
        snap(w.x, plan.walls.flatMap { listOf(it.x1, it.x2) }) to snap(w.y, plan.walls.flatMap { listOf(it.y1, it.y2) })
    }
    fun tap(o: Offset, reach: Float) {
        val p = world(o)
        fun dist(w: Wall) = (p - Offset(p.x.coerceIn(w.x1.toFloat(), w.x2.toFloat()), p.y.coerceIn(w.y1.toFloat(), w.y2.toFloat()))).getDistance()
        if (tool == 3) {
            if (plan.rooms().any { it.has(p.x, p.y) }) { input = ""; naming = p }
            return
        }
        val i = plan.walls.indices.minByOrNull { dist(plan.walls[it]) } ?: return
        val w = plan.walls[i]
        if (dist(w) > reach / scale) return
        if (tool == 4) {
            input = "%.2f".format(w.len / 100f); picked = i
        } else if (tool != 0) {
            val new = Open(0, tool == 1)
            if (w.len < new.w) return
            val at = ((if (w.hor) p.x - w.x1 else p.y - w.y1).toInt() - new.w / 2).coerceIn(0, w.len - new.w)
            change(plan.copy(walls = plan.walls.toMutableList().also { it[i] = w.copy(opens = w.opens + new.copy(at = at)) }))
        }
    }
    // Uzynlyk üýtgände birikýän diwarlar hem süýşýär
    fun resize(i: Int, len: Int) {
        val w = plan.walls[i]
        val old = if (w.hor) w.x2 else w.y2
        val new = old + len - w.len
        fun m(v: Int) = if (v == old) new else v
        change(plan.copy(walls = plan.walls.map {
            if (w.hor) wall(m(it.x1), it.y1, m(it.x2), it.y2, it.opens)
            else wall(it.x1, m(it.y1), it.x2, m(it.y2), it.opens)
        }))
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onBack) { Text("‹") }
            Text(file.nameWithoutExtension, Modifier.weight(1f), maxLines = 1)
            TextButton({ redo.add(plan); set(undo.removeAt(undo.lastIndex)) }, enabled = undo.isNotEmpty()) { Text("↶") }
            TextButton({ undo.add(plan); set(redo.removeAt(redo.lastIndex)) }, enabled = redo.isNotEmpty()) { Text("↷") }
            TextButton({ export(ctx, plan, file.nameWithoutExtension, false) }) { Text("PNG") }
            TextButton({ export(ctx, plan, file.nameWithoutExtension, true) }) { Text("PDF") }
        }
        Canvas(Modifier.weight(1f).fillMaxWidth().clipToBounds().pointerInput(tool) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var multi = false
                var moved = false
                var last = down.position
                while (true) {
                    val e = awaitPointerEvent()
                    val count = e.changes.count { it.pressed }
                    if (count == 0) break
                    if (count > 1) {
                        multi = true
                        draft = null
                        val c = e.calculateCentroid()
                        val next = (scale * e.calculateZoom()).coerceIn(0.15f, 3f)
                        off = c - (c - off) * (next / scale) + e.calculatePan()
                        scale = next
                    } else if (!multi) {
                        val p = e.changes.first { it.pressed }.position
                        if ((p - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                        if (moved && tool == 0) {
                            val a = point(down.position)
                            val b = point(p)
                            val d = p - down.position
                            draft = if (abs(d.x) > abs(d.y)) wall(a.first, a.second, b.first, a.second)
                                else wall(a.first, a.second, a.first, b.second)
                        } else if (moved) off += p - last
                        last = p
                    }
                    e.changes.forEach { it.consume() }
                }
                val d = draft
                if (!multi && d != null && d.len >= 50) change(plan.copy(walls = plan.walls + d))
                else if (!multi && !moved) tap(down.position, 24.dp.toPx())
                draft = null
            }
        }) {
            val step = 50 * scale
            var x = off.x.mod(step)
            while (x < size.width) { drawLine(Color(0xFFE3E8EF), Offset(x, 0f), Offset(x, size.height)); x += step }
            var y = off.y.mod(step)
            while (y < size.height) { drawLine(Color(0xFFE3E8EF), Offset(0f, y), Offset(size.width, y)); y += step }
            val shown = draft?.let { plan.copy(walls = plan.walls + it) } ?: plan
            drawIntoCanvas { render(it.nativeCanvas, shown, scale, off.x, off.y) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Diwar", "Gapy", "Penjire", "Otag ady", "Düzet").forEachIndexed { i, t ->
                FilterChip(selected = tool == i, onClick = { tool = i }, label = { Text(t) })
            }
        }
    }

    picked?.let { i ->
        AlertDialog(onDismissRequest = { picked = null },
            title = { Text("Diwaryň uzynlygy (m)") },
            text = { OutlinedTextField(input, { input = it }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) },
            confirmButton = { TextButton({
                val cm = input.replace(',', '.').toFloatOrNull()?.times(100)?.roundToInt()
                if (cm != null && cm in 10..10000) resize(i, cm)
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
