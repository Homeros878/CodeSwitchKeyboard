package am.homeros.codeswitch.ime

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import am.homeros.codeswitch.EngineHolder
import am.homeros.codeswitch.engine.CodeSwitchEngine
import am.homeros.codeswitch.engine.Kind
import am.homeros.codeswitch.engine.SuggestResult
import am.homeros.codeswitch.engine.Suggestion

class CodeSwitchIME : InputMethodService(), KeyboardView.Listener, SuggestionBar.Listener {

    private lateinit var kb: KeyboardView
    private lateinit var bar: SuggestionBar
    private var engine: CodeSwitchEngine? = null
    private val main = Handler(Looper.getMainLooper())

    /** The word being typed (shown underlined in the text field). */
    private val composing = StringBuilder()
    private var letterLayoutId = Layouts.ID_HY
    private var shiftByAuto = false
    private var lastShiftTap = 0L
    private var suggestionsOn = true
    private var autoCorrectField = true
    private var lastResult: SuggestResult? = null
    private var lastPredictions: List<Suggestion> = emptyList()
    private var predLang: am.homeros.codeswitch.engine.Lang? = null
    /** Last autocorrection (typed -> corrected): backspace right after it restores the typed word. */
    private var undo: Pair<String, String>? = null
    private var spaceWasAuto = false
    private var lastKeySpace = false
    private var commitsSinceSave = 0

    override fun onCreate() {
        super.onCreate()
        EngineHolder.get(this) {
            engine = it
            applyFieldSettings()
            updateSuggestions()
        }
    }

