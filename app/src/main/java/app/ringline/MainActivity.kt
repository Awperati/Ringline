package app.ringline

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedDispatcher
import kotlin.math.max
import kotlin.math.min

class MainActivity : Activity() {
    companion object { var current: MainActivity? = null; const val REQ_ROLE = 1; const val REQ_PERMS = 2 }

    lateinit var root: RootFrame
    private lateinit var stack: FrameLayout
    private lateinit var tabs: TabHost
    lateinit var calls: CallsPage
    lateinit var contacts: ContactsPage
    lateinit var keypad: KeypadPage
    lateinit var search: SearchList
    private val screens = ArrayList<Screen>()
    private var anim: ValueAnimator? = null
    private var backRegistered = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        current = this
        T.init(this)
        Avatars.init(this)
        root = RootFrame(this)
        stack = FrameLayout(this)
        root.addFill(stack)
        calls = CallsPage(this, this)
        contacts = ContactsPage(this, this)
        keypad = KeypadPage(this, this)
        search = SearchList(this, this)
        tabs = TabHost(this, this)
        stack.addFill(tabs)
        setContentView(root)
        window.setBackgroundDrawable(null)
        window.insetsController?.setSystemBarsAppearance(if (T.dark) 0 else
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)

        root.setOnApplyWindowInsetsListener { _, ins -> applyInsets(ins); WindowInsets.CONSUMED }
        root.setWindowInsetsAnimationCallback(object : WindowInsetsAnimation.Callback(DISPATCH_MODE_STOP) {
            override fun onProgress(ins: WindowInsets, running: MutableList<WindowInsetsAnimation>): WindowInsets {
                val ime = ins.getInsets(WindowInsets.Type.ime()).bottom
                if (ime != Ins.ime) { Ins.ime = ime; tabs.requestLayout(); tabs.layoutNow() }
                return ins
            }
        })

