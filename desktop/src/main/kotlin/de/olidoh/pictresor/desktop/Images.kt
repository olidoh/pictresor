package de.olidoh.pictresor.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import org.jetbrains.skia.Image
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object Images {
    private const val MAX_DIM = 2400
    private const val MAX_PDF_PAGES = 30

    /** Liest ein Bild oder alle Seiten einer PDF-Datei und liefert je Seite ein JPEG ohne Metadaten. */
    fun importFile(file: File): List<ByteArray> =
        if (file.extension.equals("pdf", ignoreCase = true)) renderPdf(file)
        else {
            val img = ImageIO.read(file) ?: throw IOException("„${file.name}“ ist kein unterstütztes Bild")
            val orientation = runCatching { exifOrientation(file.readBytes()) }.getOrDefault(1)
            listOf(toJpeg(orient(img, orientation)))
        }

    /** Dreht ein gespeichertes JPEG um [degrees] (90, 180, 270) Grad im Uhrzeigersinn. */
    fun rotate(jpeg: ByteArray, degrees: Int): ByteArray {
        val img = ImageIO.read(jpeg.inputStream()) ?: throw IOException("Bild konnte nicht gelesen werden")
        val orientation = when (degrees) { 90 -> 6; 180 -> 3; 270 -> 8; else -> 1 }
        return toJpeg(orient(img, orientation))
    }

    /** Wendet eine EXIF-Ausrichtung (1–8) auf das Bild an, sodass es richtig herum steht. */
    private fun orient(src: BufferedImage, orientation: Int): BufferedImage {
        if (orientation !in 2..8) return src
        val w = src.width
        val h = src.height
        val swap = orientation >= 5
        val out = BufferedImage(if (swap) h else w, if (swap) w else h, BufferedImage.TYPE_INT_RGB)
        val fw = w.toDouble()
        val fh = h.toDouble()
        // AffineTransform(m00, m10, m01, m11, m02, m12): x' = m00·x + m01·y + m02, y' = m10·x + m11·y + m12
        val t = when (orientation) {
            2 -> AffineTransform(-1.0, 0.0, 0.0, 1.0, fw, 0.0) // spiegeln
            3 -> AffineTransform(-1.0, 0.0, 0.0, -1.0, fw, fh) // 180°
            4 -> AffineTransform(1.0, 0.0, 0.0, -1.0, 0.0, fh) // senkrecht spiegeln
            5 -> AffineTransform(0.0, 1.0, 1.0, 0.0, 0.0, 0.0) // an der Diagonale spiegeln
            6 -> AffineTransform(0.0, 1.0, -1.0, 0.0, fh, 0.0) // 90° im Uhrzeigersinn
            7 -> AffineTransform(0.0, -1.0, -1.0, 0.0, fh, fw) // an der Gegendiagonale spiegeln
            else -> AffineTransform(0.0, -1.0, 1.0, 0.0, 0.0, fw) // 8: 90° gegen den Uhrzeigersinn
        }
        out.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            color = Color.WHITE
            fillRect(0, 0, out.width, out.height)
            drawImage(src, t, null)
            dispose()
        }
        return out
    }

    /** Liest die EXIF-Ausrichtung (Tag 0x0112) aus einem JPEG; 1 = normal oder nicht vorhanden. */
    internal fun exifOrientation(b: ByteArray): Int {
        fun u16(i: Int, le: Boolean) =
            if (le) (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8)
            else ((b[i].toInt() and 0xff) shl 8) or (b[i + 1].toInt() and 0xff)
        fun u32(i: Int, le: Boolean) =
            if (le) u16(i, true) or (u16(i + 2, true) shl 16) else (u16(i, false) shl 16) or u16(i + 2, false)
        if (b.size < 4 || u16(0, false) != 0xFFD8) return 1
        var p = 2
        while (p + 4 <= b.size) {
            if (b[p].toInt() and 0xff != 0xFF) return 1
            val marker = b[p + 1].toInt() and 0xff
            if (marker == 0xDA || marker == 0xD9) return 1
            val len = u16(p + 2, false)
            if (marker == 0xE1 && p + 10 <= b.size && String(b, p + 4, 4, Charsets.US_ASCII) == "Exif") {
                val tiff = p + 10
                val le = b[tiff].toInt() == 'I'.code
                val ifd = tiff + u32(tiff + 4, le)
                val count = u16(ifd, le)
                for (k in 0 until count) {
                    val e = ifd + 2 + k * 12
                    if (u16(e, le) == 0x0112) return u16(e + 8, le)
                }
                return 1
            }
            p += 2 + len
        }
        return 1
    }

    private fun renderPdf(file: File): List<ByteArray> = Loader.loadPDF(file).use { doc ->
        if (doc.numberOfPages > MAX_PDF_PAGES) throw IOException("Die PDF hat mehr als $MAX_PDF_PAGES Seiten.")
        val renderer = PDFRenderer(doc)
        (0 until doc.numberOfPages).map { toJpeg(renderer.renderImageWithDPI(it, 200f, ImageType.RGB)) }
    }

    /** Verkleinert auf höchstens 2400 Pixel und speichert neu als JPEG; dabei fallen alle Metadaten weg. */
    private fun toJpeg(src: BufferedImage): ByteArray {
        val scale = min(1.0, MAX_DIM.toDouble() / max(src.width, src.height))
        val w = (src.width * scale).roundToInt().coerceAtLeast(1)
        val h = (src.height * scale).roundToInt().coerceAtLeast(1)
        val rgb = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            color = Color.WHITE
            fillRect(0, 0, w, h)
            drawImage(src, 0, 0, w, h, null)
            dispose()
        }
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val out = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(out).use { ios ->
            writer.output = ios
            val param = writer.defaultWriteParam.apply {
                compressionMode = ImageWriteParam.MODE_EXPLICIT
                compressionQuality = 0.9f
            }
            writer.write(null, IIOImage(rgb, null, null), param)
            writer.dispose()
        }
        return out.toByteArray()
    }

    fun decode(jpeg: ByteArray): ImageBitmap = Image.makeFromEncoded(jpeg).toComposeImageBitmap()
}
