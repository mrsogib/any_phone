/*
 * File: Icons.kt
 * WHAT: All icons of the app, drawn with simple lines and shapes on a 24x24 grid.
 * WHY:  [OWNER] zero dependencies - no icon packs, no image files. Drawing in code keeps the APK tiny,
 *       lets every icon take any colour (light/dark theme, red for missed calls), and needs no resources.
 *       [OWNER] the sub-tabs are icon-only to keep the screen uncluttered, so these icons carry the meaning.
 * TAGS: [OWNER] icon-only tabs. [COMMON] everything else.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Canvas, Color, ColorFilter, Drawable, Paint, Path, PixelFormat, RectF

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

enum class Ic {
    ALL, DIALED, CONNECTED, RECEIVED, MISSED, REJECTED,
    PERSON, GROUP, STAR, SEARCH, FILTER, GEAR,
    PHONE, MIC, SPEAKER, KEYPAD, NOTE, ADD_PERSON, CLOSE, PASTE, BACKSPACE, CHECK
}

/**
 * [slash] draws a diagonal strike (used for "muted" microphone).
 * [rot] rotates the icon in degrees (the hang-up handset is the call handset turned 135 degrees).
 */
class IconDrawable(
    private val kind: Ic,
    private val color: Int,
    private val slash: Boolean = false,
    private val rot: Float = 0f
) : Drawable() {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var alphaValue = 255

    override fun draw(c: Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()) / 24f
        if (s <= 0f) return
        c.save()
        c.translate(b.left + (b.width() - 24f * s) / 2f, b.top + (b.height() - 24f * s) / 2f)
        c.scale(s, s)
        if (rot != 0f) c.rotate(rot, 12f, 12f)

        p.color = color
        p.alpha = alphaValue * Color.alpha(color) / 255
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND

        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = c.drawLine(x1, y1, x2, y2, p)
        fun fill() { p.style = Paint.Style.FILL }
        fun stroke() { p.style = Paint.Style.STROKE }
        // The handset used by the call-type icons: a curved body from the top-left down to the bottom-right.
        fun handset() {
            val w = p.strokeWidth
            p.strokeWidth = 3f
            val path = Path()
            path.moveTo(4f, 7f); path.cubicTo(4f, 15f, 9f, 20f, 17f, 20f)
            c.drawPath(path, p)
            p.strokeWidth = w
        }

        when (kind) {
            // DECISION (owner icons, copied from the owner's reference): the three call-type icons are a handset with a
            // small arrow. The arrow points out for a call I made and in for a call I received. A missed call is a
            // hung-up handset (a flat arch) with an arrow above it.
            Ic.DIALED -> {
                handset()
                line(14f, 10f, 20f, 4f); line(14f, 4f, 20f, 4f); line(20f, 4f, 20f, 10f)
            }
            Ic.RECEIVED -> {
                handset()
                line(20f, 4f, 14f, 10f); line(14f, 5f, 14f, 10f); line(14f, 10f, 19f, 10f)
            }
            Ic.MISSED -> {
                p.strokeWidth = 3f
                val arch = Path()
                arch.moveTo(3.5f, 19f); arch.cubicTo(6f, 13.5f, 18f, 13.5f, 20.5f, 19f)
                c.drawPath(arch, p)
                p.strokeWidth = 2f
                line(16f, 10f, 8f, 3.5f); line(8f, 3.5f, 8f, 8.5f); line(8f, 3.5f, 13f, 3.5f)
            }
            Ic.REJECTED -> {        // "blocked" circle with a bar: a call I declined
                c.drawCircle(12f, 12f, 8f, p); line(6.5f, 6.5f, 17.5f, 17.5f)
            }
            Ic.CONNECTED -> {       // call I made + tick: the other person answered
                line(5f, 13f, 13f, 5f); line(8f, 5f, 13f, 5f); line(13f, 5f, 13f, 10f)
                line(12f, 17f, 15f, 20f); line(15f, 20f, 21f, 13f)
            }
            Ic.ALL -> {             // clock
                c.drawCircle(12f, 12f, 9f, p); line(12f, 7f, 12f, 12f); line(12f, 12f, 16f, 14f)
            }
            Ic.PERSON -> {
                c.drawCircle(12f, 8f, 4f, p)
                c.drawArc(RectF(4f, 14f, 20f, 30f), 180f, 180f, false, p)
            }
            Ic.GROUP -> {
                c.drawCircle(9f, 8f, 3f, p)
                c.drawArc(RectF(3f, 14f, 15f, 26f), 180f, 180f, false, p)
                c.drawCircle(17f, 9f, 2.5f, p)
                c.drawArc(RectF(13f, 15f, 23f, 25f), 180f, 180f, false, p)
            }
            Ic.STAR -> {
                val path = Path()
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) 9.5f else 4.2f
                    val a = Math.toRadians((-90 + i * 36).toDouble())
                    val x = (12 + r * Math.cos(a)).toFloat()
                    val y = (12.5 + r * Math.sin(a)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                c.drawPath(path, p)
            }
            Ic.SEARCH -> {
                c.drawCircle(10f, 10f, 6f, p); line(14.5f, 14.5f, 20f, 20f)
            }
            Ic.FILTER -> {
                val path = Path()
                path.moveTo(4f, 5f); path.lineTo(20f, 5f); path.lineTo(14f, 12f)
                path.lineTo(14f, 19f); path.lineTo(10f, 17f); path.lineTo(10f, 12f); path.close()
                c.drawPath(path, p)
            }
            Ic.GEAR -> {
                c.drawCircle(12f, 12f, 3f, p); c.drawCircle(12f, 12f, 7.5f, p)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    line(
                        (12 + 7.5 * Math.cos(a)).toFloat(), (12 + 7.5 * Math.sin(a)).toFloat(),
                        (12 + 10.5 * Math.cos(a)).toFloat(), (12 + 10.5 * Math.sin(a)).toFloat()
                    )
                }
            }
            Ic.PHONE -> {           // a curved handset body
                p.strokeWidth = 3.4f
                val path = Path()
                path.moveTo(5f, 6f); path.cubicTo(5f, 14f, 10f, 19f, 18f, 19f)
                c.drawPath(path, p)
            }
            Ic.MIC -> {
                c.drawRoundRect(9f, 3f, 15f, 13f, 3f, 3f, p)
                c.drawArc(RectF(6f, 8f, 18f, 18f), 0f, 180f, false, p)
                line(12f, 18f, 12f, 21f)
                if (slash) line(4f, 4f, 20f, 20f)
            }
            Ic.SPEAKER -> {
                val path = Path()
                path.moveTo(4f, 9f); path.lineTo(8f, 9f); path.lineTo(13f, 5f)
                path.lineTo(13f, 19f); path.lineTo(8f, 15f); path.lineTo(4f, 15f); path.close()
                c.drawPath(path, p)
                c.drawArc(RectF(10f, 7f, 18f, 17f), -50f, 100f, false, p)
                c.drawArc(RectF(8f, 4f, 22f, 20f), -50f, 100f, false, p)
            }
            Ic.KEYPAD -> {
                fill()
                for (r in 0 until 3) for (k in 0 until 3) c.drawCircle(6f + 6f * k, 6f + 6f * r, 1.9f, p)
                stroke()
            }
            Ic.NOTE -> {
                c.drawRoundRect(5f, 3f, 19f, 21f, 2f, 2f, p)
                line(8f, 9f, 16f, 9f); line(8f, 13f, 16f, 13f); line(8f, 17f, 13f, 17f)
            }
            Ic.ADD_PERSON -> {
                c.drawCircle(10f, 8f, 3.5f, p)
                c.drawArc(RectF(3f, 14f, 17f, 28f), 180f, 180f, false, p)
                line(18f, 7f, 18f, 13f); line(15f, 10f, 21f, 10f)
            }
            Ic.CLOSE -> {
                line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f)
            }
            Ic.PASTE -> {
                c.drawRoundRect(6f, 5f, 18f, 21f, 2f, 2f, p)
                c.drawRoundRect(9f, 3f, 15f, 7f, 1.5f, 1.5f, p)
            }
            Ic.BACKSPACE -> {
                val path = Path()
                path.moveTo(9f, 5f); path.lineTo(21f, 5f); path.lineTo(21f, 19f)
                path.lineTo(9f, 19f); path.lineTo(3f, 12f); path.close()
                c.drawPath(path, p)
                line(12f, 9f, 17f, 15f); line(17f, 9f, 12f, 15f)
            }
            Ic.CHECK -> {
                line(5f, 12f, 10f, 17f); line(10f, 17f, 19f, 7f)
            }
        }
        c.restore()
    }

    override fun setAlpha(alpha: Int) { alphaValue = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { p.colorFilter = colorFilter }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}


