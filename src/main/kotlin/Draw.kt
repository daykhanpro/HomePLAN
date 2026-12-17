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
        c.save()
        c.translate(w.x1.toFloat(), w.y1.toFloat())
        if (!w.hor) c.rotate(90f)
        val len = w.len.toFloat()
        c.drawLine(-7f, 0f, len + 7f, 0f, pen(Color.BLACK, 14f))
        w.opens.filter { it.w <= w.len }.forEach {
            val a = it.at.coerceIn(0, w.len - it.w).toFloat()
            val b = a + it.w
            c.drawLine(a, 0f, b, 0f, pen(Color.WHITE, 16f))
            if (it.door) {
                c.drawLine(a, 0f, a, it.w.toFloat(), pen(Color.rgb(150, 80, 30), 5f))
                c.drawArc(a - it.w, -it.w.toFloat(), b, it.w.toFloat(), 0f, 90f, false, pen(Color.GRAY, 2f))
            } else listOf(-6f, 0f, 6f).forEach { y -> c.drawLine(a, y, b, y, pen(Color.rgb(20, 110, 200), 3f)) }
        }
        c.drawText("%.2f m".format(len / 100), len / 2, -16f, text)
        c.restore()
    }
    p.rooms().forEach { r ->
        val name = p.labels.lastOrNull { r.has(it.x.toFloat(), it.y.toFloat()) }?.name
        if (name != null) c.drawText(name, r.cx, r.cy - 16f, text)
        c.drawText("%.1f m²".format(r.area), r.cx, r.cy + 16f, text)
    }
    c.restore()
}

// PNG -> Suratlar, PDF -> Download, soň paýlaşmak
fun export(ctx: Context, p: Plan, name: String, pdf: Boolean) {
    if (p.walls.isEmpty()) return
    val m = 100f
    val left = p.walls.minOf { it.x1 } - m
    val top = p.walls.minOf { it.y1 } - m
    val wide = p.walls.maxOf { it.x2 } + m - left
    val high = p.walls.maxOf { it.y2 } + m - top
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
