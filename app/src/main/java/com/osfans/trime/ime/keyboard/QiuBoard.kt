// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.ime.keyboard

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.core.CandidateProto
import com.osfans.trime.core.RimeApi
import com.osfans.trime.core.RimeMessage
import com.osfans.trime.daemon.RimeSession
import com.osfans.trime.data.base.DataManager
import com.osfans.trime.ime.core.TrimeInputMethodService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.json.JSONObject
import kotlin.math.roundToInt

/** A touch surface for the combined Rime schema. The service retains its ordinary
 * input connection, hardware event handling, composition view and session. */
@SuppressLint("ViewConstructor", "SetTextI18n")
internal class QiuBoard(
    private val ime: TrimeInputMethodService,
    private val session: RimeSession,
) : LinearLayout(ime) {
    private enum class Mode { NINE, FULL, EN, NUM }
    private enum class Panel { KEYS, LAYOUT, SYMBOL, EMOJI, CANDIDATES }
    private var mode = Mode.NINE
    private var chinese = Mode.NINE
    private var origin = Mode.NINE
    private var panel = Panel.KEYS
    private var shift = false
    private var section = ""
    private var topic = ""
    @Volatile private var epoch = 0
    private var usable = false
    @Volatile private var retired = false
    private var standard = false
    private var jump = false
    private var composing = false
    private var raw = ""
    private var words = emptyArray<CandidateProto>()
    private var global = true
    private var page = 0
    private var selStart = -1
    private var selEnd = -1
    private var enterLabel = "换行"
    private val history = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()
    private var loadJob: Job? = null
    private var data: JSONObject? = null
    private lateinit var spelling: QiuSpelling
    private val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private fun tone(light: String, dark: String) = Color.parseColor(if (night) dark else light)
    private val paper = tone("#F3F1E8", "#1C211F")
    private val key = tone("#FFFDF6", "#353C38")
    private val side = tone("#DFE2D4", "#414C45")
    private val deep = tone("#3B5E46", "#A1C8A9")
    private val ink = tone("#292E25", "#F6F6EF")
    private val muted = tone("#656B5D", "#C0C9C1")
    private val accentInk = tone("#FFFEFA", "#16291A")
    private val pressedColor = tone("#B3CCB5", "#5C7562")
    private fun dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()
    private val gap = dp(2)
    private fun shape(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(9).toFloat()
    }
    private fun paint(view: View, bg: Int) {
        view.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(pressedColor))
            addState(intArrayOf(), shape(bg))
        }
    }
    private fun row(vertical: Boolean = false) = LinearLayout(ime).apply {
        orientation = if (vertical) VERTICAL else HORIZONTAL
        gravity = Gravity.CENTER
        isMotionEventSplittingEnabled = true
    }
    private fun LinearLayout.cell(v: View, weight: Float = 1f, margin: Int = gap) {
        val p = if (orientation == HORIZONTAL) LayoutParams(0, -1, weight) else LayoutParams(-1, 0, weight)
        p.setMargins(margin, margin, margin, margin)
        addView(v, p)
    }
    private fun textView(label: String, size: Int, color: Int) = TextView(ime).apply {
        text = label
        setTextColor(color)
        gravity = Gravity.CENTER
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size.toFloat())
        if (android.os.Build.VERSION.SDK_INT >= 26 && size > 11) {
            setAutoSizeTextTypeUniformWithConfiguration(10, size, 1, TypedValue.COMPLEX_UNIT_DIP)
        }
    }
    private fun button(label: String, bg: Int = key, size: Int = 17, click: () -> Unit): TextView =
        textView(label, size, if (bg == deep) accentInk else ink).also { v ->
            paint(v, bg)
            if (bg == key) v.elevation = dp(1).toFloat()
            v.isSoundEffectsEnabled = false
            v.setOnClickListener {
                InputFeedbackManager.keyPressVibrate(it)
                InputFeedbackManager.keyPressSound()
                click()
            }
        }
    private val bar = row()
    private val body = row(true)
    private val footer = row()
    private var rail: LinearLayout? = null
    private var actionKey: TextView? = null
    private var splitKey: TextView? = null
    private var lastRail = ""
    private var schema = false
    private var probe: Job? = null

    // setNullInputType is queued on editor entry. Wait for it, then check the
    // live Rime session. A session may still be starting after first deploy.
    private fun checkSchema() {
        val token = epoch
        probe?.cancel()
        probe = ime.lifecycleScope.launch {
            for (pause in listOf(0L, 180L, 550L, 1600L)) {
                if (pause != 0L) kotlinx.coroutines.delay(pause)
                if (retired || !usable || token != epoch) break
                var ready = false
                ime.postRimeJob {
                    val current = selectedSchemaId()
                    if (current.isNotEmpty() && current != ".default") {
                        withContext(Dispatchers.Main.immediate) {
                            if (!retired && token == epoch) {
                                ready = true
                                schema = current == "rime_qiuqiu"
                                activate()
                            }
                        }
                    }
                }.join()
                if (ready) break
            }
        }
    }

    init {
        visibility = GONE
        isClickable = true
        orientation = VERTICAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        setBackgroundColor(paper)
        setPadding(dp(4), 0, dp(4), dp(3))
        cell(bar, .87f, 0)
        cell(body, 3f, 0)
        cell(footer, .94f, 0)
    }

    fun start(info: EditorInfo, restarting: Boolean) {
        epoch++
        val type = info.inputType and InputType.TYPE_MASK_CLASS
        val variant = info.inputType and InputType.TYPE_MASK_VARIATION
        usable = type != InputType.TYPE_NULL && info.imeOptions and EditorInfo.IME_FLAG_FORCE_ASCII == 0 &&
            !(type == InputType.TYPE_CLASS_TEXT && variant in listOf(
                InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            )) && !(type == InputType.TYPE_CLASS_NUMBER && variant == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        if (!restarting) {
            standard = false
            mode = when {
                type == InputType.TYPE_CLASS_NUMBER || type == InputType.TYPE_CLASS_DATETIME || type == InputType.TYPE_CLASS_PHONE -> Mode.NUM
                type == InputType.TYPE_CLASS_TEXT && variant in listOf(
                    InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI,
                    InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                ) -> Mode.EN
                else -> chinese
            }
            origin = chinese
        }
        enterLabel = if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) "换行" else
            when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
                EditorInfo.IME_ACTION_SEND -> "发送"
                EditorInfo.IME_ACTION_SEARCH -> "搜索"
                EditorInfo.IME_ACTION_GO -> "前往"
                EditorInfo.IME_ACTION_DONE -> "完成"
                EditorInfo.IME_ACTION_NEXT -> "下一项"
                EditorInfo.IME_ACTION_PREVIOUS -> "上一项"
                else -> "换行"
            }
        panel = Panel.KEYS
        history.clear()
        jump = false
        shift = false
        composing = false
        raw = ""
        words = emptyArray()
        selStart = info.initialSelStart
        selEnd = info.initialSelEnd
        schema = usable && session.run { statusCached.schemaId == "rime_qiuqiu" }
        activate(true)
        if (usable) checkSchema()
        if (usable && data == null && loadJob?.isActive != true) {
            loadJob = ime.lifecycleScope.launch {
                val catalog = withContext(Dispatchers.IO) {
                    runCatching {
                        val file = DataManager.userDataDir.resolve("qq11.json")
                        require(file.length() in 1L..1048576L)
                        val doc = JSONObject(file.readText())
                        require(doc.getInt("format") == 1)
                        listOf("symbols", "extra", "emoji", "categories").forEach { doc.getJSONObject(it) }
                        doc to QiuSpelling(doc.items("syllables"))
                    }.getOrNull()
                } ?: return@launch
                if (!retired) {
                    data = catalog.first
                    spelling = catalog.second
                    activate(true)
                }
            }
        }
    }
    fun release() {
        retired = true
        epoch++
        probe?.cancel()
        loadJob?.cancel()
    }
    private fun activate(force: Boolean = false) {
        if (!usable || retired || data == null || standard || !schema) {
            visibility = GONE
            return
        }
        if (force || visibility != VISIBLE) {
            visibility = VISIBLE
            buildBoard()
            refreshJump()
        }
    }
    fun receive(message: RimeMessage<*>) {
        when (message) {
            is RimeMessage.SchemaMessage -> {
                schema = message.data.id == "rime_qiuqiu"
                activate()
            }
            is RimeMessage.StatusMessage -> {
                schema = message.data.schemaId == "rime_qiuqiu"
                activate()
            }
            else -> Unit
        }
        if (visibility != VISIBLE) return
        when (message) {
            is RimeMessage.BulkCandidatesMessage -> update(message.spelling, message.data.candidates, true)
            is RimeMessage.PagedCandidatesMessage -> update(message.spelling, message.data.candidates, false)
            else -> Unit
        }
    }
    private fun update(s: String, candidates: Array<CandidateProto>, all: Boolean) {
        raw = s
        words = candidates
        global = all
        composing = s.isNotEmpty() || candidates.isNotEmpty()
        if (!composing) {
            history.clear()
            refreshJump()
        }
        if (panel == Panel.CANDIDATES) {
            panel = Panel.KEYS
            buildBoard()
        } else if (panel == Panel.KEYS) {
            top()
            updateSides()
        }
    }
    fun selection(start: Int, end: Int) {
        selStart = start
        selEnd = end
        if (visibility == VISIBLE && !composing && isShown) refreshJump()
    }
    private fun next() = if (!usable || retired || selStart != selEnd) "" else
        ime.currentInputConnection?.getTextAfterCursor(1, 0)?.toString().orEmpty()
    private fun refreshJump() {
        if (!usable || visibility != VISIBLE) return
        val available = next().let { it.isNotEmpty() && it in "）》】" }
        if (jump != available) {
            jump = available
            updateAction()
        }
    }
    private fun moveOne(right: Boolean, position: Int = -1) {
        val ic = ime.currentInputConnection ?: return
        val where = if (position >= 0) position else if (selStart >= 0 && selEnd == selStart)
            selStart + (if (right) 1 else -1) else -1
        if (where >= 0 && ic.setSelection(where, where)) {
            selStart = where
            selEnd = where
        } else {
            ime.sendDownUpKeyEvent(if (right) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
        }
        post { refreshJump() }
    }
    private fun insert(s: String) {
        val ic = ime.currentInputConnection ?: return
        if (s.length == 1 && s in "）》】" && next() == s) {
            moveOne(true)
        } else if (s in QiuSpelling.pairs) {
            ic.beginBatchEdit()
            try {
                ime.commitText(s)
                // A relative move remains correct when a preceding commit changed the selection.
                ime.sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_LEFT)
            } finally { ic.endBatchEdit() }
            post { refreshJump() }
        } else ime.commitText(s)
    }
    private fun erase() {
        val ic = ime.currentInputConnection ?: return
        if (jump && selStart == selEnd) {
            val pair = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty() + next()
            if (pair in QiuSpelling.pairs && ic.deleteSurroundingText(1, 1)) return
        }
        ime.sendDownUpKeyEvent(KeyEvent.KEYCODE_DEL)
    }
    private fun job(action: suspend RimeApi.() -> Unit) {
        val token = epoch
        ime.postRimeJob {
            if (withContext(Dispatchers.Main.immediate) { !retired && token == epoch && visibility == VISIBLE }) {
                action()
            }
        }
    }
    private suspend fun editor(token: Int, action: () -> Unit) = withContext(Dispatchers.Main.immediate) {
        yield() // Drain any commit and inline-preedit messages before inserting punctuation.
        if (token == epoch && !retired && visibility == VISIBLE) action()
    }
    private fun flush(after: () -> Unit = {}) {
        val token = epoch
        job {
            if (statusCached.isComposing) {
                if (hasMenu) commitComposition() else clearComposition()
            }
            editor(token, after)
        }
    }
    private fun literal(s: String) {
        flush { insert(s) }
        if (panel != Panel.KEYS) show(Panel.KEYS)
    }
    private fun space() {
        val token = epoch
        job {
            if (statusCached.isComposing) processKey(32) else editor(token) { insert(" ") }
        }
    }
    private fun back() {
        val token = epoch
        job {
            if (statusCached.isComposing) {
                val current = pendingSpelling()
                val undo = history.lastOrNull()
                if (undo != null && current == undo.first && replaceSpelling(current, undo.second)) {
                    history.remove(undo)
                } else processKey(0xff08)
            } else editor(token) { erase() }
        }
    }
    private fun backKey(): TextView = button("退格", side, 15, ::back).apply {
        setOnLongClickListener { b ->
            val repeat = object : Runnable {
                override fun run() {
                    if (b.isPressed && b.isShown && b.isAttachedToWindow && !retired) {
                        back()
                        b.postDelayed(this, 73L)
                    }
                }
            }
            b.post(repeat)
            true
        }
    }
    private fun digit(n: Int) {
        job {
            if (statusCached.isAsciiMode) setRuntimeOption("ascii_mode", false)
            val current = pendingSpelling()
            if (current.any { it in 'a'..'z' } && current.all { it in 'a'..'z' || it in '2'..'9' || it == '\'' }) {
                replaceSpelling(current, spelling.appendDigit(current, '0' + n))
            } else if (current.length < 127) {
                processKey(0xffbd + n, 12u)
            }
        }
    }
    private fun setSpelling(old: String, new: String) {
        job {
            if (replaceSpelling(old, new)) {
                if (history.size >= 64) history.clear()
                history.add(new to old)
            }
        }
    }
    private fun split() {
        if (raw.isEmpty()) return
        val new = if (raw.endsWith("'")) raw.dropLast(1) else "$raw'"
        if (new.isNotEmpty()) setSpelling(raw, new)
    }
    private fun choose(index: Int, all: Boolean, current: String) {
        if (panel == Panel.CANDIDATES) show(Panel.KEYS)
        job { if (pendingSpelling() == current) selectCandidate(index, all) }
    }
    private fun change(target: Mode) {
        if (mode != target) flush()
        if (target == Mode.NUM && mode != Mode.NUM) origin = mode
        if (target == Mode.NINE || target == Mode.FULL) chinese = target
        mode = target
        shift = false
        show(Panel.KEYS)
    }
    private fun show(target: Panel) {
        panel = target
        topic = ""
        section = when (panel) {
            Panel.SYMBOL -> if (mode == Mode.EN) "英文" else "中文"
            Panel.EMOJI -> "常用"
            else -> ""
        }
        buildBoard()
    }

    private fun buildBoard() {
        actionKey = null
        splitKey = null
        rail = null
        lastRail = ""
        body.removeAllViews()
        footer.removeAllViews()
        top()
        when (panel) {
            Panel.KEYS -> when (mode) {
                Mode.NINE -> nine()
                Mode.EN, Mode.FULL -> letters()
                Mode.NUM -> numbers()
            }
            Panel.LAYOUT -> layouts()
            Panel.SYMBOL, Panel.EMOJI -> tiles()
            Panel.CANDIDATES -> expanded()
        }
        controls()
        updateSides()
    }

    private fun top() {
        bar.removeAllViews()
        when {
            panel == Panel.SYMBOL || panel == Panel.EMOJI -> {
                val tabs = if (panel == Panel.SYMBOL) listOf("中文","英文","数学","其他")
                    else listOf("常用","笑脸","手势","颜文字","更多")
                for (name in tabs) {
                    val selected = name == section
                    val label = if (selected && topic.isNotEmpty()) "$topic ▾" else name
                    bar.cell(button(label, if (selected) deep else paper, 15) {
                        topic = ""
                        section = name
                        buildBoard()
                    })
                }
            }
            panel == Panel.CANDIDATES -> {
                bar.cell(button("上一页", side, 14) { if (page > 0) requestPage(page - 1) })
                bar.cell(textView("第 " + (page + 1) + " 页", 14, muted))
                bar.cell(button("下一页", side, 14) { requestPage(page + 1) })
                bar.cell(button("收起", deep, 14) { show(Panel.KEYS) })
            }
            panel == Panel.LAYOUT -> {
                bar.cell(textView("选择键盘", 15, muted), 2f)
                bar.cell(button("返回", side, 15) { show(Panel.KEYS) })
            }
            composing -> {
                val current = raw
                val all = global
                if (words.isEmpty()) bar.cell(textView(current, 17, muted))
                for ((idx, cand) in words.take(5).withIndex()) {
                    val tile = candidate(cand, idx == 0) { choose(idx, all, current) }
                    bar.cell(tile, if (cand.text.length > 2) 1.45f else 1f, 0)
                }
                if (words.size >= 5) {
                    bar.addView(button("更多", paper, 14) { requestPage(0) }, LayoutParams(dp(44), -1))
                }
            }
            else -> {
                val line = when (mode) {
                    Mode.EN -> QiuSpelling.english
                    Mode.NUM -> listOf("%","+","−","×","÷","=")
                    else -> listOf("、","；","：") + QiuSpelling.pairs
                }
                for (s in line) bar.cell(button(s, paper, 19) { literal(s) }, 1f, 0)
            }
        }
    }
    private fun candidate(c: CandidateProto, first: Boolean, click: () -> Unit): View {
        val box = row(true)
        val hint = c.comment.trim().removeSurrounding("［","］")
        if (hint.isNotEmpty()) box.cell(textView(hint, 11, muted), .68f, 0)
        box.cell(textView(c.text, 18, if (first) deep else ink), 1.1f, 0)
        paint(box, paper)
        box.contentDescription = c.text + " " + hint
        box.setOnClickListener {
            InputFeedbackManager.keyPressVibrate(it)
            click()
        }
        return box
    }
    private var pageWords = emptyArray<CandidateProto>()
    private fun requestPage(n: Int) {
        val token = epoch
        val current = raw
        val from = panel
        job {
            if (current != pendingSpelling()) return@job
            val list = getCandidates(25 * n, 25)
            editor(token) {
                if (current == raw && list.isNotEmpty() && from == panel) {
                    page = n
                    pageWords = list
                    show(Panel.CANDIDATES)
                }
            }
        }
    }
    private fun expanded() {
        val current = raw
        val cells = pageWords.mapIndexed { i, c ->
            val idx = i + 25 * page
            candidate(c, idx == 0) { choose(idx, true, current) }
        }
        grid(cells, 5, 50)
    }
    private fun nine() {
        val columns = row()
        body.cell(columns, 1f, 0)
        val strip = ScrollView(ime).apply {
            isFillViewport = true
            background = shape(side)
            isVerticalScrollBarEnabled = true
        }
        val content = row(true)
        rail = content
        strip.addView(content, FrameLayout.LayoutParams(-1, -2))
        columns.cell(strip)
        val pad = row(true)
        columns.cell(pad, 4.5f, 0)
        for (line in 0..2) {
            val lineView = row()
            pad.cell(lineView, 1f, 0)
            for (n in (1 + 3 * line)..(3 + 3 * line)) {
                if (n == 1) {
                    val b = button("分词", side, 15, ::split)
                    splitKey = b
                    lineView.cell(b)
                } else {
                    val box = FrameLayout(ime)
                    val b = button(QiuSpelling.groups[n].uppercase(), key, 18) { digit(n) }
                    b.setOnLongClickListener { literal(n.toString()); true }
                    box.addView(b, FrameLayout.LayoutParams(-1, -1))
                    box.addView(textView(n.toString(), 11, muted).apply {
                        elevation = dp(2).toFloat()
                    }, FrameLayout.LayoutParams(dp(18), dp(17), Gravity.TOP or Gravity.END))
                    lineView.cell(box)
                }
            }
        }
        val tools = row(true)
        columns.cell(tools, 1f, 0)
        tools.cell(backKey())
        tools.cell(makeAction())
        tools.cell(button("表情", side, 15) { show(Panel.EMOJI) })
    }
    private fun makeAction() = button("键盘", side, 15) {
        when {
            composing -> job { clearComposition() }
            jump -> if (next().let { it.isNotEmpty() && it in "）》】" }) moveOne(true) else refreshJump()
            else -> show(Panel.LAYOUT)
        }
    }.also { actionKey = it }
    private fun updateAction() {
        val b = actionKey ?: return
        val active = jump && !composing
        b.text = if (composing) "重输" else if (active) "跳出" else "键盘"
        b.setTextColor(if (active) accentInk else ink)
        paint(b, if (active) deep else side)
    }
    private fun updateSides() {
        updateAction()
        splitKey?.apply {
            isEnabled = composing
            alpha = if (composing) 1f else .37f
        }
        val strip = rail ?: return
        val state = if (composing) "compose$raw" else "idle"
        if (lastRail == state) return
        lastRail = state
        strip.removeAllViews()
        val source = raw
        val options = if (composing) spelling.options(source) else emptyList()
        fun addChoice(b: View) {
            if (options.size <= 4) strip.cell(b, 1f, 0)
            else strip.addView(b, LayoutParams(-1, dp(39)))
        }
        if (composing) {
            if (options.isEmpty()) addChoice(textView("分词", 13, muted))
            for (opt in options) {
                addChoice(button(opt.label, if (opt.selected) deep else side, 16) {
                    setSpelling(source, opt.raw)
                })
            }
        } else for (ch in "，。？！") addChoice(button(ch.toString(), side, 20) { literal(ch.toString()) })
        (strip.parent as? ScrollView)?.scrollTo(0, 0)
    }
    private fun letters() {
        for (line in listOf("qwertyuiop","asdfghjkl","zxcvbnm")) {
            val r = row()
            body.cell(r, 1f, 0)
            if (line.length == 9) {
                r.cell(View(ime), .5f, 0)
            }
            if (line.length == 7) {
                val action = if (mode == Mode.EN) button("⇧", if (shift) deep else side, 20) {
                    shift = !shift
                    buildBoard()
                } else makeAction()
                r.cell(action, 1.5f)
            }
            for (c in line) {
                val label = if (shift) c.uppercase() else c.toString()
                r.cell(button(label, key, 18) {
                    if (mode == Mode.EN) {
                        literal(label)
                        if (shift) {
                            shift = false
                            buildBoard()
                        }
                    } else job {
                        if (statusCached.isAsciiMode) setRuntimeOption("ascii_mode", false)
                        processKey(c.code)
                    }
                }, 1f, dp(1))
            }
            if (line.length == 9) r.cell(View(ime), .5f, 0)
            if (line.length == 7) r.cell(backKey(), 1.5f)
        }
    }
    private fun numbers() {
        for (line in listOf(listOf("-","1","2","3","退格"),listOf("/","4","5","6","空格"),listOf(":","7","8","9","."))) {
            val r = row()
            body.cell(r, 1f, 0)
            line.forEachIndexed { i, s ->
                val b = when (s) {
                    "退格" -> backKey()
                    "空格" -> button(s, side, 15, ::space)
                    else -> button(s, if (i in 1..3) key else side, 20) { literal(s) }
                }
                r.cell(b, if (i in 1..3) 1.5f else 1f)
            }
        }
    }
    private fun layouts() {
        val a = row()
        val b = row()
        val c = row()
        for (r in listOf(a,b,c)) body.cell(r, 1f, 0)
        a.cell(button("中文九键", if (chinese == Mode.NINE) deep else key) { change(Mode.NINE) })
        a.cell(button("中文26键", if (chinese == Mode.FULL) deep else key) { change(Mode.FULL) })
        b.cell(button("英文") { change(Mode.EN) })
        b.cell(button("数字") { change(Mode.NUM) })
        c.cell(button("原键盘", side, 15) {
            standard = true
            visibility = GONE
        })
        c.cell(button("表情", side, 15) { show(Panel.EMOJI) })
        c.cell(backKey())
    }
    private fun JSONObject.items(name: String): List<String> {
        val arr = optJSONArray(name) ?: return emptyList()
        return List(arr.length()) { arr.optString(it) }.filter { it.isNotEmpty() }
    }
    private fun tiles() {
        val doc = data ?: return
        val face = panel == Panel.EMOJI
        val groups = doc.getJSONObject(if (face) "categories" else "extra")
        val menu = topic.isEmpty() && section == (if (face) "更多" else "其他")
        val kao = section == "颜文字"
        if (menu) {
            val choices = groups.keys().asSequence().map { name ->
                button(name, key, 14) {
                    topic = name
                    buildBoard()
                }
            }.toList()
            grid(choices, 4, 45)
        } else {
            val items = if (topic.isEmpty()) doc.getJSONObject(if (face) "emoji" else "symbols").items(section)
                else groups.items(topic)
            val columns = if (kao || items.any { it.length > 11 }) 2 else if (face) 6 else 5
            grid(items.map { s -> button(s, key, if (kao) 16 else if (face) 23 else 19) { literal(s) } }, columns, 44)
        }
    }
    private fun grid(entries: List<View>, columns: Int, height: Int) {
        val scroll = ScrollView(ime)
        val inner = row(true)
        scroll.addView(inner, FrameLayout.LayoutParams(-1, -2))
        body.cell(scroll, 1f, 0)
        for (items in entries.chunked(columns)) {
            val line = row()
            items.forEach { line.cell(it) }
            repeat(columns - items.size) { line.cell(View(ime)) }
            inner.addView(line, LayoutParams(-1, dp(height)))
        }
    }
    private fun controls() {
        val tray = panel != Panel.KEYS
        footer.cell(button(if (tray) "返回" else "符号", side, 15) {
            show(if (tray) Panel.KEYS else Panel.SYMBOL)
        })
        val num = mode == Mode.NUM && !tray
        val nextMode = if (num) origin else Mode.NUM
        val nextName = if (!num) "123" else if (origin == Mode.EN) "英文" else "中文"
        footer.cell(button(nextName, key, 16) { change(nextMode) }, 1.5f)
        footer.cell(if (num) button("0", key, 20) { literal("0") } else button("空格", key, 16, ::space), 1.5f)
        val toChinese = mode == Mode.EN || (num && origin == Mode.EN)
        footer.cell(button(if (toChinese) "中文" else "英文", key, 16) {
            change(if (toChinese) chinese else Mode.EN)
        }, 1.5f)
        footer.cell(button(enterLabel, deep, 15) { flush { ime.handleReturnKey() } })
    }
}
