package com.gamerack.launcher

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Themed window backdrops and Play-button styling for the game details
 * dialog. Backdrops use the bundled artwork photos (drawable-nodpi) with a
 * center-crop fit, rounded corners and a soft bottom scrim so the text
 * stays readable. Everything is static - no bitmaps drawn per frame, no
 * animation - so all three themes stay light on low-end phones.
 */
object DetailsThemes {

    fun windowBackground(
        style: Int,
        accent: Int,
        cornerRadiusPx: Int,
        resources: Resources
    ): Drawable {
        return when (style) {
            DETAILS_STYLE_GLOSS -> PhotoBackdrop(
                resources,
                cornerRadiusPx,
                R.drawable.details_bg_nova,
                uniformDim = Color.argb(46, 2, 6, 14),
                bottomScrim = Color.argb(165, 3, 7, 18)
            )
            DETAILS_STYLE_ACCENT -> PhotoBackdrop(
                resources,
                cornerRadiusPx,
                R.drawable.details_bg_pulse,
                uniformDim = Color.argb(40, 1, 6, 2),
                bottomScrim = Color.argb(170, 2, 8, 3)
            )
            else -> PhotoBackdrop(
                resources,
                cornerRadiusPx,
                R.drawable.details_bg_forest,
                uniformDim = Color.argb(42, 4, 8, 5),
                bottomScrim = Color.argb(170, 5, 9, 6)
            )
        }
    }

    private val photoCache = HashMap<Int, Bitmap>()

    /** Decodes a bundled backdrop photo once and caches it for reuse. */
    fun photoFor(resources: Resources, resId: Int): Bitmap {
        synchronized(photoCache) {
            photoCache[resId]?.let { return it }
            val bitmap = BitmapFactory.decodeResource(resources, resId)
            photoCache[resId] = bitmap
            return bitmap
        }
    }

    fun playButtonColor(style: Int, accent: Int): Int {
        return when (style) {
            DETAILS_STYLE_GLOSS -> Color.parseColor("#2E6DB4")
            DETAILS_STYLE_ACCENT -> accent
            else -> UiColors.accent
        }
    }

    fun playButtonTextColor(style: Int, accent: Int): Int {
        return when (style) {
            DETAILS_STYLE_GLOSS -> Color.WHITE
            DETAILS_STYLE_ACCENT -> textColorOn(accent)
            else -> UiColors.background
        }
    }

    fun textColorOn(background: Int): Int {
        val luminance = 0.299f * Color.red(background) +
            0.587f * Color.green(background) +
            0.114f * Color.blue(background)
        return if (luminance > 150f) UiColors.background else Color.WHITE
    }

    fun blend(first: Int, second: Int, secondRatio: Float): Int {
        val inv = 1f - secondRatio
        return Color.rgb(
            (Color.red(first) * inv + Color.red(second) * secondRatio).toInt(),
            (Color.green(first) * inv + Color.green(second) * secondRatio).toInt(),
            (Color.blue(first) * inv + Color.blue(second) * secondRatio).toInt()
        )
    }

    fun shade(color: Int, value: Float, saturation: Float = -1f): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[2] = value
        if (saturation >= 0f) {
            hsv[1] = saturation
        }
        return Color.HSVToColor(hsv)
    }
}

/**
 * A photo backdrop that fills the details window using the classic
 * center-crop fit: the photo is scaled uniformly until it covers the whole
 * window, then centered so the artwork never stretches or distorts.
 * Rounded corners follow the dialog radius and a soft bottom scrim keeps
 * the description text readable on bright artwork.
 */
private class PhotoBackdrop(
    private val resources: Resources,
    private val cornerRadiusPx: Int,
    private val photoRes: Int,
    private val uniformDim: Int,
    private val bottomScrim: Int
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private val clip = Path()

    override fun draw(canvas: Canvas) {
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        if (width <= 0f || height <= 0f) return

        val bitmap = DetailsThemes.photoFor(resources, photoRes)
        val scale = maxOf(width / bitmap.width, height / bitmap.height)

        matrix.reset()
        matrix.setScale(scale, scale)
        matrix.postTranslate(
            (width - bitmap.width * scale) / 2f,
            (height - bitmap.height * scale) / 2f
        )

        val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(matrix)
        paint.shader = shader

        clip.reset()
        clip.addRoundRect(
            RectF(0f, 0f, width, height),
            cornerRadiusPx.toFloat(),
            cornerRadiusPx.toFloat(),
            Path.Direction.CW
        )
        val save = canvas.save()
        canvas.clipPath(clip)
        canvas.drawRect(0f, 0f, width, height, paint)

        paint.shader = null
        paint.color = uniformDim
        canvas.drawRect(0f, 0f, width, height, paint)

        paint.shader = LinearGradient(
            0f, height * 0.45f, 0f, height,
            Color.TRANSPARENT, bottomScrim,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width, height, paint)
        paint.shader = null

        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
