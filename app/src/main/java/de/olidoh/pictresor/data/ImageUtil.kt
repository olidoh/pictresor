package de.olidoh.pictresor.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

object ImageUtil {
    /**
     * Dreht das Bild richtig herum, verkleinert es auf höchstens [maxDim] Pixel und speichert es neu als JPEG.
     * Dabei fallen alle Metadaten (z. B. GPS-Position) weg.
     *
     * [deviceOrientation] ist die Haltung des Handys bei der Aufnahme (0 = hochkant, 90/270 = quer,
     * 180 = kopfüber) oder null, wenn unbekannt. Manche Kamera-Apps liefern ein Querformat-Bild ohne
     * EXIF-Ausrichtung, obwohl das Handy hochkant gehalten wurde; dann wird anhand der Haltung gedreht.
     */
    fun normalize(bytes: ByteArray, maxDim: Int = 2400, deviceOrientation: Int? = null): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) throw IOException("Bild konnte nicht gelesen werden")
        val bmp = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxDim) },
        ) ?: throw IOException("Bild konnte nicht gelesen werden")

        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val hasExifOrientation = orientation != ExifInterface.ORIENTATION_NORMAL &&
            orientation != ExifInterface.ORIENTATION_UNDEFINED
        val fallbackRotation = if (!hasExifOrientation && bmp.width > bmp.height) {
            when (deviceOrientation) {
                0 -> 90f
                180 -> 270f
                else -> 0f
            }
        } else 0f

        val m = Matrix()
        val scale = min(1f, maxDim.toFloat() / max(bmp.width, bmp.height))
        m.postScale(scale, scale)
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
        }
        if (fallbackRotation != 0f) m.postRotate(fallbackRotation)
        return toJpeg(Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true))
    }

    /** Dreht ein gespeichertes JPEG um [degrees] Grad im Uhrzeigersinn. */
    fun rotate(bytes: ByteArray, degrees: Int): ByteArray {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException("Bild konnte nicht gelesen werden")
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return toJpeg(Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true))
    }

    /** Rundet eine Gradzahl des Lagesensors auf 0, 90, 180 oder 270; null = Handy liegt flach/unbekannt. */
    fun snapOrientation(degrees: Int): Int? =
        if (degrees < 0) null else ((degrees + 45) / 90 % 4) * 90

    private fun toJpeg(bmp: Bitmap): ByteArray =
        ByteArrayOutputStream().use { s ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, s)
            s.toByteArray()
        }

    /** Dekodiert ein JPEG, für Vorschaubilder verkleinert auf ungefähr [maxPx]. */
    fun decode(bytes: ByteArray, maxPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxPx) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun sampleSize(w: Int, h: Int, target: Int): Int {
        var s = 1
        while (max(w, h) / (s * 2) >= target) s *= 2
        return s
    }
}