        tabs.select(b?.getInt("tab") ?: Prefs.tab(this), false)
        handle(intent)
        setupStart()
        if (b != null && b.containsKey("settingsScroll") && screens.isEmpty()) {
            val st = SettingsScreen(this, this); push(st, animate = false)
            val y = b.getFloat("settingsScroll")
            st.list.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, bt: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                    v.removeOnLayoutChangeListener(this); st.list.scrollTo(y)
                }
            })
        }
        Seed.maybe(this)
    }

    private fun applyInsets(ins: WindowInsets) {
        val bars = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val ime = ins.getInsets(WindowInsets.Type.ime()).bottom
        val changed = bars.top != Ins.top || bars.bottom != Ins.bottom || ime != Ins.ime
        Ins.top = bars.top; Ins.bottom = bars.bottom; Ins.ime = ime
        if (changed) {
            calls.list.relayout(); contacts.list.relayout(); search.relayout()
            keypad.requestLayout(); keypad.onSizeChangedPublic()
            for (s in screens) s.insetsChanged()
            tabs.requestLayout(); root.requestLayout()
        }
    }

    // ---- Start: role and permissions ----
    private fun setupStart() {
        val rm = getSystemService(RoleManager::class.java)
        val held = rm?.isRoleHeld(RoleManager.ROLE_DIALER) == true
        if (!held && !getSharedPreferences("prefs", MODE_PRIVATE).getBoolean("welcomed", false)) {
            push(WelcomeScreen(this, this), animate = false)
        } else afterRole()
    }

    fun requestRole(fromSettings: Boolean) {
        val rm = getSystemService(RoleManager::class.java) ?: return
        if (rm.isRoleHeld(RoleManager.ROLE_DIALER)) {
            if (fromSettings) try { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } catch (_: Exception) {}
            return
        }
        try { startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), REQ_ROLE) }
        catch (_: Exception) { try { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } catch (_: Exception) {} }
    }

    @Deprecated("Activity result API without AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_ROLE) {
            getSharedPreferences("prefs", MODE_PRIVATE).edit().putBoolean("welcomed", true).apply()
            if (screens.lastOrNull() is WelcomeScreen) pop()
            afterRole()
        }
    }

    fun skipWelcome() {
        getSharedPreferences("prefs", MODE_PRIVATE).edit().putBoolean("welcomed", true).apply()
        pop(); afterRole()
    }

    private fun afterRole() {
        val want = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS)
        val missing = want.filter { !has(it) }
        if (missing.isNotEmpty() && !getSharedPreferences("prefs", MODE_PRIVATE).getBoolean("askedPerms", false)) {
            getSharedPreferences("prefs", MODE_PRIVATE).edit().putBoolean("askedPerms", true).apply()
            requestPermissions(missing.toTypedArray(), REQ_PERMS)
        }
        Repo.start(this)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        Repo.start(this)
    }

    // ---- Intents ----
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent); Seed.maybe(this) }
    private fun handle(i: Intent?) {
        i ?: return
        when (i.action) {
            Intent.ACTION_DIAL, Intent.ACTION_VIEW -> {
                popTo { false }; tabs.select(2, false)
                i.data?.schemeSpecificPart?.let { keypad.set(it) }
            }
            Intent.ACTION_CALL_BUTTON -> { popTo { false }; tabs.select(0, false) }
            ActionReceiver.OPEN_CALLS -> { popTo { false }; Prefs.setFilter(this, Filter.ALL); tabs.select(0, false); calls.list.rebuild() }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out); out.putInt("tab", tabs.current)
        // Changing Appearance recreates the activity: come back to Settings where the user was.
        (screens.lastOrNull() as? SettingsScreen)?.let { out.putFloat("settingsScroll", it.list.scroll) }
    }

    override fun onResume() {
        super.onResume()
        current = this
        if (::calls.isInitialized) { Repo.start(this); calls.list.rebuild() }
        screens.lastOrNull()?.shown()
    }

    override fun onPause() { super.onPause(); keypad.releaseTone(); Voicemail.stop() }

    override fun onDestroy() { super.onDestroy(); if (current === this) current = null }

    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level >= TRIM_MEMORY_UI_HIDDEN) Avatars.trim() }

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c) }

    // ---- Navigation ----
    fun push(s: Screen, animate: Boolean = true) {
        root.closePopup()
        val below: View = screens.lastOrNull() ?: tabs
        screens.add(s)
        stack.addFill(s)
        updateBack()
        hideKeyboard()
        if (!animate) { below.visibility = View.GONE; s.shown(); return }
        anim?.end()
        val w = root.usableWidth().toFloat()
        s.translationX = w
        anim = ValueAnimator.ofFloat(0f, 1f).setDuration(360).apply {
            interpolator = EASE
            addUpdateListener {
                val f = it.animatedValue as Float
                s.translationX = w * (1 - f); below.translationX = -w * 0.3f * f
                root.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { below.visibility = View.GONE; below.translationX = 0f; s.shown() }
            })
            start()
        }
    }

    fun pop(animate: Boolean = true, fromProgress: Float = 0f) {
        if (screens.isEmpty()) return
        root.closePopup()
        hideKeyboard()
        val s = screens.removeAt(screens.size - 1)
        val below: View = screens.lastOrNull() ?: tabs
        below.visibility = View.VISIBLE
        updateBack()
        s.gone()
        if (!animate) { stack.removeView(s); below.translationX = 0f; (below as? Screen)?.shown(); return }
        anim?.end()
        val w = root.usableWidth().toFloat()
        anim = ValueAnimator.ofFloat(fromProgress, 1f).setDuration((300 * (1 - fromProgress)).toLong().coerceAtLeast(120)).apply {
            interpolator = EASE
            addUpdateListener {
                val f = it.animatedValue as Float
                s.translationX = w * f; below.translationX = -w * 0.3f * (1 - f)
                root.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { stack.removeView(s); below.translationX = 0f; (below as? Screen)?.shown(); if (below === tabs) tabs.refresh() }
            })
            start()
        }
    }

    /** Pop until [keep] is true for the top screen, or the stack is empty. */
    fun popTo(keep: (Screen) -> Boolean) {
        while (screens.isNotEmpty() && !keep(screens.last())) pop(animate = screens.size == 1)
    }

    fun openContact(cid: Long) { push(ContactScreen(this, this, cid)) }
    fun openMyCard() {
        try { startActivity(Intent(Intent.ACTION_VIEW, android.provider.ContactsContract.Profile.CONTENT_URI)) } catch (_: Exception) {}
    }
    fun openCall(row: Int) { if (row in 0 until Repo.calls.n) push(CallDetailScreen(this, this, row)) }
    fun startSearch() { tabs.setSearch(true) }

    fun invalidateAll() { fun walk(v: View) { v.invalidate(); if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }; walk(root) }

    private fun hideKeyboard() { getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(root.windowToken, 0) }

    // ---- Back: popup, then screen, then search, then pop, then leave ----
    private val backCb = object : OnBackAnimationCallback {
        private var tracking = false
        override fun onBackStarted(e: BackEvent) {
            tracking = root.popup == null && screens.isNotEmpty() && !screens.last().onBackPeek()
            if (tracking) { anim?.end(); (screens.getOrNull(screens.size - 2) ?: tabs).visibility = View.VISIBLE }
        }
        override fun onBackProgressed(e: BackEvent) {
            if (!tracking) return
            val w = root.usableWidth().toFloat(); val f = e.progress * 0.85f
            screens.last().translationX = w * f
            (screens.getOrNull(screens.size - 2) ?: tabs).translationX = -w * 0.3f * (1 - f)
            root.invalidate()
        }
        override fun onBackCancelled() {
            if (!tracking) return
            tracking = false
            val s = screens.last(); val below = screens.getOrNull(screens.size - 2) ?: tabs
            val start = s.translationX; val w = root.usableWidth().toFloat()
            ValueAnimator.ofFloat(start, 0f).setDuration(220).apply {
                addUpdateListener { val x = it.animatedValue as Float; s.translationX = x; below.translationX = -w * 0.3f * (1 - x / w); root.invalidate() }
                addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(a: Animator) { below.visibility = View.GONE; below.translationX = 0f } })
                start()
            }
        }
        override fun onBackInvoked() {
            val wasTracking = tracking; tracking = false
            if (root.closePopup()) { updateBack(); return }
            val top = screens.lastOrNull()
            if (top != null && top.onBack()) return
            if (top != null) { pop(true, if (wasTracking) top.translationX / root.usableWidth() else 0f); return }
            if (tabs.searching) { tabs.setSearch(false); return }
            updateBack()
        }
    }

    fun updateBack() {
        val need = root.popup != null || screens.isNotEmpty() || (::tabs.isInitialized && tabs.searching)
        if (need == backRegistered) return
        backRegistered = need
        if (need) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCb)
        else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCb)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val r = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP) root.post { updateBack() }
        return r
    }
}

