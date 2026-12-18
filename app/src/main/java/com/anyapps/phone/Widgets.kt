/*
 * File: Widgets.kt
 * WHAT: The reusable building blocks of the screens: text/shape helpers, round call buttons,
 *       contact photo circle, the swipe-to-call list rows (contacts and recent), day headings,
 *       the A-Z side bar, the keypad grid and a small list adapter.
 * WHY:  The app has no UI library, so these few classes replace what a library would normally give.
 *       Rows are recycled (reused while scrolling) so very long contact lists and call logs stay smooth.
 * TAGS: [OWNER] swipe-to-call in any direction, 2-3 line rows with info on the right, photos in lists,
 *             day headings, A-Z bar, copy name/number by long-press, select several then delete.
 *       [COMMON] adapter, buttons, keypad grid.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): BaseAdapter, Bitmap, BitmapFactory, CallLog, Canvas, Color, ColorDrawable, ContactsContract, ContentUris, Context, FrameLayout, GestureDetector, GradientDrawable, Gravity, ImageView, LinearLayout, LruCache, MotionEvent, Paint, Path, RectF, StateListDrawable, TextView, Typeface, View, ViewConfiguration, ViewGroup

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.provider.CallLog
import android.provider.ContactsContract
import android.util.LruCache
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

const val MP = ViewGroup.LayoutParams.MATCH_PARENT
const val WP = ViewGroup.LayoutParams.WRAP_CONTENT

// ---------------------------------------------------------------------------------------------
// Small helpers
// ---------------------------------------------------------------------------------------------

fun Context.tv(text: CharSequence, sp: Float, color: Int, bold: Boolean = false): TextView {
    val t = TextView(this)
    t.text = text
    t.textSize = sp
    t.setTextColor(color)
    if (bold) t.typeface = Typeface.DEFAULT_BOLD
    return t
}

fun circleBg(color: Int): GradientDrawable {
    val g = GradientDrawable()
    g.shape = GradientDrawable.OVAL
    g.setColor(color)
    return g
}

fun Context.pillBg(color: Int, radiusDp: Int): GradientDrawable {
    val g = GradientDrawable()
    g.cornerRadius = dp(radiusDp).toFloat()
    g.setColor(color)
    return g
}

fun Context.textBtn(text: String, color: Int, onClick: () -> Unit): TextView {
    val t = tv(text, 15f, color, true)
    t.setPadding(dp(14), dp(10), dp(14), dp(10))
    t.setOnClickListener { onClick() }
    return t
}

/** Background that shows a soft highlight while pressed (a simple stand-in for a ripple). */
fun pressBg(): StateListDrawable {
    val d = StateListDrawable()
    d.addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(Pal.chip))
    d.addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
    return d
}

// DECISION: the avatar circle shows the first name's initial only (owner request). Works for Bangla letters too.
fun initialsOf(name: String): String {
    val parts = name.trim().split(" ").filter { it.isNotEmpty() }
    val first = parts.firstOrNull()?.firstOrNull { it.isLetterOrDigit() }
    val second: Char? = null          // [OWNER] first-name initial only
    if (first == null) return "#"
    return if (second != null) "$first$second".uppercase() else first.toString().uppercase()
}

fun colorFor(name: String): Int {
    val palette = intArrayOf(0xFF5C6BC0.toInt(), 0xFF26A69A.toInt(), 0xFFEF6C00.toInt(), 0xFF8E24AA.toInt(),
        0xFF00897B.toInt(), 0xFFC2185B.toInt(), 0xFF3949AB.toInt(), 0xFF6D4C41.toInt())
    return palette[(name.hashCode() and 0x7fffffff) % palette.size]
}

// ---------------------------------------------------------------------------------------------
// Round button with a caption (used on the in-call screen)
// ---------------------------------------------------------------------------------------------

/**
 * WHAT: a circle with an icon and a small caption under it; can show an "on" state.
 * WHY:  the in-call screen needs mute / speaker / keypad / note toggles and big answer / end buttons.
 */
