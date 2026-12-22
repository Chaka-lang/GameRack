package com.gamerack.launcher

import android.content.res.ColorStateList
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

object UiColors {
    val background = Color.parseColor("#121613")
    val surface = Color.parseColor("#1B211D")
    val accent = Color.parseColor("#9ACB9E")
    val primary = Color.parseColor("#F0F3EF")
    val secondary = Color.parseColor("#959F97")
    val muted = Color.parseColor("#28332B")
    val border = Color.parseColor("#455248")
    val cardGradTop = Color.parseColor("#35453A")
    val cardGradMid = Color.parseColor("#202B24")
    val cardGradBot = Color.parseColor("#18201B")
    val press = Color.parseColor("#37453B")
    val spine = Color.parseColor("#40000000")
}

class UiKit(private val context: Context) {

    fun dp(value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }

    fun rounded(color: Int, radius: Int = 12, strokeColor: Int = 0, strokeDp: Int = 0): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (strokeDp > 0) {
                setStroke(dp(strokeDp), strokeColor)
            }
        }
    }

    fun selectableRounded(
        color: Int,
        radius: Int = 12,
        strokeColor: Int = 0,
        strokeDp: Int = 0
    ): Drawable {
        val mask = rounded(Color.WHITE, radius)
        return RippleDrawable(
            ColorStateList.valueOf(UiColors.press),
            rounded(color, radius, strokeColor, strokeDp),
            mask
        )
    }

    fun borderlessRipple(): Drawable? {
        val outValue = TypedValue()
        context.theme.resolveAttribute(
            android.R.attr.selectableItemBackgroundBorderless,
            outValue,
            true
        )
        return if (outValue.resourceId != 0) {
            context.getDrawable(outValue.resourceId)
        } else {
            null
        }
    }

    fun label(
        value: String,
        size: Float,
        color: Int = UiColors.primary,
        bold: Boolean = false
    ): TextView {
        return TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) {
                setTypeface(typeface, Typeface.BOLD)
            }
        }
    }

    fun row(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
    }

    fun column(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
    }

    fun action(title: String, click: () -> Unit): TextView {
        return label(title, 15f, UiColors.accent, true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { click() }
        }
    }

    fun glyphView(
        icon: HeaderIcon,
        tint: Int,
        sizeDp: Int,
        paddingDp: Int
    ): ImageView {
        return ImageView(context).apply {
            setImageDrawable(VectorGlyphDrawable(icon, tint))
            scaleType = ImageView.ScaleType.FIT_CENTER
            val pad = dp(paddingDp)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }
    }

    fun iconButton(
        icon: HeaderIcon,
        description: String,
        tint: Int,
        sizeDp: Int = 38,
        paddingDp: Int = 8,
        click: (View) -> Unit
    ): ImageView {
        return glyphView(icon, tint, sizeDp, paddingDp).apply {
            background = borderlessRipple()
            contentDescription = description
            isClickable = true
            isFocusable = true
            setOnClickListener { click(it) }
        }
    }
}

