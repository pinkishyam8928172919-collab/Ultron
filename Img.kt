package com.ultron.assistant

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import kotlin.math.max

object Img {
    fun toJpeg(b: Bitmap, maxSide: Int = 1024, quality: Int = 70): ByteArray {
        val s = maxSide.toFloat() / max(b.width, b.height)
        val bmp = if (s < 1f) Bitmap.createScaledBitmap(b, (b.width * s).toInt(), (b.height * s).toInt(), true) else b
        val o = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, o)
        return o.toByteArray()
    }
}
