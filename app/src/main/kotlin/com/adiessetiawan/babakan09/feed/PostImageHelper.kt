package com.adiessetiawan.babakan09.feed

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import kotlin.math.max

object PostImageHelper {
    private const val MAX_REQ_DIM = 2048

    fun decodeSampledWithExif(path: String, reqW: Int, reqH: Int): Bitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists()) return null

        val safeReqW = reqW.coerceIn(1, MAX_REQ_DIM)
        val safeReqH = reqH.coerceIn(1, MAX_REQ_DIM)

        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

        var sample = 1
        while ((opts.outWidth / sample) > safeReqW || (opts.outHeight / sample) > safeReqH) {
            sample *= 2
        }

        val decoded = BitmapFactory.decodeFile(
            path,
            BitmapFactory.Options().apply { inSampleSize = max(1, sample) }
        ) ?: return null

        val degrees = readExifDegrees(path)

        if (degrees == 0f) return decoded
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = runCatching {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        }.getOrNull()
        if (rotated != null && rotated != decoded) {
            decoded.recycle()
            return rotated
        }
        return decoded
    }
    private fun readExifDegrees(path: String): Float =
        runCatching {
            when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
}