fun Screen.onBackPeek(): Boolean = false

/** Pages, the floating tab bar, and the search field. */
class TabHost(c: Context, val main: MainActivity) : GlassFrame(c) {
    private val pages = FrameLayout(c)
    val bar = TabBar(c, this)
    private val searchBtn = GlassButton(c, icon = Icons.SEARCH)
    private val field = GlassPanel(c)
    private val edit = EditText(c)
    var current = 0; private set
    var searching = false; private set
    private var morph = 0f
    private var morphAnim: ValueAnimator? = null

    init {
        addFill(pages)
        pages.addFill(main.calls); pages.addFill(main.contacts); pages.addFill(main.keypad); pages.addFill(main.search)
        addView(bar); addView(searchBtn); addView(field)
        searchBtn.onTap = { setSearch(true) }
        edit.apply {
            hint = "Search"; textSize = 17f; setTextColor(T.label); setHintTextColor(T.label2); background = null
            isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(T.dpi(44), 0, T.dpi(16), 0); gravity = Gravity.CENTER_VERTICAL
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { main.search.query(s?.toString() ?: "") }
            })
        }
        field.addView(object : View(c) {
            override fun onDraw(canvas: Canvas) { Icons.draw(canvas, Icons.SEARCH, T.dp(24), height / 2f, T.dp(18), T.label2) }
        }, FrameLayout.LayoutParams(-1, -1))
        field.addView(edit, FrameLayout.LayoutParams(-1, -1))
        field.visibility = View.GONE
        main.search.query("")
    }

    fun select(i: Int, haptic: Boolean = true) {
        if (searching) setSearch(false)
        if (i == current && haptic) {
            when (i) { 0 -> main.calls.list.scrollToTop(); 1 -> main.contacts.list.scrollToTop() }
            return
        }
        current = i.coerceIn(0, 2)
        Prefs.setTab(context, current)
        showPage()
        bar.moveTo(current, haptic)
        if (haptic) performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    private fun showPage() {
        val show = if (searching) 3 else current
        for (k in 0 until 4) pages.getChildAt(k).visibility = if (k == show) View.VISIBLE else View.GONE
    }

    fun refresh() { main.calls.list.invalidate() }

    fun setSearch(on: Boolean) {
        if (on == searching) return
        searching = on
        showPage()
        field.visibility = View.VISIBLE
        val im = context.getSystemService(InputMethodManager::class.java)
        if (on) { edit.requestFocus(); im?.showSoftInput(edit, 0) }
        else { edit.setText(""); edit.clearFocus(); im?.hideSoftInputFromWindow(edit.windowToken, 0) }
        morphAnim?.cancel()
        val from = morph; val to = if (on) 1f else 0f
        morphAnim = ValueAnimator.ofFloat(from, to).setDuration(340).apply {
            interpolator = EASE
            addUpdateListener { morph = it.animatedValue as Float; layoutNow() }
            addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(a: Animator) { if (!searching) field.visibility = View.GONE } })
            start()
        }
        main.updateBack()
    }

    fun layoutNow() { onLayout(true, left, top, right, bottom); invalidate() }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        place(pages, 0, 0, w, h)
        for (k in 0 until pages.childCount) place(pages.getChildAt(k), 0, 0, w, h)
        val bh = T.dpi(62); val side = T.dpi(16); val gap = T.dpi(12)
        val lift = max(Ins.gap().toInt(), Ins.ime + T.dpi(8))
        val y = h - lift - bh
        // Normal: wide tab bar and a round search button. Searching: a small round bar and a wide field.
        val fullBar = w - side * 2 - gap - bh
        val barW = (fullBar + (bh - fullBar) * morph).toInt()
        place(bar, side, y, barW, bh)
        bar.morph = morph
        val fx = side + barW + gap
        place(searchBtn, fx, y, bh, bh)
        searchBtn.alpha = 1f - morph
        val fw = (bh + (w - fx - side - bh) * morph).toInt()
        place(field, fx, y, fw, bh)
        field.alpha = morph
        field.radius = -1f
    }
}

