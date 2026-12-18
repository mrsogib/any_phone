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

/**
 * WHAT: the handset shape of the app icon (res/drawable/ic_launcher_foreground.xml uses the same outline).
 * WHY:  [OWNER] "whenever a phone icon is needed, take it from the app icon, resize and rotate it". So the call buttons,
 *       the answer / decline / end buttons and the post-call buttons all draw THIS one outline (a filled shape on a
 *       24 x 24 grid) instead of a hand-made line drawing. Rotating it 135 degrees gives the hung-up handset.
 * HOW:  the outline is stored as SVG path text and turned into an Android Path once ([parseSvgPath]). The path text is
 *       the standard Material "call" glyph, so it renders crisply at any size (it is drawn as a shape, not a bitmap).
 */
private const val HANDSET_PATH =
    "M6.62,10.79c1.44,2.83 3.76,5.14 6.59,6.59l2.2,-2.2c0.27,-0.27 0.67,-0.36 1.02,-0.24 1.12,0.37 2.33,0.57 3.57,0.57 " +
        "0.55,0 1,0.45 1,1V20c0,0.55 -0.45,1 -1,1 -9.39,0 -17,-7.61 -17,-17 0,-0.55 0.45,-1 1,-1h3.5c0.55,0 1,0.45 1,1 " +
        "0,1.25 0.2,2.45 0.57,3.57 0.11,0.35 0.03,0.74 -0.25,1.02l-2.2,2.2z"

/**
 * A very small SVG-path reader: understands M m L l H h V v C c Z z, which is all the handset outline uses.
 * Numbers after a command repeat that command (as SVG allows), e.g. "c a,b c,d e,f g,h i,j k,l" is two curves.
 */
private fun parseSvgPath(d: String): Path {
    val path = Path()
    val tokens = Regex("[MmLlHhVvCcZz]|-?\\d*\\.?\\d+").findAll(d).map { it.value }.toList()
    var i = 0
    var cmd = ' '
    var cx = 0f
    var cy = 0f          // current point
    var sx = 0f
    var sy = 0f          // start of the current sub-path (where Z returns to)
    fun num(): Float = tokens[i++].toFloat()
    while (i < tokens.size) {
        val t = tokens[i]
        if (t[0].isLetter()) {
            cmd = t[0]
            i++
            if (cmd == 'Z' || cmd == 'z') {
                path.close()
                cx = sx
                cy = sy
                continue
            }
        }
        when (cmd) {
            'M', 'm' -> {
                val x = num(); val y = num()
                if (cmd == 'm') { cx += x; cy += y } else { cx = x; cy = y }
                path.moveTo(cx, cy)
                sx = cx; sy = cy
                cmd = if (cmd == 'm') 'l' else 'L'       // extra pairs after a move are line-to's
            }
            'L', 'l' -> {
                val x = num(); val y = num()
                if (cmd == 'l') { cx += x; cy += y } else { cx = x; cy = y }
                path.lineTo(cx, cy)
            }
            'H', 'h' -> { val x = num(); cx = if (cmd == 'h') cx + x else x; path.lineTo(cx, cy) }
            'V', 'v' -> { val y = num(); cy = if (cmd == 'v') cy + y else y; path.lineTo(cx, cy) }
            'C', 'c' -> {
                val rel = cmd == 'c'
                val x1 = num() + (if (rel) cx else 0f); val y1 = num() + (if (rel) cy else 0f)
                val x2 = num() + (if (rel) cx else 0f); val y2 = num() + (if (rel) cy else 0f)
                val x = num() + (if (rel) cx else 0f); val y = num() + (if (rel) cy else 0f)
                path.cubicTo(x1, y1, x2, y2, x, y)
                cx = x; cy = y
            }
            else -> i++                                   // unknown token: skip it instead of looping forever
        }
    }
    return path
}

private val HANDSET: Path by lazy { parseSvgPath(HANDSET_PATH) }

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
    private val rot: Float = 0f,
    /** Optical nudge of the handset (icon units, up and to the right). CallCircle sets its own centring and passes 0. */
    private val handsetShift: Float = 1.3f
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
        when (kind) {
            // DECISION (owner, second round): the call-type icons are ARROWS ONLY, with no handset. Dialed points up-right
            // (away from me), received points down-left (towards me). A missed call has its own bent-arrow shape (below).
            Ic.DIALED -> {
                p.strokeWidth = 2.2f
                line(6f, 18f, 18f, 6f); line(9f, 6f, 18f, 6f); line(18f, 6f, 18f, 15f)
            }
            Ic.RECEIVED -> {
                p.strokeWidth = 2.2f
                line(18f, 6f, 6f, 18f); line(6f, 9f, 6f, 18f); line(6f, 18f, 15f, 18f)
            }
            // [OWNER] missed call: an arrow comes in going down-left, bends 90 degrees at the corner and goes up-left; the
            // arrow head is on the SECOND arm only. (The row paints it red.)
            Ic.MISSED -> {
                p.strokeWidth = 2.2f
                line(20f, 6f, 12f, 14f); line(12f, 14f, 4f, 6f)
                line(4f, 6f, 10f, 6f); line(4f, 6f, 4f, 12f)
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
            // DECISION: the handset of the app icon, filled. The outline's weight sits towards the bottom-left, so it is
            // nudged up and to the right a little (optical centring): in a round button it then looks centred, not just
            // measured centred. (The shift happens before any rotation, so the hung-up handset is centred the same way.)
            Ic.PHONE -> {
                fill()
                c.translate(handsetShift, -handsetShift)
                c.drawPath(HANDSET, p)
                stroke()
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
