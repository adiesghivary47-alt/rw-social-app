package com.adiessetiawan.babakan09.feed

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.io.File
import kotlin.math.max

object PostImageHelper {
    private const val MAX_REQ_DIM = 2048

    private val cache: LruCache<String, Bitmap> by lazy {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheKb = (maxKb / 8).coerceIn(4096, 16384)
        object : LruCache<String, Bitmap>(cacheKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
        }
    }

    fun decodeSampledWithExif(path: String, reqW: Int, reqH: Int): Bitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists()) return null

        val safeReqW = reqW.coerceIn(1, MAX_REQ_DIM)
        val safeReqH = reqH.coerceIn(1, MAX_REQ_DIM)
        val cacheKey = "${path}:${file.lastModified()}:${safeReqW}x${safeReqH}"
        cache.get(cacheKey)?.let { if (!it.isRecycled) return it }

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
        val finalBmp = if (degrees == 0f) {
            decoded
        } else {
            val matrix = Matrix().apply { postRotate(degrees) }
            val rotated = runCatching {
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            }.getOrNull()
            if (rotated != null && rotated != decoded) {
                decoded.recycle()
                rotated
            } else {
                decoded
            }
        }
        cache.put(cacheKey, finalBmp)
        return finalBmp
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

    private val ioExecutor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun loadUrlAsync(url: String, cacheDir: File, onLoaded: (Bitmap?) -> Unit) {
        if (!url.startsWith("http", ignoreCase = true)) {
            onLoaded(null)
            return
        }
        val cachedFile = File(cacheDir, "post_img_${url.hashCode().toUInt()}.jpg")
        if (cachedFile.exists() && cachedFile.length() > 0L) {
            ioExecutor.execute {
                val bmp = decodeSampledWithExif(cachedFile.absolutePath, 1080, 1080)
                mainHandler.post { onLoaded(bmp) }
            }
            return
        }
        ioExecutor.execute {
            val bmp = runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 10000
                    instanceFollowRedirects = true
                }
                conn.inputStream.use { input ->
                    FileOutputStream(cachedFile).use { out -> input.copyTo(out) }
                }
                conn.disconnect()
                decodeSampledWithExif(cachedFile.absolutePath, 1080, 1080)
            }.getOrNull()
            mainHandler.post { onLoaded(bmp) }
        }
    }
}
