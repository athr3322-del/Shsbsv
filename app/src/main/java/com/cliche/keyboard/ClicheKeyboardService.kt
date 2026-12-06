package com.cliche.keyboard

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class ClicheKeyboardService : InputMethodService() {

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    }

    private val handler = Handler(Looper.getMainLooper())

    // الألوان
    private val cBg = Color.parseColor("#1E2229")
    private val cKey = Color.parseColor("#4B5C7D")
    private val cFn = Color.parseColor("#39475F")
    private val cPress = Color.parseColor("#7C8DB0")
    private val cGreen = Color.parseColor("#2E9E5B")
    private val cRed = Color.parseColor("#C0473F")

    // حالة الواجهة
    private var symbols = false
    private var panelOpen = false
    private var editSlot = -1
    private val editBuf = StringBuilder()

    // حالة التشغيل التلقائي
    private var running = false
    private var waitingSend = false
    private var sawText = false
    private var pos = 0
    private var queue: List<Int> = emptyList()

    private lateinit var content: FrameLayout
    private lateinit var topBar: LinearLayout
    private lateinit var statusTv: TextView
    private lateinit var stopBtn: TextView
    private lateinit var panelBtn: TextView
    private lateinit var editHeader: LinearLayout
    private lateinit var editBufTv: TextView

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---------------------------------------------------------------- الواجهة

    override fun onCreateInputView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(2), dp(2), dp(2), dp(4))
        }

        // الشريط العلوي
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        panelBtn = label("📋 كلايش", cFn, 14f).apply {
            layoutParams = LinearLayout.LayoutParams(dp(104), MATCH).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            }
            setOnClickListener { if (panelOpen) showKeys() else showPanel() }
        }
        statusTv = TextView(this).apply {
            setTextColor(Color.parseColor("#9FD6B0"))
            textSize = 13f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, MATCH, 1f)
        }
        stopBtn = label("⏹ إيقاف", cRed, 13f).apply {
            layoutParams = LinearLayout.LayoutParams(dp(90), MATCH).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            }
            setOnClickListener { stopRun(false) }
            visibility = View.GONE
        }
        topBar.addView(panelBtn)
        topBar.addView(statusTv)
        topBar.addView(stopBtn)
        root.addView(topBar, LinearLayout.LayoutParams(MATCH, dp(42)))

        // شريط تعديل الكليشة
        editBufTv = TextView(this).apply {
            textSize = 15f
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setBackgroundColor(Color.parseColor("#2B313B"))
        }
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        addKey(btnRow, "إلغاء", 1f, cFn) { editSlot = -1; showPanel() }
        addKey(btnRow, "مسح", 1f, cFn) { editBuf.setLength(0); refreshEdit() }
        addKey(btnRow, "لصق", 1f, cFn) { pasteIntoEdit() }
        addKey(btnRow, "حفظ ✓", 1.3f, cGreen) { saveEdit() }

        editHeader = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        editHeader.addView(editBufTv, LinearLayout.LayoutParams(MATCH, dp(50)).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        })
        editHeader.addView(btnRow, LinearLayout.LayoutParams(MATCH, dp(42)))
        root.addView(editHeader, LinearLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT))

        // المحتوى (أزرار الكيبورد أو قائمة الكلايش)
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(MATCH, dp(210)))

        showKeys()
        return root
    }

    private fun showKeys() {
        panelOpen = false
        content.removeAllViews()
        content.addView(buildKeys(), MATCH, MATCH)
        refreshChrome()
    }

    private fun showPanel() {
        panelOpen = true
        content.removeAllViews()
        content.addView(buildPanel(), MATCH, MATCH)
        refreshChrome()
    }

    private fun refreshChrome() {
        val editing = editSlot >= 0
        topBar.visibility = if (editing) View.GONE else View.VISIBLE
        editHeader.visibility = if (editing) View.VISIBLE else View.GONE
        stopBtn.visibility = if (running) View.VISIBLE else View.GONE
        panelBtn.text = if (panelOpen) "⌨ رجوع" else "📋 كلايش"
        statusTv.text = if (running) {
            "كليشة ${pos + 1} من ${queue.size}" + (if (waitingSend) " — ارسلها" else "")
        } else ""
        if (editing) refreshEdit()
    }

    private fun refreshEdit() {
        if (editBuf.isEmpty()) {
            editBufTv.text = "اكتب الكليشة رقم ${editSlot + 1}…"
            editBufTv.setTextColor(Color.GRAY)
        } else {
            editBufTv.text = editBuf.toString()
            editBufTv.setTextColor(Color.WHITE)
        }
    }

    // ------------------------------------------------------------ أدوات الرسم

    private fun bg(color: Int): StateListDrawable {
        fun shape(c: Int) = GradientDrawable().apply {
            setColor(c)
            cornerRadius = dp(6).toFloat()
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(cPress))
            addState(intArrayOf(), shape(color))
        }
    }

    private fun label(text: String, color: Int, size: Float = 20f): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.setTextColor(Color.WHITE)
        tv.textSize = size
        tv.gravity = Gravity.CENTER
        tv.background = bg(color)
        tv.isClickable = true
        return tv
    }

    private fun addKey(
        row: LinearLayout,
        text: String,
        weight: Float,
        color: Int = cKey,
        onTap: (View) -> Unit
    ): TextView {
        val k = label(text, color)
        k.layoutParams = LinearLayout.LayoutParams(0, MATCH, weight).apply {
            setMargins(dp(2), dp(3), dp(2), dp(3))
        }
        k.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onTap(it)
        }
        row.addView(k)
        return k
    }

    private fun newRow(parent: LinearLayout): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.layoutParams = LinearLayout.LayoutParams(MATCH, 0, 1f)
        parent.addView(r)
        return r
    }

    private fun repeatOnHold(v: View, action: () -> Unit) {
        val h = Handler(Looper.getMainLooper())
        val r = object : Runnable {
            override fun run() {
                action()
                h.postDelayed(this, 60)
            }
        }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    action()
                    h.postDelayed(r, 400)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    h.removeCallbacks(r)
                }
            }
            true
        }
    }

    // ------------------------------------------------------- أزرار الكيبورد

    private fun buildKeys(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL

        val pages = if (symbols) {
            listOf("1234567890", "ءئؤىأإآپچگ", "ژڤ؟!:؛-/@")
        } else {
            listOf("ضصقفغعهخحج", "شسيبلاتنمك", "ظطذدزروةث")
        }

        pages.forEachIndexed { idx, chars ->
            val row = newRow(root)
            chars.forEach { ch ->
                addKey(row, ch.toString(), 1f) { typeText(ch.toString()) }
            }
            if (idx == 2) {
                val del = addKey(row, "⌫", 1f, cFn) { }
                repeatOnHold(del) { backspace() }
            }
        }

        val bottom = newRow(root)
        addKey(bottom, if (symbols) "ابج" else "123", 1.5f, cFn) {
            symbols = !symbols
            showKeys()
        }
        addKey(bottom, "،", 1f, cFn) { typeText("،") }
        addKey(bottom, "العربية", 4f) { typeText(" ") }
        addKey(bottom, ".", 1f, cFn) { typeText(".") }
        addKey(bottom, "⏎", 1.5f, cFn) { enter() }
        return root
    }

    // ------------------------------------------------------- قائمة الكلايش

    private fun buildPanel(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL

        val startBtn = label(
            if (running) "⏹  إيقاف" else "▶  بدأ",
            if (running) cRed else cGreen,
            18f
        )
        startBtn.layoutParams = LinearLayout.LayoutParams(MATCH, dp(46)).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        }
        startBtn.setOnClickListener {
            if (running) stopRun(false) else startRun()
        }
        root.addView(startBtn)

        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL

        for (i in 0 until ClicheStore.COUNT) {
            val value = ClicheStore.get(this, i)
            val blank = value.isBlank()

            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.background = bg(cFn)
            row.layoutParams = LinearLayout.LayoutParams(MATCH, dp(42)).apply {
                setMargins(dp(4), dp(2), dp(4), dp(2))
            }

            val preview = TextView(this)
            preview.text = if (blank) "فارغة — اضغط لإضافة كليشة" else value.replace("\n", " ")
            preview.setTextColor(if (blank) Color.GRAY else Color.WHITE)
            preview.textSize = 15f
            preview.maxLines = 1
            preview.ellipsize = TextUtils.TruncateAt.END
            preview.gravity = Gravity.CENTER_VERTICAL or Gravity.END
            preview.setPadding(dp(10), 0, dp(10), 0)
            preview.layoutParams = LinearLayout.LayoutParams(0, MATCH, 1f)

            val num = TextView(this)
            num.text = "${i + 1}"
            num.setTextColor(Color.WHITE)
            num.textSize = 16f
            num.gravity = Gravity.CENTER
            num.layoutParams = LinearLayout.LayoutParams(dp(36), MATCH)

            row.addView(preview)
            row.addView(num)
            row.setOnClickListener { startEdit(i) }
            list.addView(row)
        }

        val scroll = ScrollView(this)
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return root
    }

    private fun startEdit(i: Int) {
        editSlot = i
        editBuf.setLength(0)
        editBuf.append(ClicheStore.get(this, i))
        symbols = false
        showKeys()
    }

    private fun saveEdit() {
        ClicheStore.set(this, editSlot, editBuf.toString().trim())
        editSlot = -1
        showPanel()
    }

    private fun pasteIntoEdit() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        if (clip != null && clip.itemCount > 0) {
            val t = clip.getItemAt(0).coerceToText(this)?.toString()
            if (!t.isNullOrEmpty()) {
                editBuf.append(t)
                refreshEdit()
            }
        }
    }

    // ------------------------------------------------------------ الكتابة

    private fun typeText(s: String) {
        if (editSlot >= 0) {
            editBuf.append(s)
            refreshEdit()
        } else {
            currentInputConnection?.commitText(s, 1)
        }
    }

    private fun backspace() {
        if (editSlot >= 0) {
            val n = editBuf.length
            if (n > 0) {
                val cut = if (n >= 2 &&
                    Character.isLowSurrogate(editBuf[n - 1]) &&
                    Character.isHighSurrogate(editBuf[n - 2])
                ) 2 else 1
                editBuf.setLength(n - cut)
            }
            refreshEdit()
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
    }

    private fun enter() {
        if (editSlot >= 0) {
            editBuf.append("\n")
            refreshEdit()
        } else {
            pressEnter()
        }
    }

    private fun pressEnter() {
        val ic = currentInputConnection ?: return
        val ei: EditorInfo? = currentInputEditorInfo
        val opts = ei?.imeOptions ?: 0
        val action = opts and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (!noEnterAction &&
            action != EditorInfo.IME_ACTION_NONE &&
            action != EditorInfo.IME_ACTION_UNSPECIFIED
        ) {
            ic.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    // ------------------------------------------- التشغيل التلقائي (بدأ)

    private fun startRun() {
        queue = (0 until ClicheStore.COUNT).filter { ClicheStore.get(this, it).isNotBlank() }
        if (queue.isEmpty()) {
            Toast.makeText(this, "ما ضفت أي كليشة بعد", Toast.LENGTH_SHORT).show()
            return
        }
        if (currentInputConnection == null) {
            Toast.makeText(this, "افتح مربع الكتابة أول", Toast.LENGTH_SHORT).show()
            return
        }
        running = true
        waitingSend = false
        pos = 0
        showKeys()
        typeCurrent()
    }

    private fun stopRun(finished: Boolean) {
        running = false
        waitingSend = false
        handler.removeCallbacksAndMessages(null)
        Toast.makeText(
            this,
            if (finished) "خلصت كل الكلايش ✅" else "انوقف",
            Toast.LENGTH_SHORT
        ).show()
        if (panelOpen) showPanel() else refreshChrome()
    }

    private fun typeCurrent() {
        if (!running) return
        val ic = currentInputConnection
        if (ic == null) {
            // الكيبورد مخفي، نعيد المحاولة بعد شوي
            handler.postDelayed({ typeCurrent() }, 500)
            return
        }
        ic.commitText(ClicheStore.get(this, queue[pos]), 1)
        waitingSend = true
        sawText = false
        refreshChrome()
        handler.removeCallbacks(poll)
        handler.postDelayed(poll, 400)
    }

    // نراقب مربع الكتابة: إذا كان فيه نص ثم صار فارغ، معناها انرسلت الكليشة
    private val poll = object : Runnable {
        override fun run() {
            if (!running || !waitingSend) return
            val ic = currentInputConnection
            if (ic != null) {
                val before = ic.getTextBeforeCursor(1, 0)
                val after = ic.getTextAfterCursor(1, 0)
                val empty = before.isNullOrEmpty() && after.isNullOrEmpty()
                if (!empty) {
                    sawText = true
                } else if (sawText) {
                    onSent()
                    return
                }
            }
            handler.postDelayed(this, 400)
        }
    }

    private fun onSent() {
        waitingSend = false
        pos++
        if (pos >= queue.size) {
            stopRun(true)
            return
        }
        refreshChrome()
        handler.postDelayed({ typeCurrent() }, 350)
    }
}

object ClicheStore {
    const val COUNT = 15
    private const val PREFS = "cliches"

    fun get(ctx: Context, i: Int): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("c$i", "") ?: ""

    fun set(ctx: Context, i: Int, value: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("c$i", value).apply()
    }
}
