/*
 * File: MainActivity.kt
 * WHAT: The main screen. Header on top, the lists in the middle, and at the BOTTOM the icon-only sub-tab row
 *       and the two main tabs (Recent, Contacts). A floating keypad button sits on every tab.
 * WHY:  This is where the owner's layout decisions come together:
 *       - [OWNER] two main tabs, each with its own sub-tabs; every sub-tab can be switched off and re-ordered
 *         in Settings; sub-tabs are icons only; all of it sits at the bottom, within thumb reach.
 *       - [OWNER] Recent sub-tabs: All, Dialed, Connected, Received, Missed, Rejected.
 *       - [OWNER] Contacts sub-tabs: Contacts (with A-Z bar), Groups (Stage 2), Favourites.
 *       - [OWNER] the app opens on the tab used last time, or on a fixed tab chosen in Settings.
 *       - [OWNER] source filter icon in the Contacts header; search; swipe-to-call; select several then delete.
 *       - [OWNER] the floating keypad button is on every tab; Back closes the keypad (it has no close button).
 *       - [OWNER] digits typed on the in-call keypad reappear in the dial pad after the call.
 *       - [COMMON] it also answers "dial this number" requests from other apps (required for the default-phone-app role).
 * TAGS: [OWNER] and [COMMON] as marked inline.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): AlertDialog, Bundle, CallLog, ClipData, ClipboardManager, ContactsContract, ContentObserver, ContentUris, Context, EditText, Editable, FrameLayout, Gravity, Handler, ImageView, InputMethodManager, Intent, LinearLayout, ListView, Looper, Manifest, PackageManager, TextView, TextWatcher, Uri, View

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

class MainActivity : BaseActivity(), RowActions {

    private class Page(val root: FrameLayout, val list: ListView, val empty: TextView)

    // ---- views -------------------------------------------------------------------------------
    private lateinit var header: LinearLayout
    private lateinit var titleTv: TextView
    private lateinit var filterIcon: ImageView
    private lateinit var searchBar: EditText
    private lateinit var selBar: LinearLayout
    private lateinit var selCount: TextView
    private lateinit var subBar: LinearLayout
    private lateinit var navBar: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var recentPage: Page
    private lateinit var contactsPage: Page
    private lateinit var contactsRow: LinearLayout
    private lateinit var favPage: Page
    private lateinit var groupsView: TextView
    private lateinit var keypad: KeypadPanel
    private lateinit var bottomLine: View
    private var letterBar: LetterBar? = null
    private lateinit var searchIcon: View
    private lateinit var stickyDay: TextView
    private lateinit var fab: ImageView
    private val navIcons = ArrayList<ImageView>()
    private val navLabels = ArrayList<TextView>()

    // ---- state ---------------------------------------------------------------------------------
    private var mainTab = 0                    // 0 = Recent, 1 = Contacts
    private var recentSub = RecentTab.ALL
    private var contactSub = ContactTab.CONTACTS
    private var query = ""
    private var calls: List<CallLogRepo.Raw> = emptyList()
    private var currentRows: List<CallRow> = emptyList()
    private var selMode = false
    private val selected = LinkedHashSet<Long>()
    // [OWNER] select-several for CONTACTS (to copy / move them between sources): picked contact-entry ids
    private var pMode = false
    private val pSel = LinkedHashSet<Long>()
    private lateinit var recentBtns: List<View>   // select-bar buttons for Recent entries
    private lateinit var peopleBtns: List<View>   // select-bar buttons for contacts
    private var subBarWanted = true               // whether the sub-tab bar should show (false with only one sub-tab on)
    private var pendingDial: String? = null
    private var tabSig = ""

    private val ui = Handler(Looper.getMainLooper())
    private val reloadJob = Runnable { loadData() }
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            ui.removeCallbacks(reloadJob)
            ui.postDelayed(reloadJob, 500)       // wait for a burst of changes to finish
        }
    }

    private val recentAdapter = ItemsAdapter(
        2,
        { if (it is DayHeader) 0 else 1 },
        { t -> if (t == 0) HeaderRow(this) else RecentRow(this, this) },
        { v, item ->
            if (item is DayHeader) {
                (v as HeaderRow).bind(item)
            } else {
                val r = item as CallRow
                (v as RecentRow).bind(r, isSelected(r))
            }
        }
    )
    private val personAdapter = ItemsAdapter(
        1, { 0 }, { PersonRow(this, this) }, { v, item -> (v as PersonRow).bind(item as Person) }
    )
    private val favAdapter = ItemsAdapter(
        1, { 0 }, { PersonRow(this, this) }, { v, item -> (v as PersonRow).bind(item as Person) }
    )

    // ================================================================================================
    // Life cycle
    // ================================================================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restoreTabs()
        buildUi()
        handleIntent(intent)
        // [COMMON] first run: walk the owner through the permissions and the default-phone-app choice.
        if (!Setup.coreOk(this) && !Prefs.setupSkipped) startActivity(Intent(this, SetupActivity::class.java))
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
        applyPendingDial()
    }

    override fun onResume() {
        super.onResume()
        Dialogs.askSimNumbers(this)   // DECISION: a new or swapped SIM whose number cannot be read is asked about once
        val sig = Prefs.recentTabsRaw + "|" + Prefs.contactTabsRaw
        if (sig != tabSig) {          // tab on/off or order changed in Settings
            tabSig = sig
            buildSubBar()
            showPage()
        }
        loadData()
        val app = applicationContext
        Bg.run { Sims.record(app) }
        try {
            contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
            contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
        } catch (e: Exception) {
            // without permission the lists simply refresh when the screen is reopened
        }
        // [OWNER] digits typed during a call come back in the dial pad
        if (DialState.afterCall.isNotEmpty()) {
            keypad.open(DialState.afterCall)
            DialState.afterCall = ""
            updateFab()
        }
        applyPendingDial()
    }

    /**
     * [BUG FIXED] Coming back to the app with the dial pad open used to raise the phone's keyboard on top of the dial pad
     * (the number box is an input field, and the system restores the keyboard for the focused input when the window gets
     * focus again). The box no longer asks for a keyboard (see KeypadPanel), and this hides any keyboard that is up anyway.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::keypad.isInitialized && keypad.isOpen()) {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(window.decorView.windowToken, 0)
        }
    }

    override fun onPause() {
        super.onPause()
        contentResolver.unregisterContentObserver(observer)
        ui.removeCallbacks(reloadJob)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        loadData()
    }

    /**
     * [OWNER] Back closes, in this order: dial pad keys, the suggestion list, select-several mode, search box. The keypad has no
     * close button. The first Back hides the KEYS but leaves the suggestions on screen (when there are any); the next Back
     * hides them too. The typed number is kept either way, and the keypad button brings it back.
     */
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        when {
            keypad.isPadShown() -> keypad.collapse()
            keypad.isOpen() -> keypad.close()
            selMode || pMode -> exitSel()
            searchBar.visibility == View.VISIBLE -> toggleSearch()
            else -> super.onBackPressed()
        }
    }

    // ================================================================================================
    // Building the screen
    // ================================================================================================

    private fun restoreTabs() {
        if (Prefs.startMode == 0) {
            mainTab = Prefs.lastMain
            recentSub = Prefs.lastRecent
            contactSub = Prefs.lastContact
        } else {
            mainTab = Prefs.fixedMain
            recentSub = Prefs.fixedRecent
            contactSub = Prefs.fixedContact
        }
    }

    private fun headerIcon(kind: Ic, onClick: () -> Unit): ImageView {
        val v = ImageView(this)
        v.setImageDrawable(IconDrawable(kind, Pal.text))
        v.setPadding(dp(10), dp(10), dp(10), dp(10))
        v.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        v.setOnClickListener { onClick() }
        return v
    }

    private fun makePage(adapter: ItemsAdapter): Page {
        val root = FrameLayout(this)
        val list = ListView(this)
        // [OWNER] a thin divider line between list items
        list.divider = android.graphics.drawable.ColorDrawable(Pal.line)
        list.dividerHeight = 1
        list.adapter = adapter
        list.setBackgroundColor(Pal.bg)
        list.setSelector(android.R.color.transparent)
        root.addView(list, FrameLayout.LayoutParams(MP, MP))
        val empty = tv("", 15f, Pal.dim)
        empty.gravity = Gravity.CENTER
        empty.visibility = View.GONE
        root.addView(empty, FrameLayout.LayoutParams(MP, MP))
        return Page(root, list, empty)
    }

    private fun buildUi() {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setBackgroundColor(Pal.bg)

        // header: title + search + (contacts only) source filter + settings
        header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(20), dp(6), dp(8), dp(6))
        titleTv = tv("", 26f, Pal.text, true)
        header.addView(titleTv, LinearLayout.LayoutParams(0, WP, 1f))
        searchIcon = headerIcon(Ic.SEARCH) { toggleSearch() }
        header.addView(searchIcon)
        filterIcon = headerIcon(Ic.FILTER) {
            Dialogs.sources(this) {
                rebuildContacts()
                rebuildRecent()
            }
        }
        header.addView(filterIcon)
        header.addView(headerIcon(Ic.GEAR) { startActivity(Intent(this, SettingsActivity::class.java)) })
        col.addView(header, LinearLayout.LayoutParams(MP, WP))

        // DECISION (owner request): while Recent is scrolled, this thin line under the title names the day of the entry at
        // the top of the screen, so the date stays in view after its heading has scrolled away.
        stickyDay = tv("", 13f, Pal.dim, true)
        stickyDay.setPadding(dp(20), 0, dp(20), dp(4))
        stickyDay.visibility = View.GONE
        col.addView(stickyDay, LinearLayout.LayoutParams(MP, WP))

        // select-several bar (replaces the header while selecting)
        selBar = LinearLayout(this)
        selBar.orientation = LinearLayout.HORIZONTAL
        selBar.gravity = Gravity.CENTER_VERTICAL
        selBar.setBackgroundColor(Pal.sel)
        selBar.setPadding(dp(8), dp(8), dp(8), dp(8))
        selBar.visibility = View.GONE
        selBar.addView(selBtn("Cancel", Pal.dim) { exitSel() })
        selCount = tv("", 15f, Pal.text, true)
        selCount.gravity = Gravity.CENTER
        selBar.addView(selCount, LinearLayout.LayoutParams(0, WP, 1f))
        // Recent entries: All, Delete.  Contacts: All, Copy, Move, Delete.  (Only one of the two groups shows at a time.)
        val rAll = selBtn("All", Pal.accent) { selectAll() }
        val rDel = selBtn("Delete", Pal.red) { deleteSelected() }
        val pAll = selBtn("All", Pal.accent) { selectAllPeople() }
        val pCopy = selBtn("Copy", Pal.accent) { transferSelected(false) }
        val pMove = selBtn("Move", Pal.accent) { transferSelected(true) }
        val pDel = selBtn("Delete", Pal.red) { deletePeopleSelected() }
        for (v in listOf(rAll, rDel, pAll, pCopy, pMove, pDel)) selBar.addView(v)
        recentBtns = listOf(rAll, rDel)
        peopleBtns = listOf(pAll, pCopy, pMove, pDel)
        col.addView(selBar, LinearLayout.LayoutParams(MP, WP))

        // search box (hidden until the search icon is pressed)
        searchBar = EditText(this)
        searchBar.hint = "Search name or number"
        searchBar.setSingleLine(true)
        searchBar.setTextColor(Pal.text)
        searchBar.setHintTextColor(Pal.dim)
        searchBar.background = pillBg(Pal.surface, 22)
        searchBar.setPadding(dp(18), dp(10), dp(18), dp(10))
        searchBar.visibility = View.GONE
        searchBar.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty()
                rebuildContacts()
                rebuildRecent()
            }
        })
        val slp = LinearLayout.LayoutParams(MP, WP)
        slp.setMargins(dp(16), dp(2), dp(16), dp(6))
        col.addView(searchBar, slp)

        // content area: lists, floating keypad button, keypad panel
        content = FrameLayout(this)
        recentPage = makePage(recentAdapter)

        contactsPage = makePage(personAdapter)
        // DECISION: Contacts has no scroll bar, because the letter bar does that job. Recent gets a draggable slider
        // that is wider (Android 10+ lets us set the width) so it is easy to grab.
        contactsPage.list.isVerticalScrollBarEnabled = false
        contactsPage.list.isFastScrollEnabled = false
        recentPage.list.setOnScrollListener(object : android.widget.AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: android.widget.AbsListView, scrollState: Int) {}
            override fun onScroll(view: android.widget.AbsListView, first: Int, visible: Int, total: Int) = updateStickyDay(first)
        })
        recentPage.list.isFastScrollEnabled = true
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            recentPage.list.scrollBarSize = dp(12)
            recentPage.list.verticalScrollbarThumbDrawable = android.graphics.drawable.GradientDrawable().apply {
                setColor(Pal.dim)
                cornerRadius = dp(6).toFloat()
            }
        }
        contactsRow = LinearLayout(this)
        contactsRow.orientation = LinearLayout.HORIZONTAL
        contactsRow.addView(contactsPage.root, LinearLayout.LayoutParams(0, MP, 1f))
        val bar = LetterBar(this) { scrollToLetter(it) }
        letterBar = bar
        contactsRow.addView(bar, LinearLayout.LayoutParams(dp(24), MP))

        favPage = makePage(favAdapter)

        groupsView = tv("Groups arrive in Stage 2.\nSelf-made groups, kept in AnyApps/AnyPhone.", 15f, Pal.dim)
        groupsView.gravity = Gravity.CENTER

        content.addView(recentPage.root, FrameLayout.LayoutParams(MP, MP))
        content.addView(contactsRow, FrameLayout.LayoutParams(MP, MP))
        content.addView(favPage.root, FrameLayout.LayoutParams(MP, MP))
        content.addView(groupsView, FrameLayout.LayoutParams(MP, MP))

        // [OWNER] floating keypad button, present on every tab
        fab = ImageView(this)
        fab.setImageDrawable(IconDrawable(Ic.KEYPAD, android.graphics.Color.WHITE))
        fab.setPadding(dp(16), dp(16), dp(16), dp(16))
        fab.background = circleBg(Pal.accent)
        fab.elevation = dp(6).toFloat()
        fab.setOnClickListener {
            keypad.open(null)
            updateFab()
        }
        val flp = FrameLayout.LayoutParams(dp(60), dp(60), Gravity.BOTTOM or Gravity.END)
        flp.setMargins(0, 0, dp(18), dp(18))
        content.addView(fab, flp)

        keypad = KeypadPanel(this, this)
        keypad.onChange = { updateFab() }
        content.addView(keypad, FrameLayout.LayoutParams(MP, MP))

        col.addView(content, LinearLayout.LayoutParams(MP, 0, 1f))

        // [OWNER] bottom: sub-tab icons above the two main tabs
        subBar = LinearLayout(this)
        subBar.orientation = LinearLayout.HORIZONTAL
        subBar.setBackgroundColor(Pal.bg)
        col.addView(subBar, LinearLayout.LayoutParams(MP, WP))

        bottomLine = View(this)
        bottomLine.setBackgroundColor(Pal.line)
        col.addView(bottomLine, LinearLayout.LayoutParams(MP, 1))

        navBar = LinearLayout(this)
        navBar.orientation = LinearLayout.HORIZONTAL
        navBar.setBackgroundColor(Pal.bg)
        navBar.addView(navItem(Ic.ALL, "Recent", 0), LinearLayout.LayoutParams(0, WP, 1f))
        navBar.addView(navItem(Ic.PERSON, "Contacts", 1), LinearLayout.LayoutParams(0, WP, 1f))
        col.addView(navBar, LinearLayout.LayoutParams(MP, WP))

        setContentView(col)
        tabSig = Prefs.recentTabsRaw + "|" + Prefs.contactTabsRaw
        buildSubBar()
        showPage()
    }

    private fun navItem(kind: Ic, label: String, index: Int): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.setPadding(0, dp(12), 0, dp(14))     // [OWNER] a taller bottom tab row
        val iv = ImageView(this)
        iv.setImageDrawable(IconDrawable(kind, Pal.dim))
        box.addView(iv, LinearLayout.LayoutParams(dp(26), dp(26)))
        val t = tv(label, 12f, Pal.dim, true)
        t.gravity = Gravity.CENTER
        // DECISION: the bottom bar shows icons only (owner request). The label view stays off screen so the colour code is unchanged.
        box.setOnClickListener { selectMain(index) }
        navIcons.add(iv)
        navLabels.add(t)
        return box
    }

    private fun paintNav() {
        val kinds = listOf(Ic.ALL, Ic.PERSON)
        for (i in 0..1) {
            val c = if (i == mainTab) Pal.accent else Pal.dim
            navIcons[i].setImageDrawable(IconDrawable(kinds[i], c))
            navLabels[i].setTextColor(c)
        }
    }

    private fun iconFor(id: Int): Ic {
        return if (mainTab == 0) {
            when (id) {
                RecentTab.DIALED -> Ic.DIALED
                RecentTab.CONNECTED -> Ic.CONNECTED
                RecentTab.RECEIVED -> Ic.RECEIVED
                RecentTab.MISSED -> Ic.MISSED
                RecentTab.REJECTED -> Ic.REJECTED
                else -> Ic.ALL
            }
        } else {
            when (id) {
                ContactTab.GROUPS -> Ic.GROUP
                ContactTab.FAVOURITES -> Ic.STAR
                else -> Ic.PERSON
            }
        }
    }

    /** [OWNER] Icon-only sub-tabs at the bottom; only the ones switched on in Settings, in the chosen order. */
    private fun buildSubBar() {
        subBar.removeAllViews()
        val layout = if (mainTab == 0) Prefs.recentTabs() else Prefs.contactTabs()
        val enabled = layout.filter { it.second }.map { it.first }
        var cur = if (mainTab == 0) recentSub else contactSub
        if (cur !in enabled) {
            cur = enabled.first()
            if (mainTab == 0) recentSub = cur else contactSub = cur
        }
        for (id in enabled) {
            val active = id == cur
            val cell = FrameLayout(this)
            val iv = ImageView(this)
            iv.setImageDrawable(IconDrawable(iconFor(id), if (active) Pal.accent else Pal.dim))
            iv.setPadding(dp(16), dp(5), dp(16), dp(5))
            if (active) iv.background = pillBg(Pal.sel, 16)
            cell.addView(iv, FrameLayout.LayoutParams(dp(60), dp(32), Gravity.CENTER))
            cell.setOnClickListener { selectSub(id) }
            subBar.addView(cell, LinearLayout.LayoutParams(0, dp(46), 1f))
        }
        // one single sub-tab left: no need to show a bar with one icon
        // [BUG FIXED] updateFab() used to switch the bar back on every time the dial pad closed, ignoring this rule. It now
        // asks [subBarWanted], so with one sub-tab on there is never a sub-tab bar.
        subBarWanted = enabled.size > 1
        subBar.visibility = if (subBarWanted) View.VISIBLE else View.GONE
    }

    private fun showPage() {
        val recent = mainTab == 0
        recentPage.root.visibility = if (recent) View.VISIBLE else View.GONE
        contactsRow.visibility = if (!recent && contactSub == ContactTab.CONTACTS) View.VISIBLE else View.GONE
        favPage.root.visibility = if (!recent && contactSub == ContactTab.FAVOURITES) View.VISIBLE else View.GONE
        groupsView.visibility = if (!recent && contactSub == ContactTab.GROUPS) View.VISIBLE else View.GONE
        if (!recent && contactSub == ContactTab.GROUPS) groupsView.text = Groups.summary()
        // [OWNER] the heading shows the selected subtab's name, e.g. "Missed" or "Favourites"
        // DECISION (owner rule): with two or more sub-tabs switched on, the heading is the selected sub-tab's name and the
        // sub-tab bar shows. With only one on, there is no sub-tab bar and the heading is the main tab's name.
        val enabledTabs = (if (recent) Prefs.recentTabs() else Prefs.contactTabs()).count { it.second }
        titleTv.text = if (enabledTabs >= 2) {
            if (recent) RecentTab.names[recentSub] ?: "Recent" else ContactTab.names[contactSub] ?: "Contacts"
        } else {
            if (recent) "Recent" else "Contacts"
        }
        filterIcon.visibility = if (recent) View.GONE else View.VISIBLE
        paintNav()
        updateFab()
    }

    /** Shows the day of the entry at the top of Recent once the list has scrolled (see stickyDay). */
    private fun updateStickyDay(first: Int) {
        val child = recentPage.list.getChildAt(0)
        val scrolled = first > 0 || (child != null && child.top < 0)
        val label = when (val item = recentAdapter.items.getOrNull(first)) {
            is DayHeader -> item.label
            is CallRow -> Fmt.day(item.date)
            else -> ""
        }
        stickyDay.text = label
        stickyDay.visibility = if (scrolled && label.isNotEmpty() && recentPage.list.isShown && !keypad.isOpen()) View.VISIBLE else View.GONE
    }

    private fun updateFab() {
        if (keypad.isOpen() || !recentPage.list.isShown) stickyDay.visibility = View.GONE
        // The keys are on screen -> no keypad button, no tab bars. Only the suggestions are on screen (keys hidden by Back or
        // by scrolling) -> the keypad button and the tab bars are back, the suggestions stay over the current tab.
        val pad = keypad.isPadShown()
        fab.visibility = if (pad || selMode || pMode) View.GONE else View.VISIBLE
        // [OWNER] the dialpad replaces the bottom tab bar while its keys are open
        val bars = if (pad) View.GONE else View.VISIBLE
        searchIcon.visibility = if (keypad.isOpen()) View.GONE else View.VISIBLE   // no search while the dial pad is open (the pad has its own matches)
        subBar.visibility = if (pad || !subBarWanted) View.GONE else View.VISIBLE
        bottomLine.visibility = bars
        navBar.visibility = bars
    }

    private fun selectMain(m: Int) {
        if (m == mainTab) return
        // [OWNER] the suggestions stay over every tab: switching tabs no longer closes the dial pad panel
        if (keypad.isPadShown()) keypad.collapse()
        exitSel()
        clearSearch()
        mainTab = m
        Prefs.lastMain = m
        buildSubBar()
        showPage()
    }

    private fun selectSub(id: Int) {
        exitSel()
        if (mainTab == 0) {
            recentSub = id
            Prefs.lastRecent = id
            rebuildRecent()
        } else {
            contactSub = id
            Prefs.lastContact = id
        }
        buildSubBar()
        showPage()
    }

    // ================================================================================================
    // Data
    // ================================================================================================

    private fun loadData() {
        val app = applicationContext
        ContactsRepo.reload(app) {
            rebuildContacts()
            rebuildRecent()
        }
        Bg.run {
            val raws = CallLogRepo.read(app)
            Suggest.setCalls(raws)          // [OWNER] the dial pad also searches numbers that are only in the call history
            Bg.main {
                calls = raws
                rebuildRecent()
            }
        }
    }

    private fun hasPerm(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun rebuildRecent() {
        val items = CallLogRepo.build(this, calls, recentSub, query)
        currentRows = items.filterIsInstance<CallRow>()
        val ids = currentRows.map { it.ids.first() }.toSet()
        selected.retainAll(ids)
        recentAdapter.set(items)
        val empty = recentPage.empty
        if (items.isEmpty()) {
            empty.text = if (hasPerm(Manifest.permission.READ_CALL_LOG)) "No calls here" else "Allow phone permissions in Settings \u2192 Setup"
            empty.visibility = View.VISIBLE
        } else {
            empty.visibility = View.GONE
        }
        if (selMode) updateSelBar()
    }

    private fun rebuildContacts() {
        val vis = ContactsRepo.visible()
        val q = query.trim().lowercase()
        val list = if (q.isEmpty()) vis else vis.filter { p ->
            p.name.lowercase().contains(q) || p.numbers.any { it.value.contains(q) }
        }
        // [OWNER] a contact saved with no name is still listed: its first number stands in for the name (Person.name), and
        // only on screen. Nothing is written to the contact. (It used to be hidden.)
        val named = list
        personAdapter.set(named)
        letterBar?.setLetters(named.map { it.letter }.toSet())
        favAdapter.set(list.filter { it.starred })
        val msg = if (hasPerm(Manifest.permission.READ_CONTACTS)) "No contacts here" else "Allow contacts permission in Settings \u2192 Setup"
        contactsPage.empty.text = msg
        contactsPage.empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        favPage.empty.text = "No favourites yet"
        favPage.empty.visibility = if (favAdapter.count == 0) View.VISIBLE else View.GONE
    }

    /** [OWNER] A-Z bar: jump to the first contact of a letter, or the next letter that has contacts. */
    // DECISION: the picked letter's first contact is placed near the middle of the list, so it sits within an
    // easy thumb reach. If no contact has that letter, the next letter that has contacts is used.
    private fun scrollToLetter(ch: Char) {
        val items = personAdapter.items
        var i = items.indexOfFirst { (it as Person).letter == ch }
        if (i < 0 && ch != '#') i = items.indexOfFirst { val l = (it as Person).letter; l != '#' && l >= ch }
        // [OWNER] the picked letter's first contact lands near the middle of the screen, for an easy thumb reach
        if (i >= 0) contactsPage.list.setSelectionFromTop(i, maxOf(0, contactsPage.list.height / 2 - dp(28)))
    }

    // ================================================================================================
    // Search
    // ================================================================================================

    private fun toggleSearch() {
        if (searchBar.visibility == View.VISIBLE) {
            clearSearch()
        } else {
            searchBar.visibility = View.VISIBLE
            searchBar.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(searchBar, 0)
        }
    }

    private fun clearSearch() {
        if (searchBar.visibility == View.VISIBLE) {
            searchBar.setText("")
            searchBar.visibility = View.GONE
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(searchBar.windowToken, 0)
        }
    }

    // ================================================================================================
    // Select several, then delete   [OWNER]
    // ================================================================================================

    override fun selecting(): Boolean = selMode
    override fun isSelected(r: CallRow): Boolean = selected.contains(r.ids.first())

    private fun updateSelBar() {
        val on = selMode || pMode
        selCount.text = "${if (pMode) pSel.size else selected.size} selected"
        selBar.visibility = if (on) View.VISIBLE else View.GONE
        header.visibility = if (on) View.GONE else View.VISIBLE
        for (v in recentBtns) v.visibility = if (selMode) View.VISIBLE else View.GONE
        for (v in peopleBtns) v.visibility = if (pMode) View.VISIBLE else View.GONE
    }

    /** A small text button for the select bar (small so that four fit next to the count on a narrow phone). */
    private fun selBtn(text: String, color: Int, onClick: () -> Unit): TextView {
        val t = tv(text, 14f, color, true)
        t.setPadding(dp(8), dp(8), dp(8), dp(8))
        t.setOnClickListener { onClick() }
        return t
    }

    // ---- contacts: select several, then Copy / Move / Delete ----
    override fun selectingPeople(): Boolean = pMode
    override fun isPersonSelected(p: Person): Boolean = pSel.contains(p.rawId)

    override fun personTap(p: Person) {
        if (!pMode) { personMenu(p); return }
        if (!pSel.remove(p.rawId)) pSel.add(p.rawId)
        if (pSel.isEmpty()) exitSel() else {
            updateSelBar()
            refreshPeople()
        }
    }

    override fun personSelect(p: Person) {
        if (pMode) return
        pMode = true
        pSel.add(p.rawId)
        updateSelBar()
        updateFab()
        refreshPeople()
    }

    private fun refreshPeople() {
        personAdapter.notifyDataSetChanged()
        favAdapter.notifyDataSetChanged()
    }

    private fun pickedPeople(): List<Person> = ContactsRepo.all.filter { it.rawId in pSel }

    private fun selectAllPeople() {
        val items = if (contactSub == ContactTab.FAVOURITES) favAdapter.items else personAdapter.items
        for (i in items) (i as? Person)?.let { pSel.add(it.rawId) }
        updateSelBar()
        refreshPeople()
    }

    private fun transferSelected(move: Boolean) {
        ContactActions.transfer(this, pickedPeople(), move) {
            exitSel()
            loadData()
        }
    }

    private fun deletePeopleSelected() {
        ContactActions.delete(this, pickedPeople()) {
            exitSel()
            loadData()
        }
    }

    private fun enterSel(r: CallRow) {
        selMode = true
        selected.add(r.ids.first())
        updateSelBar()
        updateFab()
        recentAdapter.notifyDataSetChanged()
    }

    private fun exitSel() {
        if (!selMode && !pMode) return
        selMode = false
        pMode = false
        selected.clear()
        pSel.clear()
        updateSelBar()
        updateFab()
        recentAdapter.notifyDataSetChanged()
        refreshPeople()
    }

    private fun toggleSel(r: CallRow) {
        val k = r.ids.first()
        if (!selected.remove(k)) selected.add(k)
        if (selected.isEmpty()) exitSel() else {
            updateSelBar()
            recentAdapter.notifyDataSetChanged()
        }
    }

    private fun selectAll() {
        for (r in currentRows) selected.add(r.ids.first())
        updateSelBar()
        recentAdapter.notifyDataSetChanged()
    }

    private fun deleteSelected() {
        val ids = currentRows.filter { it.ids.first() in selected }.flatMap { it.ids }
        if (ids.isEmpty()) return
        // [OWNER] safety rule from the first version: always confirm before deleting.
        AlertDialog.Builder(this)
            .setMessage("Delete ${selected.size} call entries from the call history? This cannot be undone.")
            .setPositiveButton("Delete") { _, _ ->
                val app = applicationContext
                Bg.run {
                    CallLogRepo.delete(app, ids)
                    Bg.main {
                        exitSel()
                        loadData()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ================================================================================================
    // RowActions: what rows ask the screen to do
    // ================================================================================================

    override fun callNumber(number: String) {
        CallPlacer.call(this, number)
    }

    override fun copy(text: String, what: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(what, text))
        toast("$what copied")
    }

    override fun recentTap(r: CallRow) {
        // [OWNER] tapping an entry opens its call history (newest first); selection mode still toggles
        if (selMode) toggleSel(r) else {
            RecentStore.row = r
            startActivity(Intent(this, RecentDetailActivity::class.java))
        }
    }

    override fun recentLong(r: CallRow) {
        if (selMode) toggleSel(r) else enterSel(r)
    }

    /**
     * DECISION (owner list): the actions on a Recent entry are: see the call history, Add to contacts or Edit contact,
     * See notes and Edit notes, plus Copy number. There is no Call and no Block here: calls start from the dial pad or a
     * contact, and blocking lives in Settings.
     */
    private fun recentMenu(r: CallRow) {
        val items = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        items.add("See call history")
        acts.add {
            RecentStore.row = r
            startActivity(Intent(this, RecentDetailActivity::class.java))
        }
        val person = ContactsRepo.personFor(r.number)
        if (person != null) {
            items.add("Edit contact")
            acts.add { editContact(person) }
        } else if (r.number.isNotBlank()) {
            items.add("Add to contacts")
            acts.add { insertContact(r.number) }
        }
        items.add("See notes")
        acts.add { Dialogs.seeNotes(this, r.number) }
        items.add("Edit notes")
        acts.add { Dialogs.note(this, r.number, r.date) }
        items.add("Copy number")
        acts.add { copy(r.number, "Number") }
        AlertDialog.Builder(this)
            .setTitle(r.name)
            .setItems(items.toTypedArray()) { _, i -> acts[i]() }
            .show()
    }

    // DECISION: tapping a contact opens ContactDetailActivity, not a pop-up. The detail screen holds Edit,
    // Share and Favourite in its ⋮ menu. Why: the owner asked for the detail screen as the main action.
    override fun personMenu(p: Person) {
        // [OWNER] Tapping a contact opens its detail screen; its ⋮ menu offers Edit, Share and Favourite.
        startActivity(Intent(this, ContactDetailActivity::class.java).putExtra("rawId", p.rawId))
    }

    private fun pickNumber(p: Person, done: (String) -> Unit) {
        if (p.numbers.size == 1) {
            done(p.numbers[0].value)
            return
        }
        val items = p.numbers.map { "${it.typeName()} \u00B7 ${it.value}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle(p.name).setItems(items) { _, i -> done(p.numbers[i].value) }.show()
    }

    /** [OWNER] Edit and Add use Any Phone's own editor (ContactEditActivity), which cannot fail for lack of another app. */
    private fun editContact(p: Person) {
        if (ContactsRepo.isMessenger(p.account)) {
            toast("${p.source} contacts are managed by that app. Copy this contact to Phone to edit it.")
            return
        }
        startActivity(Intent(this, ContactEditActivity::class.java).putExtra("rawId", p.rawId))
    }

    private fun insertContact(number: String) {
        startActivity(Intent(this, ContactEditActivity::class.java).putExtra("number", number))
    }

    // ================================================================================================
    // Requests from other apps (tel: links, "call button")   [COMMON]
    // ================================================================================================

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        when (i.action) {
            Intent.ACTION_DIAL, Intent.ACTION_VIEW -> {
                val ssp: String? = i.data?.schemeSpecificPart
                pendingDial = Uri.decode(ssp ?: "")
            }
            Intent.ACTION_CALL_BUTTON -> pendingDial = ""
        }
    }

    private fun applyPendingDial() {
        val n = pendingDial ?: return
        pendingDial = null
        keypad.open(if (n.isEmpty()) null else n)
        updateFab()
    }
}
