package com.matazonic.tv

import android.content.Context
import android.graphics.Bitmap
import coil.request.ImageRequest
import coil.size.Size
import coil.transform.Transformation

/**
 * Soft, smooth blur done by Matazonic itself, so it looks the same on every device
 * (older Fire OS / Android versions can't blur on screen and would show blocky pixels).
 */
class BlurTransformation(private val radius: Int = 14, private val work: Int = 180) : Transformation {
    override val cacheKey: String = "matazonic-blur-$radius-$work"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val scale = work.toFloat() / maxOf(input.width, input.height)
        val w = (input.width * scale).toInt().coerceAtLeast(8)
        val h = (input.height * scale).toInt().coerceAtLeast(8)
        val small = Bitmap.createScaledBitmap(input.copy(Bitmap.Config.ARGB_8888, false), w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        // Three box-blur passes each way look like a smooth Gaussian blur.
        repeat(3) {
            boxBlur(px, w, h, radius, horizontal = true)
            boxBlur(px, w, h, radius, horizontal = false)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val len = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val line = IntArray(len)
        val div = 2 * r + 1
        for (l in 0 until lines) {
            for (i in 0 until len) line[i] = px[if (horizontal) l * w + i else i * w + l]
            var sr = 0; var sg = 0; var sb = 0
            for (k in -r..r) {
                val c = line[k.coerceIn(0, len - 1)]
                sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF
            }
            for (i in 0 until len) {
                px[if (horizontal) l * w + i else i * w + l] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val add = line[(i + r + 1).coerceAtMost(len - 1)]
                val sub = line[(i - r).coerceAtLeast(0)]
                sr += ((add shr 16) and 0xFF) - ((sub shr 16) and 0xFF)
                sg += ((add shr 8) and 0xFF) - ((sub shr 8) and 0xFF)
                sb += (add and 0xFF) - (sub and 0xFF)
            }
        }
    }
}

/** Image request for a blurred backdrop of an album cover. */
fun blurredArt(context: Context, url: String?): ImageRequest =
    ImageRequest.Builder(context)
        .data(url?.replace(Regex("size=\\d+"), "size=300"))
        .size(300)
        .allowHardware(false)
        .transformations(BlurTransformation())
        .crossfade(true)
        .build()
