package jp.showyou.nfcapdutool

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import java.io.InputStream

/** Android PNG adapter. Stream ownership remains with the caller. */
object LocalPngLoader {
    fun load(input: InputStream): DemoImage.Raster {
        val bytes = LocalImagePixels.readPngBytes(input)
        LocalImagePixels.validatePngBytes(bytes)
        return DemoImage.Raster(decode(bytes, false).colorIds)
    }

    fun loadEditable(input: InputStream): ImageTransform.Source = try {
        val bytes = LocalImagePixels.readPngBytes(input, LocalImagePixels.MAX_EDIT_ENCODED_BYTES)
        LocalImagePixels.validatePngBytes(bytes, allowResize = true)
        decode(bytes, true)
    } catch (_: OutOfMemoryError) {
        throw LocalImagePixels.Rejected(LocalImagePixels.Reason.MEMORY)
    }

    /** Arbitrary-color PNG import does NOT quantize. Explicit editor choice controls reduction. */
    fun loadOriginal(input: InputStream): OriginalImage = try {
        val bytes = LocalImagePixels.readPngBytes(input, LocalImagePixels.MAX_EDIT_ENCODED_BYTES)
        LocalImagePixels.validatePngBytes(bytes, allowResize = true)
        decodeOriginal(bytes, true)
    } catch (_: OutOfMemoryError) {
        throw LocalImagePixels.Rejected(LocalImagePixels.Reason.MEMORY)
    }

    private fun decode(bytes: ByteArray, editable: Boolean): ImageTransform.Source {
        val original = decodeOriginal(bytes, editable)
        return LocalImagePixels.fromEditableArgb(original.width, original.height, original.argb)
    }

    private fun decodeOriginal(bytes: ByteArray, editable: Boolean): OriginalImage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; inScaled = false }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w !in 1..ImageTransform.MAX_SIDE || h !in 1..ImageTransform.MAX_SIDE ||
            w.toLong() * h > ImageTransform.MAX_PIXELS.toLong())
            throw LocalImagePixels.Rejected(LocalImagePixels.Reason.EDIT_SIZE)
        if (!editable && (w != DemoImage.WIDTH || h != DemoImage.HEIGHT))
            throw LocalImagePixels.Rejected(LocalImagePixels.Reason.SIZE)
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
            inPremultiplied = false
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw LocalImagePixels.Rejected(LocalImagePixels.Reason.PNG)
        return try {
            if (bitmap.width != w || bitmap.height != h)
                throw LocalImagePixels.Rejected(LocalImagePixels.Reason.EDIT_SIZE)
            val argb = IntArray(w * h)
            bitmap.getPixels(argb, 0, w, 0, 0, w, h)
            OriginalImage(w, h, argb)
        } finally { bitmap.recycle() }
    }
}