/**
 * DECISION (owner icon): the SIM badge. A small card with its top-right corner cut off, filled with that SIM's colour,
 * and the slot number (1 or 2) in white. It is used on Recent rows and on Contacts rows instead of the words "SIM 1"
 * and "SIM 2".
 */
class SimBadgeDrawable(private val slot: Int, color: Int) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val number = Paint(Paint.ANTI_ALIAS_FLAG)
    private val card = Path()

    init {
        fill.color = color
        number.color = Color.WHITE
        number.typeface = android.graphics.Typeface.DEFAULT_BOLD
        number.textAlign = Paint.Align.CENTER
    }

    override fun draw(c: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        card.reset()
        card.moveTo(b.left.toFloat(), b.top.toFloat())
        card.lineTo(b.left + w * 0.6f, b.top.toFloat())
        card.lineTo(b.left + w, b.top + h * 0.3f)           // the cut corner
        card.lineTo(b.left + w, b.top + h)
        card.lineTo(b.left.toFloat(), b.top + h)
        card.close()
        fill.pathEffect = android.graphics.CornerPathEffect(w * 0.14f)
        c.drawPath(card, fill)
        number.textSize = h * 0.62f
        c.drawText(slot.toString(), b.left + w / 2f, b.top + h * 0.76f, number)
    }

    override fun setAlpha(alpha: Int) { fill.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { fill.colorFilter = colorFilter }
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
