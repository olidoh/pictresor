package de.olidoh.pictresor.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import org.jetbrains.skia.Image
import java.awt.Color
import java.awt.RenderingHints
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
        else listOf(toJpeg(ImageIO.read(file) ?: throw IOException("„${file.name}“ ist kein unterstütztes Bild")))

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