    override fun onCreateInputView(): View {
        bar = SuggestionBar(this, this)
        kb = KeyboardView(this, this)
        kb.layout = Layouts.byId(EngineHolder.prefs(this).getInt(EngineHolder.K_LAYOUT, Layouts.ID_HY))
        updateSpaceLabel()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF16171B.toInt())
            // Android 15 draws the keyboard behind the navigation bar: keep the keys above it.
            setOnApplyWindowInsetsListener { v, insets ->
                val bottom = if (Build.VERSION.SDK_INT >= 30) {
                    insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                } else {
                    @Suppress("DEPRECATION") insets.systemWindowInsetBottom
                }
                v.setPadding(0, 0, 0, bottom)
                insets
            }
            addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(kb, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (!::kb.isInitialized) return
        val prefs = EngineHolder.prefs(this)
        kb.haptics = prefs.getBoolean(EngineHolder.K_HAPTIC, true)
        letterLayoutId = prefs.getInt(EngineHolder.K_LAYOUT, Layouts.ID_HY)
        composing.setLength(0)
        undo = null; spaceWasAuto = false; lastKeySpace = false; shiftByAuto = false
        kb.shift = ShiftState.OFF

        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val flags = info.inputType and InputType.TYPE_MASK_FLAGS
        val password = (cls == InputType.TYPE_CLASS_TEXT && variation in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        )) || (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        suggestionsOn = cls == InputType.TYPE_CLASS_TEXT && !password
        autoCorrectField = suggestionsOn &&
            variation !in setOf(
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_URI, InputType.TYPE_TEXT_VARIATION_FILTER,
            ) && (flags and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0

        kb.layout = when (cls) {
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> Layouts.SYMBOLS
            else -> Layouts.byId(letterLayoutId)
        }
        kb.enterLabel = enterLabelFor(info)
        applyFieldSettings()
        updateSpaceLabel()
        updateShift()
        updateSuggestions()
    }

    private fun applyFieldSettings() {
        val e = engine ?: return
        EngineHolder.applySettings(this)
        e.settings.autoCorrect = e.settings.autoCorrect && autoCorrectField
        if (!autoCorrectField) e.settings.autoTranslit = false
        e.settings.learn = e.settings.learn && suggestionsOn
    }

    override fun onFinishInput() {
        super.onFinishInput()
        composing.setLength(0)
        undo = null
        EngineHolder.save(this)
    }

    override fun onDestroy() {
        EngineHolder.save(this)
        super.onDestroy()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (composing.isNotEmpty() && (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) {
            // The user moved the cursor away from the word being typed.
            composing.setLength(0)
            currentInputConnection?.finishComposingText()
            undo = null
            updateSuggestions()
        }
        if (composing.isEmpty()) updateShift()
    }

    // ------------------------------------------------------------------ keys

    override fun onKey(key: Key) {
        val ic = currentInputConnection ?: return
        when (key.code) {
            Layouts.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                kb.shift = when (kb.shift) {
                    ShiftState.OFF -> ShiftState.ON
                    ShiftState.ON -> if (now - lastShiftTap < 350 && !shiftByAuto) ShiftState.LOCK else ShiftState.OFF
                    ShiftState.LOCK -> ShiftState.OFF
                }
                lastShiftTap = now
                shiftByAuto = false
                refreshPredictionCase()
            }
            Layouts.DELETE -> handleDelete(ic)
            Layouts.ENTER -> handleEnter(ic)
            Layouts.SPACE -> handleSpace(ic)
            Layouts.SYM -> kb.layout = Layouts.SYMBOLS
            Layouts.SYM2 -> kb.layout = Layouts.SYMBOLS2
            Layouts.ABC -> { kb.layout = Layouts.byId(letterLayoutId); updateShift() }
            Layouts.LANG -> toggleLanguage()
            else -> handleText(ic, key.out)
        }
    }

    override fun onLongPress(key: Key): Boolean {
        val ic = currentInputConnection ?: return false
        return when {
            key.code == Layouts.SHIFT -> { kb.shift = ShiftState.LOCK; shiftByAuto = false; true }
            key.code == Layouts.SPACE || key.code == Layouts.LANG -> {
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker(); true
            }
            key.alt != null -> { handleText(ic, key.alt); true }
            else -> false
        }
    }

    override fun onDeleteRepeat() {
        currentInputConnection?.let { handleDelete(it) }
    }

    private fun isWordChar(c: Char) = c.isLetter() || c == '\'' || c == '’'

    private fun handleText(ic: InputConnection, raw: String) {
        val t = if (kb.layout.letters && kb.shift != ShiftState.OFF) KeyboardView.upper(raw, kb.shift) else raw
        undo = null
        lastKeySpace = false
        val wordChar = t.isNotEmpty() && t.all { it.isLetter() } ||
            (composing.isNotEmpty() && (t == "'" || t == "’"))
        if (wordChar && suggestionsOn) {
            composing.append(t)
            ic.setComposingText(composing, 1)
        } else if (wordChar) {
            ic.commitText(t, 1)
        } else {
            val punct = t.length == 1 && t[0] in ".,!?;:։՝)…"
            if (composing.isNotEmpty()) commitComposing(ic, autocorrect = punct)
            if (punct && spaceWasAuto && ic.getTextBeforeCursor(1, 0)?.toString() == " ") {
                ic.deleteSurroundingText(1, 0)  // "word ," -> "word,"
            }
            ic.commitText(t, 1)
        }
        spaceWasAuto = false
        if (kb.shift == ShiftState.ON) { kb.shift = ShiftState.OFF; shiftByAuto = false }
        if (!wordChar) updateShift()
        updateSuggestions()
    }

    private fun commitComposing(ic: InputConnection, autocorrect: Boolean, trailing: String = "") {
        val typed = composing.toString()
        val prev = prevWords(ic)
        var final = typed
        val e = engine
        if (e != null && autocorrect && suggestionsOn) {
            e.suggest(typed, prev).autoCorrect?.let { final = it.text }
        }
        ic.commitText(final + trailing, 1)
        composing.setLength(0)
        undo = if (final != typed) typed to final else null
        if (e != null && suggestionsOn) e.learn(prev.lastOrNull(), final)
        maybeSave()
    }

    private fun handleSpace(ic: InputConnection) {
        if (composing.isNotEmpty()) {
            commitComposing(ic, autocorrect = true, trailing = " ")
            lastKeySpace = true
            spaceWasAuto = false
            updateShift(); updateSuggestions()
            return
        }
        if (lastKeySpace && suggestionsOn) {
            val b = ic.getTextBeforeCursor(2, 0)?.toString()
            if (b != null && b.length == 2 && b[1] == ' ' && b[0].isLetterOrDigit()) {
                // Double space -> ". "
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                lastKeySpace = false; undo = null
                updateShift(); updateSuggestions()
                return
            }
        }
        ic.commitText(" ", 1)
        lastKeySpace = true
        spaceWasAuto = false
        undo = null
        updateShift(); updateSuggestions()
    }

    private fun handleDelete(ic: InputConnection) {
        lastKeySpace = false
        spaceWasAuto = false
        val u = undo
        undo = null
        if (u != null && composing.isEmpty()) {
            val b = ic.getTextBeforeCursor(u.second.length + 1, 0)?.toString()
            if (b == u.second + " " || b == u.second) {
                // Undo the autocorrection and remember the user's spelling.
                ic.beginBatchEdit()
                ic.deleteSurroundingText(b.length, 0)
                composing.append(u.first)
                ic.setComposingText(composing, 1)
                ic.endBatchEdit()
                engine?.rejectCorrection(u.first)
                updateSuggestions()
                return
            }
        }
        if (composing.isNotEmpty()) {
            val cut = composing.offsetByCodePoints(composing.length, -1)
            composing.setLength(cut)
            if (composing.isEmpty()) ic.commitText("", 1) else ic.setComposingText(composing, 1)
            updateSuggestions()
            if (composing.isEmpty()) updateShift()
            return
        }
        val sel = ic.getSelectedText(0)
        if (!sel.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else if (ic.getTextBeforeCursor(1, 0).isNullOrEmpty()) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        } else {
            ic.deleteSurroundingTextInCodePoints(1, 0)
            if (suggestionsOn) recomposeWordBeforeCursor(ic)
        }
        updateShift()
        updateSuggestions()
    }

    /** After backspacing into a word, make it editable again so suggestions come back. */
    private fun recomposeWordBeforeCursor(ic: InputConnection) {
        val before = ic.getTextBeforeCursor(48, 0)?.toString() ?: return
        val after = ic.getTextAfterCursor(1, 0)?.toString() ?: ""
        if (after.isNotEmpty() && isWordChar(after[0])) return
        var i = before.length
        while (i > 0 && isWordChar(before[i - 1])) i--
        val w = before.substring(i)
        if (w.isEmpty() || (i == 0 && before.length >= 48)) return
        ic.beginBatchEdit()
        ic.deleteSurroundingText(w.length, 0)
        composing.append(w)
        ic.setComposingText(composing, 1)
        ic.endBatchEdit()
    }

    private fun handleEnter(ic: InputConnection) {
        if (composing.isNotEmpty()) commitComposing(ic, autocorrect = true)
        lastKeySpace = false; spaceWasAuto = false; undo = null
        val info = currentInputEditorInfo
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val noAction = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (!noAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            sendKeyChar('\n')
        }
        updateShift(); updateSuggestions()
    }

    private fun toggleLanguage() {
        letterLayoutId = if (letterLayoutId == Layouts.ID_HY) Layouts.ID_EN else Layouts.ID_HY
        EngineHolder.prefs(this).edit().putInt(EngineHolder.K_LAYOUT, letterLayoutId).apply()
        kb.layout = Layouts.byId(letterLayoutId)
        updateSpaceLabel()
        updateShift()
    }

    private fun updateSpaceLabel() {
        if (!::kb.isInitialized) return
        kb.spaceLabel = if (letterLayoutId == Layouts.ID_HY) "Հայերեն  ·  EN" else "English  ·  ՀԱՅ"
    }

    private fun enterLabelFor(info: EditorInfo): String {
        if ((info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return "⏎"
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> "➜"
            EditorInfo.IME_ACTION_SEARCH -> "🔍"
            EditorInfo.IME_ACTION_SEND -> "➤"
            EditorInfo.IME_ACTION_NEXT -> "⇥"
            EditorInfo.IME_ACTION_DONE -> "✓"
            else -> "⏎"
        }
    }

    private fun updateShift() {
        if (!::kb.isInitialized || !kb.layout.letters || kb.shift == ShiftState.LOCK || composing.isNotEmpty()) return
        val ic = currentInputConnection
        val info = currentInputEditorInfo
        val caps = ic != null && info != null && info.inputType != 0 && suggestionsOn &&
            ic.getCursorCapsMode(info.inputType) != 0
        if (caps) {
            if (kb.shift == ShiftState.OFF) { kb.shift = ShiftState.ON; shiftByAuto = true }
        } else if (shiftByAuto && kb.shift == ShiftState.ON) {
            kb.shift = ShiftState.OFF; shiftByAuto = false
        }
        refreshPredictionCase()
    }

    // ------------------------------------------------------------------ suggestions

    /** Last words before the cursor; empty at the start of a sentence. */
    private fun prevWords(ic: InputConnection): List<String> {
        var before = ic.getTextBeforeCursor(80, 0)?.toString() ?: return emptyList()
        if (composing.isNotEmpty() && before.endsWith(composing)) before = before.dropLast(composing.length)
        val trimmed = before.trimEnd()
        if (trimmed.isEmpty() || trimmed.last() in ".!?։" || before.substring(trimmed.length).contains('\n')) return emptyList()
        return trimmed.split(Regex("\\s+"))
            .map { it.trim { c -> !c.isLetterOrDigit() && c != '\'' } }
            .filter { it.isNotEmpty() }
            .takeLast(2)
    }

    private fun updateSuggestions() {
        if (!::bar.isInitialized) return
        val e = engine
        if (e == null) { bar.showMessage("Բառարանները բեռնվում են…"); return }
        if (!suggestionsOn) { lastResult = null; lastPredictions = emptyList(); bar.show(emptyList(), false, null); return }
        val ic = currentInputConnection ?: return
        val prev = prevWords(ic)
        if (composing.isNotEmpty()) {
            val r = e.suggest(composing.toString(), prev)
            lastResult = r
            bar.show(r.suggestions, r.autoCorrect != null, r.lang)
        } else {
            lastResult = null
            lastPredictions = e.predict(prev)
            predLang = e.contextLang(prev)
            refreshPredictionCase()
        }
    }

    private fun refreshPredictionCase() {
        if (!::bar.isInitialized || composing.isNotEmpty() || lastPredictions.isEmpty()) return
        val shown = if (kb.shift != ShiftState.OFF) lastPredictions.map { s ->
            s.copy(text = s.text.replaceFirstChar { it.uppercaseChar() })
        } else lastPredictions
        bar.show(shown, false, predLang)
    }

    override fun onPick(index: Int) {
        val ic = currentInputConnection ?: return
        val e = engine ?: return
        val prev = prevWords(ic)
        val text: String
        if (composing.isNotEmpty()) {
            val r = lastResult ?: return
            val s = r.suggestions.getOrNull(index) ?: return
            text = s.text
            if (s.kind == Kind.TYPED && r.autoCorrect != null) e.rejectCorrection(text)
            composing.setLength(0)
        } else {
            val s = lastPredictions.getOrNull(index) ?: return
            text = if (kb.shift != ShiftState.OFF) s.text.replaceFirstChar { it.uppercaseChar() } else s.text
        }
        ic.commitText("$text ", 1)
        e.learn(prev.lastOrNull(), text)
        undo = null
        spaceWasAuto = true
        lastKeySpace = false
        if (kb.shift == ShiftState.ON) { kb.shift = ShiftState.OFF; shiftByAuto = false }
        maybeSave()
        updateShift()
        updateSuggestions()
    }

    override fun onPickLong(index: Int) {
        val e = engine ?: return
        val s = (if (composing.isNotEmpty()) lastResult?.suggestions else lastPredictions)?.getOrNull(index) ?: return
        val k = s.text.lowercase()
        if (e.user.words.containsKey(k) || e.user.bigrams.values.any { it.containsKey(k) }) {
            e.user.forget(k)
            bar.showMessage("«${s.text}» — մոռացվեց")
            main.postDelayed({ updateSuggestions() }, 1300)
        }
    }

    override fun onBadge() {
        val p = EngineHolder.prefs(this)
        val on = !p.getBoolean(EngineHolder.K_AUTOTRANSLIT, false)
        p.edit().putBoolean(EngineHolder.K_AUTOTRANSLIT, on).apply()
        applyFieldSettings()
        bar.showMessage(if (on) "barev → բարև ավտոմատ՝ միացված" else "barev → բարև ավտոմատ՝ անջատված")
        main.postDelayed({ updateSuggestions() }, 1400)
    }

    private fun maybeSave() {
        if (++commitsSinceSave >= 25) { commitsSinceSave = 0; EngineHolder.save(this) }
    }
}
