package oy.plan

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.provider.MediaStore

// Ekran we eksport üçin bir çyzgy funksiýasy
fun render(c: Canvas, p: Plan, s: Float, ox: Float, oy: Float) {
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 24f; textAlign = Paint.Align.CENTER; color = Color.DKGRAY }
    fun pen(color: Int, w: Float) = line.also { it.color = color; it.strokeWidth = w }
    c.save()
    c.translate(ox, oy)
    c.scale(s, s)
    p.walls.forEach { w ->
        val t = p.th(w).toFloat()
        c.save()
        c.translate(w.x1.toFloat(), w.y1.toFloat())
        c.rotate(Math.toDegrees(kotlin.math.atan2(w.uy, w.ux)).toFloat())
        val len = w.len.toFloat()
        if (w.straight) c.drawLine(-p.cap(w, w.x1, w.y1), 0f, len + p.cap(w, w.x2, w.y2), 0f, pen(Color.BLACK, t))
        else {
            c.drawLine(0f, 0f, len, 0f, pen(Color.BLACK, t))
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
            c.drawCircle(0f, 0f, t / 2, dot)
            c.drawCircle(len, 0f, t / 2, dot)
        }
        w.opens.filter { it.w <= w.len }.forEach {
            val a = it.at.coerceIn(0, w.len - it.w).toFloat()
            val b = a + it.w
            c.drawLine(a, 0f, b, 0f, pen(Color.WHITE, t + 2f))
            if (it.door) {
                val mid = (a + b) / 2
                c.save()
                c.scale(if (it.hinge) -1f else 1f, if (it.side) -1f else 1f, mid, 0f)
                c.drawLine(a, 0f, a, it.w.toFloat(), pen(Color.rgb(150, 80, 30), 5f))
                c.drawArc(a - it.w, -it.w.toFloat(), b, it.w.toFloat(), 0f, 90f, false, pen(Color.GRAY, 2f))
                c.restore()
            } else listOf(-t * 0.43f, 0f, t * 0.43f).forEach { y -> c.drawLine(a, y, b, y, pen(Color.rgb(20, 110, 200), 3f)) }
        }
        c.drawText("%.2f m".format(len / 100), len / 2, -(t / 2 + 9f), text)
        c.restore()
    }
    p.rooms().forEach { r ->
        val name = p.labels.lastOrNull { r.has(it.x.toFloat(), it.y.toFloat()) }?.name
        if (name != null) c.drawText(name, r.cx, r.cy - 16f, text)
        c.drawText("%.1f m²".format(r.area), r.cx, r.cy + 16f, text)
    }
    c.restore()
}

// Planyň töweregindäki boşluk: iň uly gapy hem sygmaly
fun Plan.margin() = maxOf(100, (walls.flatMap { it.opens }.filter { it.door }.maxOfOrNull { it.w } ?: 0) + 20).toFloat()

// PNG -> Suratlar, PDF -> Download, soň paýlaşmak
fun export(ctx: Context, p: Plan, name: String, pdf: Boolean) {
    if (p.walls.isEmpty()) return
    val m = p.margin()
    val left = p.walls.minOf { it.x1 } - m
    val top = p.walls.minOf { minOf(it.y1, it.y2) } - m
    val wide = p.walls.maxOf { it.x2 } + m - left
    val high = p.walls.maxOf { maxOf(it.y1, it.y2) } + m - top
    val type = if (pdf) "application/pdf" else "image/png"
    val base = if (pdf) MediaStore.Downloads.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name + if (pdf) ".pdf" else ".png")
        put(MediaStore.MediaColumns.MIME_TYPE, type)
    }
    val uri = ctx.contentResolver.insert(base, values) ?: return
    ctx.contentResolver.openOutputStream(uri)?.use { out ->
        if (pdf) {
            val doc = PdfDocument()
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
            val s = minOf(555f / wide, 802f / high)
            render(page.canvas, p, s, 20f - left * s, 20f - top * s)
            doc.finishPage(page)
            doc.writeTo(out)
            doc.close()
        } else {
            val s = minOf(2000f / wide, 2000f / high)
            val bmp = Bitmap.createBitmap((wide * s).toInt().coerceAtLeast(1), (high * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(Color.WHITE)
            render(c, p, s, -left * s, -top * s)
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, "Paýlaşmak"))
}