class RoundBtn(
    ctx: Context,
    private val kind: Ic,
    caption: String,
    private val baseColor: Int,
    private val sizeDp: Int = 64,
    private val rot: Float = 0f
) : LinearLayout(ctx) {

    private val circle = FrameLayout(ctx)
    private val icon = ImageView(ctx)

    var on: Boolean = false
        set(v) {
            field = v
            paint()
        }
    var slash: Boolean = false
        set(v) {
            field = v
            paint()
        }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        circle.addView(icon, FrameLayout.LayoutParams(ctx.dp(sizeDp / 2), ctx.dp(sizeDp / 2), Gravity.CENTER))
        addView(circle, LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp)))
        if (caption.isNotEmpty()) {
            val cap = ctx.tv(caption, 12f, Pal.dim)
            cap.gravity = Gravity.CENTER
            val lp = LinearLayout.LayoutParams(WP, WP)
            lp.topMargin = ctx.dp(6)
            addView(cap, lp)
        }
        paint()
    }

    private fun paint() {
        val bg = if (on) Pal.text else baseColor
        val fg = if (on) Pal.bg else if (baseColor == Pal.chip) Pal.text else Color.WHITE
        circle.background = circleBg(bg)
        icon.setImageDrawable(IconDrawable(kind, fg, slash, rot))
    }
}

// ---------------------------------------------------------------------------------------------
// Contact photos
// ---------------------------------------------------------------------------------------------

/**
 * WHAT: loads contact photos in the background and keeps recent ones in memory.
 * WHY:  [OWNER] photos in the lists. Decoding photos on the main thread would make scrolling jerky,
 *       so they load quietly and pop in; until then (or if there is none) initials are shown.
 */
object Avatars {
    private val cache = LruCache<Long, Bitmap>(120)
    private val missing = HashSet<Long>()

    /** A full-size photo for the contact page (not cached: it is shown once, and full-size pictures are heavy). */
    fun big(contactId: Long, done: (Bitmap?) -> Unit) {
        Bg.run {
            var bmp: Bitmap? = null
            try {
                val uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
                ContactsContract.Contacts.openContactPhotoInputStream(App.instance.contentResolver, uri, true)?.use {
                    val o = BitmapFactory.Options()
                    o.inSampleSize = 1
                    bmp = BitmapFactory.decodeStream(it, null, o)
                }
            } catch (e: Exception) {
                bmp = null
            }
            val b = bmp
            Bg.main { done(b) }
        }
    }

    fun get(contactId: Long, done: (Bitmap?) -> Unit) {
        val hit = cache.get(contactId)
        if (hit != null) { done(hit); return }
        val none = synchronized(missing) { contactId in missing }
        if (none) { done(null); return }
        Bg.run {
            var bmp: Bitmap? = null
            try {
                val uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
                val st = ContactsContract.Contacts.openContactPhotoInputStream(App.instance.contentResolver, uri, false)
                if (st != null) st.use { bmp = BitmapFactory.decodeStream(it) }
            } catch (e: Exception) {
                bmp = null
            }
            val b = bmp
            if (b != null) cache.put(contactId, b) else synchronized(missing) { missing.add(contactId) }
            Bg.main { done(b) }
        }
    }

    fun clear() {
        cache.evictAll()
        synchronized(missing) { missing.clear() }
    }
}

/** A round picture: the contact's photo if there is one, otherwise coloured initials. */
class AvatarView(ctx: Context, private val sizeDp: Int = 44) : View(ctx) {
    private var bmp: Bitmap? = null
    private var initials = "#"
    private var bgc = Color.GRAY
    private var key = 0L
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tick = IconDrawable(Ic.CHECK, Color.WHITE)

    /** True while the row is ticked in "select several" mode. */
    var checked = false
        set(v) {
            field = v
            invalidate()
        }

    init {
        textPaint.color = Color.WHITE
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.DEFAULT_BOLD
    }