class VectorGlyphDrawable(
    private val glyph: HeaderIcon,
    private val color: Int
) : Drawable() {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = this@VectorGlyphDrawable.color
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = this@VectorGlyphDrawable.color
        style = Paint.Style.FILL
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = minOf(b.width(), b.height()).toFloat()
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = 2f * u

        when (glyph) {
            HeaderIcon.SEARCH -> {
                canvas.drawCircle(cx - 1.5f * u, cy - 1.5f * u, 5.5f * u, strokePaint)
                canvas.drawLine(cx + 2.5f * u, cy + 2.5f * u, cx + 7.5f * u, cy + 7.5f * u, strokePaint)
            }

            HeaderIcon.ADD -> {
                canvas.drawLine(cx - 7f * u, cy, cx + 7f * u, cy, strokePaint)
                canvas.drawLine(cx, cy - 7f * u, cx, cy + 7f * u, strokePaint)
            }

            HeaderIcon.CLOSE -> {
                canvas.drawLine(cx - 6f * u, cy - 6f * u, cx + 6f * u, cy + 6f * u, strokePaint)
                canvas.drawLine(cx + 6f * u, cy - 6f * u, cx - 6f * u, cy + 6f * u, strokePaint)
            }

            HeaderIcon.SORT -> {
                val lx = cx - 4f * u
                canvas.drawLine(lx, cy - 6.5f * u, lx, cy + 6.5f * u, strokePaint)
                canvas.drawLine(lx - 3f * u, cy + 3.5f * u, lx, cy + 6.5f * u, strokePaint)
                canvas.drawLine(lx + 3f * u, cy + 3.5f * u, lx, cy + 6.5f * u, strokePaint)

                val rx = cx + 4f * u
                canvas.drawLine(rx, cy + 6.5f * u, rx, cy - 6.5f * u, strokePaint)
                canvas.drawLine(rx - 3f * u, cy - 3.5f * u, rx, cy - 6.5f * u, strokePaint)
                canvas.drawLine(rx + 3f * u, cy - 3.5f * u, rx, cy - 6.5f * u, strokePaint)
            }

            HeaderIcon.GRID -> {
                val gap = 1.6f * u
                val cell = 5.2f * u
                val r = 1.2f * u
                val left1 = cx - gap - cell
                val left2 = cx + gap
                val top1 = cy - gap - cell
                val top2 = cy + gap
                canvas.drawRoundRect(left1, top1, left1 + cell, top1 + cell, r, r, fillPaint)
                canvas.drawRoundRect(left2, top1, left2 + cell, top1 + cell, r, r, fillPaint)
                canvas.drawRoundRect(left1, top2, left1 + cell, top2 + cell, r, r, fillPaint)
                canvas.drawRoundRect(left2, top2, left2 + cell, top2 + cell, r, r, fillPaint)
            }

            HeaderIcon.CHEVRON_RIGHT -> {
                canvas.drawLine(cx - 2.5f * u, cy - 5f * u, cx + 2.5f * u, cy, strokePaint)
                canvas.drawLine(cx + 2.5f * u, cy, cx - 2.5f * u, cy + 5f * u, strokePaint)
            }

            HeaderIcon.LIBRARY -> {
                val baseY = cy + 6.5f * u
                val r = 0.9f * u
                canvas.drawRoundRect(cx - 7.5f * u, cy - 6.5f * u, cx - 3.5f * u, baseY, r, r, fillPaint)
                canvas.drawRoundRect(cx - 2.5f * u, cy - 3.5f * u, cx + 1.5f * u, baseY, r, r, fillPaint)
                canvas.save()
                canvas.rotate(10f, cx + 5.5f * u, baseY)
                canvas.drawRoundRect(cx + 3.5f * u, cy - 5.5f * u, cx + 7.5f * u, baseY, r, r, fillPaint)
                canvas.restore()
                canvas.drawLine(cx - 9f * u, cy + 8.5f * u, cx + 9f * u, cy + 8.5f * u, strokePaint)
            }

            HeaderIcon.HEART -> {
                val path = Path()
                path.moveTo(cx, cy + 6.8f * u)
                path.cubicTo(
                    cx - 7.0f * u, cy + 0.8f * u,
                    cx - 9.6f * u, cy - 2.4f * u,
                    cx - 9.6f * u, cy - 4.4f * u
                )
                path.cubicTo(
                    cx - 9.6f * u, cy - 7.2f * u,
                    cx - 7.4f * u, cy - 8.8f * u,
                    cx - 5.4f * u, cy - 8.8f * u
                )
                path.cubicTo(
                    cx - 3.4f * u, cy - 8.8f * u,
                    cx - 1.3f * u, cy - 7.6f * u,
                    cx, cy - 5.4f * u
                )
                path.cubicTo(
                    cx + 1.3f * u, cy - 7.6f * u,
                    cx + 3.4f * u, cy - 8.8f * u,
                    cx + 5.4f * u, cy - 8.8f * u
                )
                path.cubicTo(
                    cx + 7.4f * u, cy - 8.8f * u,
                    cx + 9.6f * u, cy - 7.2f * u,
                    cx + 9.6f * u, cy - 4.4f * u
                )
                path.cubicTo(
                    cx + 9.6f * u, cy - 2.4f * u,
                    cx + 7.0f * u, cy + 0.8f * u,
                    cx, cy + 6.8f * u
                )
                path.close()
                canvas.drawPath(path, strokePaint)
            }

            HeaderIcon.GEAR -> {
                canvas.drawCircle(cx, cy, 4.1f * u, strokePaint)
                canvas.drawCircle(cx, cy, 1.5f * u, fillPaint)
                for (i in 0 until 8) {
                    val angle = Math.toRadians(i * 45.0)
                    val cos = Math.cos(angle).toFloat()
                    val sin = Math.sin(angle).toFloat()
                    canvas.drawLine(
                        cx + 6.0f * u * cos,
                        cy + 6.0f * u * sin,
                        cx + 8.3f * u * cos,
                        cy + 8.3f * u * sin,
                        strokePaint
                    )
                }
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        strokePaint.alpha = alpha
        fillPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        strokePaint.colorFilter = colorFilter
        fillPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