/** The floating capsule of three tabs. A lens slides behind the chosen one. */
class TabBar(c: Context, val host: TabHost) : GlassPanel(c) {
    private val labels = arrayOf("Calls", "Contacts", "Keypad")
    private val icons = intArrayOf(Icons.CALLS, Icons.PERSON, Icons.KEYPAD)
    private val lp = T.text(11f, T.medium)
    private val lensP = T.fillPaint(if (T.dark) 0x29FFFFFF else 0x14000000)
    private var lens = 0f
    private var lensAnim: ValueAnimator? = null
    var morph = 0f

    init { setWillNotDraw(false); isClickable = true }

    fun moveTo(i: Int, animate: Boolean) {
        lensAnim?.cancel()
        if (!animate) { lens = i.toFloat(); invalidate(); return }
        lensAnim = ValueAnimator.ofFloat(lens, i.toFloat()).setDuration(320).apply {
            interpolator = android.view.animation.PathInterpolator(0.3f, 1.3f, 0.5f, 1f)
            addUpdateListener { lens = it.animatedValue as Float; invalidate(); (parent as? View)?.invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        if (morph > 0.5f) {
            // Collapsed: show only the current tab's icon.
            val a = ((morph - 0.5f) * 2 * 255).toInt()
            Icons.draw(c, icons[host.current], width / 2f, height / 2f, T.dp(24), T.label, a)
            return
        }
        val alpha = ((1 - morph * 2) * 255).toInt().coerceIn(0, 255)
        val cw = width / 3f
        val inset = T.dp(4)
        val lx = lens * cw
        lensP.alpha = ((if (T.dark) 0x29 else 0x14) * alpha / 255)
        c.drawRoundRect(lx + inset, inset, lx + cw - inset, height - inset, (height - inset * 2) / 2f, (height - inset * 2) / 2f, lensP)
        for (i in 0 until 3) {
            val cx = cw * (i + 0.5f)
            val near = 1f - min(1f, kotlin.math.abs(lens - i))
            val col = if (near > 0.5f) T.blue else T.label
            Icons.draw(c, icons[i], cx, height / 2f - T.dp(8), T.dp(24), col, alpha)
            lp.color = col; lp.alpha = alpha
            c.drawText(labels[i], cx - lp.measureText(labels[i]) / 2f, height / 2f + T.dp(19), lp)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            if (host.searching) { host.setSearch(false); return true }
            val i = (e.x / (width / 3f)).toInt().coerceIn(0, 2)
            host.select(i)
        }
        return true
    }
}

/** First start: say why the app wants to be the default Phone app, then ask. */
class WelcomeScreen(c: Context, val main: MainActivity) : Screen(c) {
    init {
        setBackgroundColor(T.bg)
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(T.dpi(32), 0, T.dpi(32), 0) }
        val icon = object : View(c) {
            val p = T.fillPaint(T.green)
            override fun onDraw(cv: Canvas) {
                val r = min(width, height) / 2f; cv.drawCircle(width / 2f, height / 2f, r, p)
                Icons.draw(cv, Icons.PHONE, width / 2f, height / 2f, r * 1.1f, 0xFFFFFFFF.toInt())
            }
        }
        col.addView(icon, LinearLayout.LayoutParams(T.dpi(88), T.dpi(88)))
        fun tv(s: String, size: Float, color: Int, bold: Boolean) = TextView(c).apply {
            text = s; textSize = size; setTextColor(color); gravity = Gravity.CENTER; if (bold) typeface = T.bold
            setPadding(0, T.dpi(16), 0, 0)
        }
        col.addView(tv("Make this your Phone app", 28f, T.label, true))
        col.addView(tv("To list your calls and to answer them, Android needs this app to be the default Phone app. " +
            "Emergency calls keep using the system. You can switch back any time in Settings › Apps › Default apps.", 16f, T.label2, false))
        val btn = TextView(c).apply {
            text = "Continue"; textSize = 17f; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER; typeface = T.semibold
            background = android.graphics.drawable.GradientDrawable().apply { setColor(T.blue); cornerRadius = T.dp(26) }
            setOnClickListener { main.requestRole(false) }
        }
        col.addView(btn, LinearLayout.LayoutParams(-1, T.dpi(52)).apply { topMargin = T.dpi(40) })
        col.addView(tv("Not Now", 17f, T.blue, false).apply { setPadding(0, T.dpi(20), 0, T.dpi(20)); setOnClickListener { main.skipWelcome() } })
        addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
    }
    override fun onBack(): Boolean { main.skipWelcome(); return true }
}

fun KeypadPage.onSizeChangedPublic() { if (width > 0) requestLayout() }
