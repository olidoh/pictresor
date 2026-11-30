package de.olidoh.pictresor.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * Wandelt eine PDF-Datei in Seitenbilder (JPEG) um. Jede PDF-Seite wird im Tresor ein eigenes Bild,
 * so funktionieren Anzeige, Verschlüsselung und Synchronisierung wie bei Fotos.
 */
object PdfImport {
    private const val MAX_PAGES = 40
    private const val TARGET_PX = 2000

    fun render(context: Context, uri: Uri): List<ByteArray> {
        // PdfRenderer braucht eine Datei mit wahlfreiem Zugriff: kurz in den App-Cache kopieren, danach löschen.
        val dir = File(context.cacheDir, "capture").apply { mkdirs() }
        val tmp = File(dir, "import.pdf")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { input.copyTo(it) }
            } ?: throw IOException("PDF konnte nicht geöffnet werden")

            val pfd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(pfd)
            } catch (e: SecurityException) {
                pfd.close()
                throw IOException("Die PDF ist kennwortgeschützt und kann nicht eingelesen werden.")
            } catch (e: IOException) {
                pfd.close()
                throw IOException("Die Datei ist keine lesbare PDF.")
            }
            return renderer.use { r ->
                if (r.pageCount == 0) throw IOException("Die PDF enthält keine Seiten.")
                if (r.pageCount > MAX_PAGES) {
                    throw IOException("Die PDF hat ${r.pageCount} Seiten – höchstens $MAX_PAGES sind möglich.")
                }
                (0 until r.pageCount).map { i ->
                    r.openPage(i).use { page ->
                        // Längste Seite auf etwa 2000 Pixel, damit Text gut lesbar bleibt
                        val scale = TARGET_PX.toFloat() / maxOf(page.width, page.height)
                        val w = (page.width * scale).toInt().coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
                        bmp.recycle()
                        out.toByteArray()
                    }
                }
            }
        } finally {
            tmp.delete()
        }
    }
}
