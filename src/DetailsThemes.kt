package com.gamerack.launcher

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Themed window backdrops and Play-button styling for the game details
 * dialog. Everything is drawn once with plain Canvas calls - no bitmaps,
 * no animation - so all three themes stay light on low-end phones.
 */
object DetailsThemes {

    fun windowBackground(style: Int, accent: Int, cornerRadiusPx: Int): Drawable {
        return when (style) {
            DETAILS_STYLE_GLOSS -> NovaWaveBackdrop(cornerRadiusPx)
            DETAILS_STYLE_ACCENT -> GreenPulseBackdrop(cornerRadiusPx, accent)
            else -> ForestBackdrop(cornerRadiusPx)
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

private abstract class ThemedBackdrop(
    private val cornerRadiusPx: Int
) : Drawable() {

    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    protected fun w(): Float = bounds.width().toFloat()
    protected fun h(): Float = bounds.height().toFloat()

    override fun draw(canvas: Canvas) {
        val save = canvas.save()
        canvas.clipPath(clipPath())
        drawBackdrop(canvas)
        canvas.restoreToCount(save)
        paint.shader = null
        paint.style = Paint.Style.FILL
    }

    protected abstract fun drawBackdrop(canvas: Canvas)

    private fun clipPath(): Path {
        val path = Path()
        path.addRoundRect(
            RectF(0f, 0f, w(), h()),
            cornerRadiusPx.toFloat(),
            cornerRadiusPx.toFloat(),
            Path.Direction.CW
        )
        return path
    }

    protected fun verticalShader(top: Int, bottom: Int): LinearGradient {
        return LinearGradient(
            0f, 0f, 0f, h(),
            top, bottom,
            Shader.TileMode.CLAMP
        )
    }

    protected fun fillRect(canvas: Canvas) {
        canvas.drawRect(0f, 0f, w(), h(), paint)
    }

    protected fun radialGlow(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        paint.shader = RadialGradient(
            cx, cy, radius,
            color,
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        fillRect(canvas)
        paint.shader = null
    }

    protected fun wavePath(
        startY: Float,
        amplitude: Float,
        wavelength: Float,
        phase: Float
    ): Path {
        val path = Path()
        val segments = 48
        var i = 0
        while (i <= segments) {
            val x = w() * i / segments
            val y = startY + amplitude * Math.sin((x / wavelength + phase).toDouble()).toFloat()
            if (i == 0) {
                path.moveTo(x, y)
            } else {
                path.lineTo(x, y)
            }
            i++
        }
        path.lineTo(w(), h())
        path.lineTo(0f, h())
        path.close()
        return path
    }

    protected fun strokePaint(color: Int, widthPx: Float): Paint {
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = widthPx
            this.color = color
        }
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Dark Forest: pine silhouettes, soft mist and a faint moon glow. */
private class ForestBackdrop(cornerRadiusPx: Int) : ThemedBackdrop(cornerRadiusPx) {

    override fun drawBackdrop(canvas: Canvas) {
        paint.shader = verticalShader(
            Color.parseColor("#1D281E"),
            Color.parseColor("#0A0E0A")
        )
        fillRect(canvas)

        radialGlow(
            canvas,
            w() * 0.76f, h() * 0.14f, w() * 0.5f,
            Color.argb(42, 154, 203, 158)
        )

        paint.shader = LinearGradient(
            0f, h() * 0.42f, 0f, h() * 0.80f,
            Color.TRANSPARENT,
            Color.argb(30, 154, 203, 158),
            Shader.TileMode.CLAMP
        )
        fillRect(canvas)
        paint.shader = null

        paint.color = Color.argb(205, 22, 30, 22)
        canvas.drawPath(treeLine(h() * 0.90f, h() * 0.06f, h() * 0.15f, w() / 13f, 2.1f), paint)

        paint.color = Color.argb(235, 14, 19, 14)
        canvas.drawPath(treeLine(h() * 0.99f, h() * 0.04f, h() * 0.11f, w() / 9f, 0.4f), paint)
    }

    private fun treeLine(baseY: Float, minH: Float, maxH: Float, step: Float, seed: Float): Path {
        val path = Path()
        path.moveTo(0f, baseY)
        var x = 0f
        var i = 0
        while (x < w()) {
            val peak = baseY - (minH + (Math.sin(seed + i * 1.7).toFloat() * 0.5f + 0.5f) * (maxH - minH))
            path.lineTo(x + step / 2f, peak)
            path.lineTo(x + step, baseY)
            x += step
            i++
        }
        path.lineTo(w(), h())
        path.lineTo(0f, h())
        path.close()
        return path
    }
}

/** Nova Wave: deep blue play-inspired window with glowing waves and floating face-button shapes. */
private class NovaWaveBackdrop(cornerRadiusPx: Int) : ThemedBackdrop(cornerRadiusPx) {

    override fun drawBackdrop(canvas: Canvas) {
        paint.shader = verticalShader(
            Color.parseColor("#152845"),
            Color.parseColor("#05080F")
        )
        fillRect(canvas)

        radialGlow(
            canvas,
            w() * 0.22f, h() * 0.04f, w() * 0.65f,
            Color.argb(52, 80, 128, 190)
        )

        paint.color = Color.argb(85, 43, 84, 133)
        canvas.drawPath(wavePath(h() * 0.60f, h() * 0.05f, w() * 0.9f, 0.8f), paint)

        paint.color = Color.argb(64, 62, 110, 168)
        canvas.drawPath(wavePath(h() * 0.73f, h() * 0.055f, w() * 0.7f, 2.1f), paint)

        paint.color = Color.argb(42, 128, 172, 220)
        canvas.drawPath(wavePath(h() * 0.87f, h() * 0.04f, w() * 1.1f, 3.6f), paint)

        drawShapeGlyphs(canvas)
    }

    private fun drawShapeGlyphs(canvas: Canvas) {
        val stroke = strokePaint(
            Color.argb(72, 156, 195, 234),
            (w() / 140f).coerceIn(2f, 5f)
        )
        val size = w() * 0.052f

        canvas.drawCircle(w() * 0.87f, h() * 0.13f, size, stroke)

        val tx = w() * 0.11f
        val ty = h() * 0.27f
        val triangle = Path().apply {
            moveTo(tx, ty - size)
            lineTo(tx + size * 0.9f, ty + size * 0.7f)
            lineTo(tx - size * 0.9f, ty + size * 0.7f)
            close()
        }
        canvas.drawPath(triangle, stroke)

        val sx = w() * 0.82f
        val sy = h() * 0.40f
        canvas.drawRoundRect(
            RectF(sx - size, sy - size, sx + size, sy + size),
            size * 0.28f, size * 0.28f, stroke
        )

        val cx = w() * 0.06f
        val cy = h() * 0.62f
        canvas.drawLine(cx - size, cy - size, cx + size, cy + size, stroke)
        canvas.drawLine(cx + size, cy - size, cx - size, cy + size, stroke)
    }
}

/** Green Pulse: vivid green waves and button glyphs, tinted by the cover's dominant color. */
private class GreenPulseBackdrop(
    cornerRadiusPx: Int,
    accent: Int
) : ThemedBackdrop(cornerRadiusPx) {

    private val base = DetailsThemes.blend(
        accent,
        Color.parseColor("#107C10"),
        0.45f
    )

    override fun drawBackdrop(canvas: Canvas) {
        paint.shader = verticalShader(
            DetailsThemes.shade(base, 0.26f, 0.9f),
            DetailsThemes.shade(base, 0.10f, 0.9f)
        )
        fillRect(canvas)

        radialGlow(
            canvas,
            w() * 0.18f, h() * 0.06f, w() * 0.6f,
            Color.argb(60, Color.red(base), Color.green(base), Color.blue(base))
        )

        val light = DetailsThemes.blend(base, Color.WHITE, 0.30f)
        paint.color = Color.argb(78, Color.red(light), Color.green(light), Color.blue(light))
        canvas.drawPath(wavePath(h() * 0.58f, h() * 0.05f, w() * 0.85f, 0.6f), paint)

        paint.color = Color.argb(52, Color.red(base), Color.green(base), Color.blue(base))
        canvas.drawPath(wavePath(h() * 0.72f, h() * 0.06f, w() * 0.7f, 2.4f), paint)

        paint.color = Color.argb(96, 224, 240, 224)
        canvas.drawPath(wavePath(h() * 0.85f, h() * 0.035f, w() * 1.0f, 4.0f), paint)

        drawButtonGlyphs(canvas)
    }

    private fun drawButtonGlyphs(canvas: Canvas) {
        val ink = DetailsThemes.blend(base, Color.WHITE, 0.45f)
        val stroke = strokePaint(
            Color.argb(85, Color.red(ink), Color.green(ink), Color.blue(ink)),
            (w() / 150f).coerceIn(2f, 5f)
        )
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            textAlign = Paint.Align.CENTER
            textSize = w() * 0.045f
            color = Color.argb(95, Color.red(ink), Color.green(ink), Color.blue(ink))
        }
        val r = w() * 0.040f

        val cells = listOf(
            (w() * 0.82f to h() * 0.16f) to "B",
            (w() * 0.90f to h() * 0.24f) to "A",
            (w() * 0.74f to h() * 0.24f) to "X",
            (w() * 0.82f to h() * 0.32f) to "Y"
        )
        cells.forEach { (point, letter) ->
            canvas.drawCircle(point.first, point.second, r, stroke)
            canvas.drawText(letter, point.first, point.second + text.textSize * 0.35f, text)
        }

        val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = (w() / 90f).coerceIn(3f, 8f)
            color = Color.argb(70, Color.red(ink), Color.green(ink), Color.blue(ink))
        }
        canvas.drawArc(
            RectF(-w() * 0.25f, h() * 0.68f, w() * 0.45f, h() * 1.25f),
            170f, 110f, false, arc
        )
    }
}