    /** [big] asks for the full-size photo (contact page); lists use the small cached one. */
    fun bind(name: String, contactId: Long, big: Boolean = false) {
        initials = initialsOf(name)
        bgc = colorFor(name)
        bmp = null
        key = contactId
        invalidate()
        if (contactId > 0) {
            (if (big) Avatars::big else Avatars::get)(contactId) { b ->
                if (key == contactId && b != null) {
                    bmp = b
                    invalidate()
                }
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(dp(sizeDp), dp(sizeDp))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.color = if (checked) Pal.accent else bgc
        canvas.drawCircle(w / 2, h / 2, w / 2, paint)
        val b = bmp
        if (checked) {
            tick.setBounds((w * 0.25f).toInt(), (h * 0.25f).toInt(), (w * 0.75f).toInt(), (h * 0.75f).toInt())
            tick.draw(canvas)
        } else if (b != null) {
            val path = Path()
            path.addCircle(w / 2, h / 2, w / 2, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(path)
            canvas.drawBitmap(b, null, RectF(0f, 0f, w, h), paint)
            canvas.restore()
        } else {
            textPaint.textSize = h * 0.38f
            canvas.drawText(initials, w / 2, h / 2 - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// List rows
// ---------------------------------------------------------------------------------------------

/** What a row can ask the screen to do. MainActivity implements this. */
interface RowActions {
    fun callNumber(number: String)
    fun personMenu(p: Person)
    fun recentTap(r: CallRow)
    fun recentLong(r: CallRow)
    fun copy(text: String, what: String)
    fun selecting(): Boolean
    fun isSelected(r: CallRow): Boolean
    /** [OWNER] select-several for CONTACTS (copy / move between sources). */
    fun selectingPeople(): Boolean
    fun isPersonSelected(p: Person): Boolean
    fun personTap(p: Person)          // while selecting: ticks / unticks; otherwise opens the options sheet
    fun personSelect(p: Person)       // long-press on the round picture: starts select-several
}

/**
 * WHAT: a list row that reacts to tap, long-press and a sideways swipe.
 * WHY:  [OWNER] "swipe in any direction calls normally". A swipe past ~30% of the row width places the call
 *       (using the SIM mode from Settings); a shorter swipe springs back. The green strip behind the row
 *       and the word "Call" show what the swipe will do.
 */
abstract class SwipeRow(ctx: Context) : FrameLayout(ctx) {
    protected val body = LinearLayout(ctx)
    private val hintL = ctx.tv("Call", 16f, Color.WHITE, true)
    private val hintR = ctx.tv("Call", 16f, Color.WHITE, true)
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var x0 = 0f
    private var y0 = 0f
    private var swiping = false

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            onTap()
            return true
        }
        override fun onLongPress(e: MotionEvent) {
            onLong(e.x, e.y)
        }
    })

    init {
        setBackgroundColor(Pal.green)
        hintL.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        hintR.gravity = Gravity.CENTER_VERTICAL or Gravity.END
        hintL.setPadding(ctx.dp(20), 0, ctx.dp(20), 0)
        hintR.setPadding(ctx.dp(20), 0, ctx.dp(20), 0)
        hintL.alpha = 0f
        hintR.alpha = 0f
        body.orientation = LinearLayout.HORIZONTAL
        body.gravity = Gravity.CENTER_VERTICAL
        body.setPadding(ctx.dp(16), ctx.dp(10), ctx.dp(16), ctx.dp(10))
        body.setBackgroundColor(Pal.bg)
        addView(hintL, FrameLayout.LayoutParams(MP, MP))
        addView(hintR, FrameLayout.LayoutParams(MP, MP))
        addView(body, FrameLayout.LayoutParams(MP, WP))
        body.setOnTouchListener { v, e -> touch(v, e) }
    }

    abstract fun onTap()
    /** Long-press at [x], [y] measured inside the row's body. */
    abstract fun onLong(x: Float, y: Float)
    abstract fun onSwipe()
    /** Rows can refuse swipes (for example while "select several" mode is active). */
    open fun swipeAllowed(): Boolean = true

    protected fun resetSwipe() {
        body.animate().cancel()
        body.translationX = 0f
        hintL.alpha = 0f
        hintR.alpha = 0f
    }

    private fun touch(v: View, e: MotionEvent): Boolean {
        gestures.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.rawX
                y0 = e.rawY
                swiping = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - x0
                val dy = e.rawY - y0
                if (!swiping && swipeAllowed() && abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.5f) {
                    swiping = true
                    // stop the list from scrolling sideways-vertical while the row is being swiped
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (swiping) {
                    v.translationX = dx
                    hintL.alpha = if (dx > 0) 1f else 0f
                    hintR.alpha = if (dx < 0) 1f else 0f
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val far = abs(v.translationX) > width * 0.30f
                val fire = swiping && e.actionMasked == MotionEvent.ACTION_UP && far
                v.animate().translationX(0f).setDuration(160).start()
                hintL.animate().alpha(0f).setDuration(160).start()
                hintR.animate().alpha(0f).setDuration(160).start()
                swiping = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (fire) onSwipe()
            }
        }
        return true
    }
}

/**
 * Contacts / Favourites row.
 * [OWNER] 2 lines: name, number. Right side: where the contact comes from (Google, WhatsApp, SIM 1...).
 * Tap = options menu. Long-press the name = copy name, long-press the number = copy number. Swipe = call.
 */
class PersonRow(ctx: Context, private val act: RowActions) : SwipeRow(ctx) {
    var person: Person? = null
    private val av = AvatarView(ctx, 54)
    private val col = LinearLayout(ctx)
    private val name = ctx.tv("", 17f, Pal.text)   // DECISION: thin (not bold) row text, owner request
    private val num = ctx.tv("", 14f, Pal.dim)
    private val src = ctx.tv("", 12f, Pal.dim)

    init {
        col.orientation = LinearLayout.VERTICAL
        name.maxLines = 1
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        num.maxLines = 1
        col.addView(name, LinearLayout.LayoutParams(MP, WP))
        col.addView(num, LinearLayout.LayoutParams(MP, WP))
        src.background = ctx.pillBg(Pal.chip, 10)
        src.setPadding(ctx.dp(8), ctx.dp(2), ctx.dp(8), ctx.dp(2))
        body.addView(av, LinearLayout.LayoutParams(ctx.dp(54), ctx.dp(54)))
        val lp = LinearLayout.LayoutParams(0, WP, 1f)
        lp.leftMargin = ctx.dp(14)
        lp.rightMargin = ctx.dp(8)
        body.addView(col, lp)
        body.addView(src, LinearLayout.LayoutParams(WP, WP))
    }

    fun bind(p: Person) {
        person = p
        resetSwipe()
        av.bind(p.name, p.contactId)
        // DECISION: a favourite shows a star after its name (owner request); the source is shown only on the right.
        name.text = p.name + (if (p.starred) "  \u2605" else "")
        val extra = if (p.numbers.size > 1) "  +${p.numbers.size - 1}" else ""
        num.text = p.primaryNumber + extra
        // DECISION: the tag for SIM 1 and SIM 2 is the SIM badge icon, the same as on Recent rows. Other sources keep a text tag.
        val simSlot = when (p.source) { "SIM 1" -> 1; "SIM 2" -> 2; else -> 0 }
        if (simSlot > 0) {
            src.text = ""
            src.background = null
            src.setCompoundDrawables(simBadge(context, simSlot), null, null, null)
        } else {
            src.text = p.source
            src.background = context.pillBg(Pal.chip, 10)
            src.setCompoundDrawables(null, null, null, null)
        }
        src.visibility = if (simSlot == 0 && p.source.isEmpty()) GONE else VISIBLE     // a call-history number has no source tag
        // DECISION: group names go on the number line (Recent rows have no group or favourite marks).
        val groupNames = Groups.namesFor(p.contactId)
        if (groupNames.isNotEmpty()) num.text = num.text.toString() + "  \u00B7  " + groupNames.joinToString(", ")
        // select-several for contacts: a ticked row shows the tick on its picture and the selected colour
        val sel = act.isPersonSelected(p)
        av.checked = sel
        body.setBackgroundColor(if (sel) Pal.sel else Pal.bg)
    }

    override fun onTap() { person?.let { act.personTap(it) } }

    /**
     * DECISION: long-press on the ROUND PICTURE starts select-several (to copy / move contacts between sources); long-press
     * on the name or the number keeps copying them, as before. While selecting, a long-press does nothing more.
     */
    override fun onLong(x: Float, y: Float) {
        val p = person ?: return
        if (act.selectingPeople()) return
        // [OWNER] picture OR the right fifth of the row = select; name = copy name; number = copy number
        if (x < av.right || x > body.width * 0.8f) { act.personSelect(p); return }
        if (y < col.top + name.bottom) act.copy(p.name, "Name") else act.copy(p.primaryNumber, "Number")
    }

    override fun swipeAllowed(): Boolean = !act.selectingPeople()

    override fun onSwipe() {
        val n = person?.primaryNumber.orEmpty()
        if (n.isNotEmpty()) act.callNumber(n)
    }
}

/**
 * Recent row.
 * [OWNER] 2 lines: name (with a count when calls are folded), number with a call-type icon.
 * Right side: time of the call and which SIM took it. Tap = options, long-press = select several, swipe = call back.
 */
class RecentRow(ctx: Context, private val act: RowActions) : SwipeRow(ctx) {
    var row: CallRow? = null
    private val av = AvatarView(ctx, 54)
    private val col = LinearLayout(ctx)
    private val name = ctx.tv("", 17f, Pal.text)   // DECISION: thin (not bold) row text, owner request
    private val num = ctx.tv("", 14f, Pal.dim)
    private val right = LinearLayout(ctx)
    private val time = ctx.tv("", 13f, Pal.dim)
    private val sim = ctx.tv("", 12f, Pal.dim)
    private val legs = LinearLayout(ctx)   // one line per call in the lot

    init {
        col.orientation = LinearLayout.VERTICAL
        name.maxLines = 1
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        num.maxLines = 1
        col.addView(name, LinearLayout.LayoutParams(MP, WP))
        col.addView(num, LinearLayout.LayoutParams(MP, WP))
        legs.orientation = LinearLayout.VERTICAL
        col.addView(legs, LinearLayout.LayoutParams(MP, WP))
        right.orientation = LinearLayout.VERTICAL
        right.gravity = Gravity.END
        right.addView(time, LinearLayout.LayoutParams(WP, WP))
        right.addView(sim, LinearLayout.LayoutParams(WP, WP))
        body.addView(av, LinearLayout.LayoutParams(ctx.dp(54), ctx.dp(54)))
        val lp = LinearLayout.LayoutParams(0, WP, 1f)
        lp.leftMargin = ctx.dp(14)
        lp.rightMargin = ctx.dp(8)
        body.addView(col, lp)
        body.addView(right, LinearLayout.LayoutParams(WP, WP))
    }

    fun bind(r: CallRow, selected: Boolean) {
        row = r
        resetSwipe()
        av.bind(r.name, r.contactId)
        av.checked = selected
        name.text = if (r.count > 1) "${r.name} (${r.count})" else r.name
        name.setTextColor(if (r.type == CallLog.Calls.MISSED_TYPE) Pal.red else Pal.text)
        val ic = IconDrawable(iconForType(r.type), colorForType(r.type))
        ic.setBounds(0, 0, dp(14), dp(14))
        num.setCompoundDrawables(ic, null, null, null)
        num.compoundDrawablePadding = dp(6)
        num.text = r.numberShown
        time.text = Fmt.time(r.date)
        legs.removeAllViews()   // [OWNER] per-call times are shown on the detail screen, not in the list
        // DECISION: the SIM is the badge icon (SIM 1 or SIM 2, in that SIM's colour). A SIM that is no longer in the
        // phone shows its full number as text. A blocked call also shows a red "Blocked" mark.
        val slot = when (r.sim) { "SIM 1" -> 1; "SIM 2" -> 2; else -> 0 }
        val mark = if (r.blocked) "Blocked" else ""
        sim.text = if (slot > 0) mark else listOf(mark, r.sim).filter { it.isNotEmpty() }.joinToString("  ")
        sim.setCompoundDrawables(if (slot > 0) simBadge(context, slot) else null, null, null, null)
        sim.compoundDrawablePadding = context.dp(4)
        sim.setTextColor(if (r.blocked) 0xFFD64545.toInt() else Pal.dim)
        sim.visibility = if (r.sim.isEmpty()) GONE else VISIBLE
        body.setBackgroundColor(if (selected) Pal.sel else Pal.bg)
    }

    override fun swipeAllowed(): Boolean = !act.selecting()

    override fun onTap() { row?.let { act.recentTap(it) } }

    /**
     * [OWNER] Same as the contact rows: long-press on the round picture or on the right fifth of the row selects (and, while
     * selecting, ticks / unticks); long-press on the name copies the name, on the number copies the number.
     */
    override fun onLong(x: Float, y: Float) {
        val r = row ?: return
        if (act.selecting() || x < av.right || x > body.width * 0.8f) { act.recentLong(r); return }
        if (y < col.top + name.bottom) act.copy(r.name, "Name") else act.copy(r.number, "Number")
    }

    override fun onSwipe() {
        val n = row?.number.orEmpty()
        if (n.isNotEmpty()) act.callNumber(n)
    }

    companion object {
        fun iconForType(t: Int): Ic = when (t) {
            CallLog.Calls.OUTGOING_TYPE -> Ic.DIALED
            CallLog.Calls.INCOMING_TYPE -> Ic.RECEIVED
            CallLog.Calls.MISSED_TYPE -> Ic.MISSED
            CallLog.Calls.REJECTED_TYPE -> Ic.REJECTED
            else -> Ic.ALL
        }

        fun colorForType(t: Int): Int = when (t) {
            CallLog.Calls.INCOMING_TYPE -> Pal.green
            CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> Pal.red
            else -> Pal.dim
        }
    }
}

/** [OWNER] The "Today / Yesterday / Mon, 8 Dec 2026" heading row. */
class HeaderRow(ctx: Context) : TextView(ctx) {
    init {
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Pal.dim)
        setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(6))
        setBackgroundColor(Pal.bg)
    }

    fun bind(h: DayHeader) {
        text = h.label
    }
}

// ---------------------------------------------------------------------------------------------
// List adapter and A-Z bar
// ---------------------------------------------------------------------------------------------

/**
 * WHAT: one adapter for every list in the app. The screen says which row type an item needs, how to
 *       create it and how to fill it. [COMMON]
 */
class ItemsAdapter(
    private val types: Int,
    private val typeOf: (Any) -> Int,
    private val make: (Int) -> View,
    private val bind: (View, Any) -> Unit
) : BaseAdapter() {
    var items: List<Any> = emptyList()
        private set

    fun set(l: List<Any>) {
        items = l
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size
    override fun getItem(position: Int): Any = items[position]
    override fun getItemId(position: Int): Long = position.toLong()
    override fun getViewTypeCount(): Int = types
    override fun getItemViewType(position: Int): Int = typeOf(items[position])

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val item = items[position]
        val v = convertView ?: make(typeOf(item))
        bind(v, item)
        return v
    }
}

/**
 * [OWNER] The letter strip on the right of the contact list.
 * Shows only letters that have contacts: English first, then Bangla. Touch or drag to jump to a letter.
 *
 * DECISION [OWNER] (one rule, no special cases): the strip starts a quarter of the way down and its letters are spread DOWN to
 * close to the bottom edge, each letter getting an equal share of the room, 14 dp at least and 26 dp at most. With many
 * letters the start moves UP just as far as needed to keep 14 dp each (it never jumps); with very many it uses the whole
 * height. BUG FIXED: before there were two layouts (fixed cells, or weighted cells) and a change from one to the other made
 * the strip look cramped one time and spaced the next. There is now one calculation, [relayout], and one place that sets the
 * cell sizes.
 */
class LetterBar(ctx: Context, private val onPick: (Char) -> Unit) : LinearLayout(ctx) {
    private val appCtx = ctx
    private var letters: List<Char> = emptyList()
    private var contentH = 1             // pixel height the letters really occupy, used to map a touch to a letter
    private var topPad = 0               // pixels above the first letter

    init { orientation = VERTICAL }

    fun setLetters(present: Collection<Char>) {
        val next = present.distinct().sortedWith(compareBy<Char>({ it !in 'A'..'Z' }, { it }))
        if (next == letters && childCount == next.size) return        // nothing changed: keep the layout as it is
        letters = next
        removeAllViews()
        for (ch in letters) {
            val t = appCtx.tv(ch.toString(), 11f, Pal.dim, true)
            t.gravity = Gravity.CENTER
            addView(t, LinearLayout.LayoutParams(MP, WP))
        }
        relayout()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        relayout()
    }

    /**
     * The one calculation of where the letters go.
     * DECISION [OWNER]: the letters live in the LOWER part of the screen: they end close to the bottom of the list (just above the
     * tab rows) and may reach up to one third of the screen's height, counted from the top of the screen. Inside that room
     * each letter gets an equal share, 14 dp at least and 30 dp at most; the group is anchored to the bottom, so a few letters
     * sit low and many letters fill the room upward.
     */
    private fun relayout() {
        val avail = height
        if (avail <= 0 || letters.isEmpty()) return
        val n = letters.size
        val minCell = appCtx.dp(14)
        val maxCell = appCtx.dp(30)
        val bottom = appCtx.dp(10)                               // the column ends close to, not on, the bottom edge
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val limitTop = (appCtx.resources.displayMetrics.heightPixels / 3 - loc[1]).coerceIn(0, avail)   // the highest point allowed, in this view's own coordinates
        val room = (avail - bottom - limitTop).coerceAtLeast(1)
        val cell = (room / n).coerceIn(minCell, maxCell).let { if (it * n > avail - bottom) (avail - bottom) / n else it }
        contentH = cell * n
        topPad = (avail - bottom - contentH).coerceAtLeast(0)
        for (i in 0 until childCount) {
            val lp = getChildAt(i).layoutParams as LinearLayout.LayoutParams
            if (lp.height != cell) { lp.height = cell; getChildAt(i).layoutParams = lp }
            (getChildAt(i) as? TextView)?.textSize = if (cell < appCtx.dp(13)) 9f else 11f
        }
        if (paddingTop != topPad) setPadding(0, topPad, 0, 0)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        if (letters.isNotEmpty() && (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE)) {
            val i = ((e.y - topPad) / contentH * letters.size).toInt().coerceIn(0, letters.size - 1)
            onPick(letters[i])
        }
        return true
    }
}

/**
 * DECISION (owner design): a round call button. Picture a square inside the circle. The handset icon fills it, with its
 * two ends touching two corners (top-left and bottom-right), and the SIM number sits in the fourth corner (top-right).
 * The exact-call button on the right has no number. The three buttons share this shape and differ only by colour.
 */
class CallCircle(
    ctx: Context,
    private val fillColor: Int,
    private val label: String,
    iconColor: Int = android.graphics.Color.WHITE,
    /**
     * [OWNER] The quiet "exact call" button has no number, but it must look like the SIM buttons: the same handset size at the same
     * place. When set, the space a number would take is reserved (nothing is drawn there) so the handset lands exactly where it
     * does on the SIM buttons.
     */
    private val reserveNumberSpace: Boolean = false
) : View(ctx) {
    private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val numberPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val handset = IconDrawable(Ic.PHONE, iconColor, false, 0f, 0f)   // no built-in nudge: the group is centred below

    init {
        isClickable = true
        numberPaint.color = iconColor
        numberPaint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        numberPaint.textAlign = android.graphics.Paint.Align.CENTER
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    /**
     * DECISION [OWNER]: handset and SIM number form ONE group (a "holder"), and the group is centred in the circle. The number sits
     * up and to the right of the handset with a clear gap between them (diagonally), not touching it. The group's bounding box is
     * worked out from the real handset square and the measured number, then moved so the box centre is the circle centre.
     */
    override fun onDraw(canvas: android.graphics.Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val size = minOf(w, h)
        fill.color = fillColor
        fill.alpha = if (isPressed) 190 else 255
        canvas.drawCircle(w / 2, h / 2, size / 2, fill)

        val hasNumber = label.isNotEmpty() || reserveNumberSpace
        val side = size * (if (hasNumber) 0.38f else 0.46f)            // handset square
        if (!hasNumber) {
            val l = (w - side) / 2
            val t = (h - side) / 2
            handset.setBounds(l.toInt(), t.toInt(), (l + side).toInt(), (t + side).toInt())
            handset.draw(canvas)
            return
        }
        numberPaint.textSize = size * 0.24f
        val txt = if (label.isNotEmpty()) label else "1"
        val tw = numberPaint.measureText(txt)
        val th = numberPaint.descent() - numberPaint.ascent()
        val gap = size * 0.05f                                          // the diagonal space between handset and number
        // number box: its bottom-left corner is [gap] right of and [gap] above the handset's top-right corner
        val numLeft = side + gap
        val numTop = -gap - th
        val boxL = 0f
        val boxR = numLeft + tw
        val boxT = numTop
        val boxB = side
        val dx = (w - (boxR - boxL)) / 2 - boxL                          // moves the group's box centre onto the circle centre
        val dy = (h - (boxB - boxT)) / 2 - boxT
        handset.setBounds(dx.toInt(), dy.toInt(), (dx + side).toInt(), (dy + side).toInt())
        handset.draw(canvas)
        if (label.isNotEmpty()) {
            val cx = dx + numLeft + tw / 2
            val baseline = dy + numTop - numberPaint.ascent()
            canvas.drawText(label, cx, baseline, numberPaint)
        }
    }
}

/** The SIM badge sized for a row: a small card with the slot number, in that SIM's colour. */
fun simBadge(ctx: Context, slot: Int): android.graphics.drawable.Drawable {
    val d = SimBadgeDrawable(slot, SimColors.forSlot(slot - 1))
    d.setBounds(0, 0, ctx.dp(15), ctx.dp(19))
    return d
}

// ---------------------------------------------------------------------------------------------
// Keypad grid (shared by the main keypad and the in-call keypad)
// ---------------------------------------------------------------------------------------------

/**
 * WHAT: the 4 x 3 key block (1-9, *, 0, #) with the small letters under each digit.
 * WHY:  the main keypad and the in-call keypad must look and behave the same, so they share this builder.
 * [onKey] gets the pressed key. Long-press on 0 sends "+" (usual phone behaviour).  [COMMON]
 */
fun Context.keyGrid(rowHeightDp: Int, onKey: (View, String) -> Unit): LinearLayout {
    // DECISION: each key shows its English letters, and the Bangla letters of the traditional feature-phone keypad
    // under them (the same ranges as T9.BANGLA_KEYS, which the search uses).
    val rows = listOf(
        listOf(Triple("1", "", "\u0982 \u0983 \u0981"), Triple("2", "ABC", "অ-ঋ"), Triple("3", "DEF", "এ-ঔ")),
        listOf(Triple("4", "GHI", "ক-ঙ"), Triple("5", "JKL", "চ-ঞ"), Triple("6", "MNO", "ট-ণ")),
        listOf(Triple("7", "PQRS", "ত-ন"), Triple("8", "TUV", "প-ম"), Triple("9", "WXYZ", "য-স")),
        listOf(Triple("*", "", ""), Triple("0", "+", "হ-ৎ"), Triple("#", "", ""))
    )
    val grid = LinearLayout(this)
    grid.orientation = LinearLayout.VERTICAL
    // DECISION: thin divider lines between the keys (owner request), and larger key text so it can be read at a glance.
    grid.addView(View(this).apply { setBackgroundColor(Pal.line) }, LinearLayout.LayoutParams(MP, 1))
    for (r in rows) {
        val line = LinearLayout(this)
        line.orientation = LinearLayout.HORIZONTAL
        for ((index, key) in r.withIndex()) {
            val (d, letters, bangla) = key
            val cell = LinearLayout(this)
            cell.orientation = LinearLayout.VERTICAL
            cell.gravity = Gravity.CENTER
            cell.background = pressBg()
            // DECISION [OWNER]: shorter keys, and the digit and the letters line sit a small, fixed distance apart. Android adds invisible padding above and below text by default; it is switched off so the
            // gaps are exactly the 1 dp margin below, and therefore even.
            fun line(t: String, sp: Float, color: Int, top: Int): TextView {
                val v = tv(t, sp, color)
                v.includeFontPadding = false
                cell.addView(v, LinearLayout.LayoutParams(WP, WP).apply { topMargin = dp(top) })
                return v
            }
            line(d, 28f, Pal.text, 0)
            // [OWNER] the English and the Bangla letters share ONE line, side by side with a thin bar between, so a key needs less height
            val both = listOf(letters, bangla).filter { it.isNotEmpty() }.joinToString("  |  ")
            if (both.isNotEmpty()) line(both, 11f, Pal.dim, 1)
            cell.setOnClickListener { onKey(it, d) }
            if (d == "0") cell.setOnLongClickListener { onKey(it, "+"); true }
            line.addView(cell, LinearLayout.LayoutParams(0, dp(rowHeightDp), 1f))
            if (index < r.size - 1) line.addView(View(this).apply { setBackgroundColor(Pal.line) }, LinearLayout.LayoutParams(1, dp(rowHeightDp)))
        }
        grid.addView(line, LinearLayout.LayoutParams(MP, WP))
        grid.addView(View(this).apply { setBackgroundColor(Pal.line) }, LinearLayout.LayoutParams(MP, 1))
    }
    return grid
}
