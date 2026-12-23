package com.gamerack.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException

object CoverManager {

    private const val COVERS_DIR_NAME = "covers"
    private const val TARGET_WIDTH = 540
    private const val TARGET_HEIGHT = 810
    private const val JPEG_QUALITY = 90
    private const val TARGET_BG_WIDTH = 720
    private const val TARGET_BG_HEIGHT = 1280
    private const val BG_JPEG_QUALITY = 85
    private const val BG_MAX_SIDE = 1440
    private const val BG_QUALITY = 90
    private const val MAX_IMAGE_BYTES = 60L * 1024L * 1024L
    const val BACKGROUND_FILE_PREFIX = "bg_"
    const val WALLPAPER_FILE_PREFIX = "wp_"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val missingPaths = mutableSetOf<String>()

    private val cacheSizeBytes: Int = minOf(
        Runtime.getRuntime().maxMemory() / 8L,
        32L * 1024L * 1024L
    ).coerceAtLeast(4L * 1024L * 1024L).toInt()

    private val cache = object : LruCache<String, Bitmap>(cacheSizeBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun getCachedBitmap(coverPath: String): Bitmap? {
        if (coverPath.isBlank()) return null
        return cache.get(coverPath)
    }

    fun loadBitmapAsync(
        context: Context,
        coverPath: String,
        executor: ExecutorService,
        onLoaded: (Bitmap?) -> Unit
    ) {
        if (coverPath.isBlank()) {
            onLoaded(null)
            return
        }

        cache.get(coverPath)?.let {
            onLoaded(it)
            return
        }

        val knownMissing = synchronized(missingPaths) { coverPath in missingPaths }
        if (knownMissing) {
            onLoaded(null)
            return
        }

        val appContext = context.applicationContext
        try {
            executor.execute {
                val cachedNow = cache.get(coverPath)
                if (cachedNow != null) {
                    mainHandler.post { onLoaded(cachedNow) }
                    return@execute
                }

                val file = resolveFile(appContext, coverPath)
                if (file == null || !file.isFile) {
                    synchronized(missingPaths) { missingPaths.add(coverPath) }
                    mainHandler.post { onLoaded(null) }
                    return@execute
                }

                val decoded = decodeForCache(file)
                if (decoded != null) {
                    cache.put(coverPath, decoded)
                } else {
                    synchronized(missingPaths) { missingPaths.add(coverPath) }
                }
                mainHandler.post { onLoaded(decoded) }
            }
        } catch (_: RejectedExecutionException) {
            // Activity shutting down
        }
    }

    fun saveCover(
        context: Context,
        sourceUri: Uri,
        gameId: String,
        previousPath: String
    ): String? {
        return saveImageResized(
            context = context,
            sourceUri = sourceUri,
            filePrefix = "",
            gameId = gameId,
            targetWidth = TARGET_WIDTH,
            targetHeight = TARGET_HEIGHT,
            quality = JPEG_QUALITY,
            previousPath = previousPath,
            cropToFit = true
        )
    }

    fun saveBackgroundImage(
        context: Context,
        sourceUri: Uri,
        gameId: String,
        previousPath: String
    ): String? {
        return saveImageResized(
            context = context,
            sourceUri = sourceUri,
            filePrefix = BACKGROUND_FILE_PREFIX,
            gameId = gameId,
            targetWidth = BG_MAX_SIDE,
            targetHeight = BG_MAX_SIDE,
            quality = BG_QUALITY,
            previousPath = previousPath,
            cropToFit = false
        )
    }

    fun saveWallpaperImage(
        context: Context,
        sourceUri: Uri,
        previousPath: String
    ): String? {
        return saveImageResized(
            context = context,
            sourceUri = sourceUri,
            filePrefix = WALLPAPER_FILE_PREFIX,
            gameId = "library_wallpaper",
            targetWidth = BG_MAX_SIDE,
            targetHeight = BG_MAX_SIDE,
            quality = BG_QUALITY,
            previousPath = previousPath,
            cropToFit = false
        )
    }

    /**
     * Reads the picked image into memory with a single stream open.
     *
     * Some gallery providers (Google Photos, cloud-backed and OEM gallery
     * apps) fail or return broken streams when opened more than once, so the
     * old decode-from-stream-twice approach broke every manual image pick.
     * One snapshot in memory makes JPEG, PNG, WebP, HEIC and GIF picks work
     * reliably from any picker.
     */
    fun readImageBytes(context: Context, sourceUri: Uri): ByteArray? {
        return try {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(chunk)
                    if (read == -1) break
                    total += read
                    if (total > MAX_IMAGE_BYTES) return null
                    buffer.write(chunk, 0, read)
                }
                val bytes = buffer.toByteArray()
                if (bytes.isEmpty()) null else bytes
            }
        } catch (_: OutOfMemoryError) {
            cache.evictAll()
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Auto-resizes any picked artwork: reads it once into memory, downsamples
     * during decode, center-crops to the target aspect, rotates per EXIF,
     * compresses to JPEG and stores it inside the private covers directory.
     */
    private fun saveImageResized(
        context: Context,
        sourceUri: Uri,
        filePrefix: String,
        gameId: String,
        targetWidth: Int,
        targetHeight: Int,
        quality: Int,
        previousPath: String,
        cropToFit: Boolean
    ): String? {
        val imageBytes = readImageBytes(context, sourceUri) ?: return null
        return saveImageBytesResized(
            context = context,
            imageBytes = imageBytes,
            filePrefix = filePrefix,
            gameId = gameId,
            targetWidth = targetWidth,
            targetHeight = targetHeight,
            quality = quality,
            previousPath = previousPath,
            cropToFit = cropToFit
        )
    }

    private fun saveImageBytesResized(
        context: Context,
        imageBytes: ByteArray,
        filePrefix: String,
        gameId: String,
        targetWidth: Int,
        targetHeight: Int,
        quality: Int,
        previousPath: String,
        cropToFit: Boolean
    ): String? {
        if (imageBytes.isEmpty()) return null

        val orientation = try {
            ByteArrayInputStream(imageBytes).use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds)
        } catch (_: Exception) {
            return null
        }

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, targetHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val decoded = try {
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, decodeOpts)
        } catch (_: OutOfMemoryError) {
            cache.evictAll()
            return null
        } catch (_: Exception) {
            return null
        } ?: return null

        return cropRotateAndPersist(
            context = context,
            decoded = decoded,
            orientation = orientation,
            gameId = gameId,
            previousPath = previousPath,
            filePrefix = filePrefix,
            targetWidth = targetWidth,
            targetHeight = targetHeight,
            quality = quality,
            cropToFit = cropToFit
        )
    }

    fun saveCoverFromBytes(
        context: Context,
        imageBytes: ByteArray,
        gameId: String,
        previousPath: String
    ): String? {
        return saveImageBytesResized(
            context = context,
            imageBytes = imageBytes,
            filePrefix = "",
            gameId = gameId,
            targetWidth = TARGET_WIDTH,
            targetHeight = TARGET_HEIGHT,
            quality = JPEG_QUALITY,
            previousPath = previousPath,
            cropToFit = true
        )
    }

    private fun computeSampleSize(sourceWidth: Int, sourceHeight: Int, targetHeight: Int): Int {
        val minSourceSide = minOf(sourceWidth, sourceHeight)
        var sampleSize = 1
        while (minSourceSide / (sampleSize * 2) >= targetHeight) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun cropRotateAndPersist(
        context: Context,
        decoded: Bitmap,
        orientation: Int,
        gameId: String,
        previousPath: String,
        filePrefix: String,
        targetWidth: Int,
        targetHeight: Int,
        quality: Int,
        cropToFit: Boolean
    ): String? {
        val coversDir = File(context.filesDir, COVERS_DIR_NAME)
        if (!coversDir.exists() && !coversDir.mkdirs()) {
            if (!decoded.isRecycled) decoded.recycle()
            return null
        }

        var rotated: Bitmap? = null
        var output: Bitmap? = null

        val baseName = "${filePrefix}${safeHash(gameId)}_${System.currentTimeMillis()}"
        val tempFile = File(coversDir, "$baseName.tmp")
        val finalName = "$baseName.jpg"
        val finalFile = File(coversDir, finalName)

        try {
            val matrix = orientationMatrix(orientation)
            rotated = if (!matrix.isIdentity) {
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            } else {
                decoded
            }
            if (rotated !== decoded) {
                decoded.recycle()
            }

            val srcW = rotated.width.toFloat()
            val srcH = rotated.height.toFloat()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

            var outWidth: Int
            var outHeight: Int
            var srcRect: Rect? = null

            if (cropToFit) {
                // Covers: center-crop to the exact target aspect (2:3).
                outWidth = targetWidth
                outHeight = targetHeight
                val targetAspect = targetWidth.toFloat() / targetHeight.toFloat()
                val srcAspect = srcW / srcH
                srcRect = if (srcAspect > targetAspect) {
                    val cropW = (srcH * targetAspect).toInt().coerceIn(1, rotated.width)
                    val left = ((rotated.width - cropW) / 2).coerceIn(0, rotated.width - cropW)
                    Rect(left, 0, left + cropW, rotated.height)
                } else {
                    val cropH = (srcW / targetAspect).toInt().coerceIn(1, rotated.height)
                    val top = ((rotated.height - cropH) / 2).coerceIn(0, rotated.height - cropH)
                    Rect(0, top, rotated.width, top + cropH)
                }
            } else {
                // Backdrops/wallpaper: keep the original aspect ratio, only
                // downscale so the longest side fits within the caps. The
                // display view does any cropping, so nothing gets zoomed in
                // or degraded before it is shown.
                val scale = minOf(
                    1f,
                    targetWidth.toFloat() / maxOf(srcW, srcH),
                    targetHeight.toFloat() / maxOf(srcW, srcH)
                )
                outWidth = (srcW * scale).toInt().coerceAtLeast(1)
                outHeight = (srcH * scale).toInt().coerceAtLeast(1)
            }

            output = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            canvas.drawColor(UiColors.cardGradBot)

            val dstRect = Rect(0, 0, outWidth, outHeight)
            canvas.drawBitmap(rotated, srcRect, dstRect, paint)

            FileOutputStream(tempFile).use { out ->
                if (!output.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                    tempFile.delete()
                    return null
                }
                out.flush()
            }

            if (!tempFile.renameTo(finalFile)) {
                tempFile.delete()
                return null
            }

            synchronized(missingPaths) { missingPaths.remove(finalName) }
            decodeForCache(finalFile)?.let { cache.put(finalName, it) }

            if (previousPath.isNotBlank() && previousPath != finalName) {
                deleteCover(context, previousPath)
            }

            return finalName
        } catch (_: OutOfMemoryError) {
            cache.evictAll()
            tempFile.delete()
            return null
        } catch (_: Exception) {
            tempFile.delete()
            return null
        } finally {
            if (rotated != null && rotated !== decoded && !rotated.isRecycled) {
                rotated.recycle()
            }
            if (!decoded.isRecycled) {
                decoded.recycle()
            }
            if (output != null && !output.isRecycled) {
                output.recycle()
            }
        }
    }

    fun deleteCover(context: Context, coverPath: String) {
        if (coverPath.isBlank()) return
        cache.remove(coverPath)
        synchronized(missingPaths) { missingPaths.remove(coverPath) }
        resolveFile(context, coverPath)?.let { file ->
            if (file.isFile) {
                file.delete()
            }
        }
    }

    fun coversDirectory(context: Context): File {
        return File(context.filesDir, COVERS_DIR_NAME)
    }

    fun coverFile(context: Context, coverPath: String): File? {
        return resolveFile(context, coverPath)
    }

    fun clearCaches() {
        cache.evictAll()
        synchronized(missingPaths) { missingPaths.clear() }
    }

    private fun resolveFile(context: Context, coverPath: String): File? {
        if (coverPath.isBlank() ||
            coverPath.contains('/') ||
            coverPath.contains('\\') ||
            coverPath.contains("..")
        ) {
            return null
        }
        val coversDir = File(context.filesDir, COVERS_DIR_NAME)
        val candidate = File(coversDir, coverPath)
        return try {
            if (candidate.canonicalPath.startsWith(coversDir.canonicalPath + File.separator)) {
                candidate
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeForCache(file: File): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return try {
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: OutOfMemoryError) {
            cache.evictAll()
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun orientationMatrix(orientation: Int): Matrix {
        return Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    postRotate(90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    postRotate(270f)
                    postScale(-1f, 1f)
                }
            }
        }
    }

    private fun safeHash(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
