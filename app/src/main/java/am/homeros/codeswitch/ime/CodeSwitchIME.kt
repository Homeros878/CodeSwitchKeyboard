package am.homeros.codeswitch.ime

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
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
import android.widget.FrameLayout
import android.widget.LinearLayout
import am.homeros.codeswitch.EngineHolder
import am.homeros.codeswitch.MainActivity
import am.homeros.codeswitch.engine.CodeSwitchEngine
import am.homeros.codeswitch.engine.GestureDecoder
import am.homeros.codeswitch.engine.Kind
import am.homeros.codeswitch.engine.Lang
import am.homeros.codeswitch.engine.SuggestResult
import am.homeros.codeswitch.engine.Suggestion

class CodeSwitchIME : InputMethodService(), KeyboardView.Listener, SuggestionBar.Listener,
    EmojiPanel.Listener, ClipboardPanel.Listener, VoiceInput.Callback {

    private lateinit var root: ThemedRoot
    private lateinit var kb: KeyboardView
    private lateinit var bar: SuggestionBar
    private lateinit var emoji: EmojiPanel
    private lateinit var clipPanel: ClipboardPanel
    private lateinit var clips: ClipboardHistory
    private lateinit var voice: VoiceInput
    private var engine: CodeSwitchEngine? = null
    private val main = Handler(Looper.getMainLooper())

    private enum class Panel { KEYS, EMOJI, CLIP }
    private var panel = Panel.KEYS

    /** The word being typed (shown underlined in the text field). */
    private val composing = StringBuilder()
    private var letterLayoutId = Layouts.ID_HY
    private var numberRow = false
    private var shiftByAuto = false
    private var lastShiftTap = 0L
    private var suggestionsOn = true
    private var autoCorrectField = true
    private var lastResult: SuggestResult? = null
    private var lastPredictions: List<Suggestion> = emptyList()
    private var predLang: Lang? = null
    /** Last autocorrection (typed -> corrected): backspace right after it restores the typed word. */
    private var undo: Pair<String, String>? = null
    private var spaceWasAuto = false
    private var lastKeySpace = false
    private var commitsSinceSave = 0

    /** Last swiped word ("word ") and its alternatives, shown in the strip until the next action. */
    private class GestureState(val committed: String, val alts: List<String>)
    private var gestureState: GestureState? = null
    private var voiceComposing = false

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClipboard() }

    override fun onCreate() {
        super.onCreate()
        clips = ClipboardHistory(this)
        voice = VoiceInput(this, this)
        try { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).addPrimaryClipChangedListener(clipListener) } catch (_: Exception) { }
        EngineHolder.get(this) {
            engine = it
            applyFieldSettings()
            updateSuggestions()
        }
    }

    override fun onDestroy() {
        try { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).removePrimaryClipChangedListener(clipListener) } catch (_: Exception) { }
        voice.stop()
        EngineHolder.save(this)
        super.onDestroy()
    }

    private fun captureClipboard() {
        try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return
            if (clip.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
            if (clip.itemCount == 0) return
            val text = clip.getItemAt(0).coerceToText(this)?.toString() ?: return
            clips.add(text)
            if (::clipPanel.isInitialized && panel == Panel.CLIP) clipPanel.refresh()
        } catch (_: Exception) { }
    }

    override fun onCreateInputView(): View {
        val prefs = EngineHolder.prefs(this)
        letterLayoutId = prefs.getInt(EngineHolder.K_LAYOUT, Layouts.ID_HY)
        numberRow = prefs.getBoolean(EngineHolder.K_NUMROW, false)
        bar = SuggestionBar(this, this)
        kb = KeyboardView(this, this)
        kb.layout = letterLayout()
        emoji = EmojiPanel(this, this)
        clipPanel = ClipboardPanel(this, clips, this)
        root = ThemedRoot(this).apply {
            orientation = LinearLayout.VERTICAL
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
        }
        val host = FrameLayout(this)
        host.addView(kb, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        host.addView(emoji, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 0))
        host.addView(clipPanel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 0))
        emoji.visibility = View.GONE
        clipPanel.visibility = View.GONE
        root.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(host, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        applyTheme()
        updateSpaceLabel()
        return root
    }

    override fun onEvaluateFullscreenMode() = false

    private fun letterLayout() = Layouts.byId(letterLayoutId, numberRow)

    private fun enabledLanguages(): List<Int> {
        val l = mutableListOf(Layouts.ID_HY, Layouts.ID_EN)
        if (EngineHolder.prefs(this).getBoolean(EngineHolder.K_RU, true)) l.add(Layouts.ID_RU)
        return l
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (!::kb.isInitialized) return
        val prefs = EngineHolder.prefs(this)
        kb.haptics = prefs.getBoolean(EngineHolder.K_HAPTIC, true)
        kb.swipeTyping = prefs.getBoolean(EngineHolder.K_SWIPE, true)
        numberRow = prefs.getBoolean(EngineHolder.K_NUMROW, false)
        letterLayoutId = prefs.getInt(EngineHolder.K_LAYOUT, Layouts.ID_HY)
        if (letterLayoutId !in enabledLanguages()) letterLayoutId = Layouts.ID_HY
        composing.setLength(0)
        undo = null; spaceWasAuto = false; lastKeySpace = false; shiftByAuto = false; gestureState = null
        kb.shift = ShiftState.OFF
        bar.toolbar = false
        showPanel(Panel.KEYS)
        applyTheme()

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
            else -> letterLayout()
        }
        kb.swipeTyping = kb.swipeTyping && suggestionsOn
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

    private fun applyTheme() {
        if (!::root.isInitialized) return
        var t = KbTheme.byId(EngineHolder.prefs(this).getString(EngineHolder.K_THEME, "dark"))
        if (t.id == "image" && !KbTheme.backgroundFile(this).exists()) t = KbTheme.DARK
        root.apply(t)
        kb.theme = t
        bar.applyTheme(t)
        emoji.applyTheme(t)
        clipPanel.applyTheme(t)
    }

    override fun onFinishInput() {
        super.onFinishInput()
        composing.setLength(0)
        undo = null
        gestureState = null
        if (::voice.isInitialized && voice.listening) voice.stop()
        voiceComposing = false
        EngineHolder.save(this)
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (voiceComposing) return
        if (composing.isNotEmpty() && (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) {
            // The user moved the cursor away from the word being typed.
            composing.setLength(0)
            currentInputConnection?.finishComposingText()
            undo = null
            gestureState = null
            updateSuggestions()
        }
        if (composing.isEmpty()) updateShift()
    }

    // ------------------------------------------------------------------ panels

    private fun showPanel(p: Panel) {
        if (!::kb.isInitialized) return
        panel = p
        val h = kb.height.takeIf { it > 0 } ?: kb.measuredHeight
        for (v in listOf(emoji, clipPanel)) {
            v.layoutParams = (v.layoutParams as FrameLayout.LayoutParams).apply { height = h }
        }
        kb.visibility = if (p == Panel.KEYS) View.VISIBLE else View.INVISIBLE
        emoji.visibility = if (p == Panel.EMOJI) View.VISIBLE else View.GONE
        clipPanel.visibility = if (p == Panel.CLIP) View.VISIBLE else View.GONE
        if (p == Panel.CLIP) clipPanel.refresh()
        if (p == Panel.EMOJI) emoji.select(if (EngineHolder.prefs(this).getString("emoji_recent", "").isNullOrEmpty()) 1 else 0)
    }

    override fun onEmoji(emoji: String) {
        val ic = currentInputConnection ?: return
        if (composing.isNotEmpty()) commitComposing(ic, autocorrect = false)
        gestureState = null; undo = null; spaceWasAuto = false; lastKeySpace = false
        ic.commitText(emoji, 1)
    }

    override fun onEmojiDelete() { currentInputConnection?.let { handleDelete(it) } }
    override fun onEmojiClose() { showPanel(Panel.KEYS); updateShift() }

    override fun onClipPick(text: String) {
        val ic = currentInputConnection ?: return
        if (composing.isNotEmpty()) commitComposing(ic, autocorrect = false)
        gestureState = null; undo = null
        ic.commitText(text, 1)
        showPanel(Panel.KEYS)
        updateSuggestions()
    }

    override fun onClipClose() { showPanel(Panel.KEYS) }

    // ------------------------------------------------------------------ keys

    override fun onKey(key: Key) {
        val ic = currentInputConnection ?: return
        if (voice.listening) voice.stop()
        if (key.code != 0 && key.code != Layouts.SHIFT) gestureState = null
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
            Layouts.ABC -> { kb.layout = letterLayout(); updateShift() }
            Layouts.LANG -> toggleLanguage()
            Layouts.EMOJI -> showPanel(Panel.EMOJI)
            else -> { gestureState = null; handleText(ic, key.out) }
        }
    }

    override fun onLongPress(key: Key): Boolean {
        val ic = currentInputConnection ?: return false
        return when {
            key.code == Layouts.SHIFT -> { kb.shift = ShiftState.LOCK; shiftByAuto = false; true }
            key.code == Layouts.SPACE || key.code == Layouts.LANG -> {
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker(); true
            }
            key.alt != null -> { gestureState = null; handleText(ic, key.alt); true }
            else -> false
        }
    }

    override fun onDeleteRepeat() {
        currentInputConnection?.let { handleDelete(it) }
    }

    override fun onCursor(steps: Int) {
        val ic = currentInputConnection ?: return
        if (composing.isNotEmpty()) { ic.finishComposingText(); composing.setLength(0) }
        undo = null; gestureState = null; spaceWasAuto = false; lastKeySpace = false
        val code = if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        repeat(kotlin.math.abs(steps)) { sendDownUpKeyEvents(code) }
    }

    override fun onDeleteWord() {
        val ic = currentInputConnection ?: return
        undo = null; gestureState = null; spaceWasAuto = false; lastKeySpace = false
        if (composing.isNotEmpty()) {
            composing.setLength(0)
            ic.commitText("", 1)
        } else {
            val b = ic.getTextBeforeCursor(64, 0)?.toString() ?: return
            var i = b.length
            while (i > 0 && b[i - 1].isWhitespace()) i--
            if (i > 0 && isWordChar(b[i - 1])) { while (i > 0 && isWordChar(b[i - 1])) i-- } else if (i > 0) i--
            val n = b.length - i
            if (n > 0) ic.deleteSurroundingText(n, 0)
        }
        updateShift()
        updateSuggestions()
    }

    override fun onGesture(path: List<GestureDecoder.P>) {
        val ic = currentInputConnection ?: return
        val e = engine ?: return
        if (voice.listening) voice.stop()
        if (composing.isNotEmpty()) commitComposing(ic, autocorrect = true, trailing = " ")
        val lang = when (letterLayoutId) { Layouts.ID_HY -> Lang.HY; Layouts.ID_RU -> Lang.RU; else -> Lang.EN }
        val prev = prevWords(ic)
        val words = GestureDecoder(e).decode(path, kb.letterCenters(), kb.keyWidth, lang, prev.lastOrNull())
        if (words.isEmpty()) { bar.showMessage("Բառը չճանաչվեց"); main.postDelayed({ updateSuggestions() }, 1200); return }
        val cased = words.map { w ->
            when (kb.shift) {
                ShiftState.LOCK -> w.uppercase()
                ShiftState.ON -> e.present(w, w.replaceFirstChar { it.uppercaseChar() })
                ShiftState.OFF -> e.present(w, w)
            }
        }
        val w = cased[0]
        val before = ic.getTextBeforeCursor(1, 0)?.toString() ?: ""
        if (before.isNotEmpty() && !before[0].isWhitespace() && before[0] !in "([«\"'") ic.commitText(" ", 1)
        ic.commitText("$w ", 1)
        e.learn(prev.lastOrNull(), w)
        gestureState = GestureState("$w ", cased)
        undo = null
        spaceWasAuto = true
        lastKeySpace = false
        if (kb.shift == ShiftState.ON) { kb.shift = ShiftState.OFF; shiftByAuto = false }
        maybeSave()
        updateShift()
        updateSuggestions()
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
        if (spaceWasAuto && ic.getTextBeforeCursor(1, 0)?.toString() == " ") {
            // A space was already added after a picked/swiped word.
            spaceWasAuto = false; lastKeySpace = true
            updateSuggestions()
            return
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
        gestureState = null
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
        val langs = enabledLanguages()
        val i = langs.indexOf(letterLayoutId)
        letterLayoutId = langs[(i + 1) % langs.size]
        EngineHolder.prefs(this).edit().putInt(EngineHolder.K_LAYOUT, letterLayoutId).apply()
        kb.layout = letterLayout()
        updateSpaceLabel()
        updateShift()
    }

    private fun updateSpaceLabel() {
        if (!::kb.isInitialized) return
        val langs = enabledLanguages()
        val next = langs[(langs.indexOf(letterLayoutId).coerceAtLeast(0) + 1) % langs.size]
        kb.spaceLabel = "${Layouts.displayName(letterLayoutId)}  ·  ${Layouts.shortName(next)}"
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
        val g = gestureState
        if (g != null && composing.isEmpty()) {
            lastResult = null
            lastPredictions = emptyList()
            bar.show(g.alts.take(3).map { Suggestion(it, Kind.CORRECTION, e.scriptOf(it)) }, true, e.scriptOf(g.alts[0]))
            return
        }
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
        if (!::bar.isInitialized || composing.isNotEmpty() || gestureState != null || lastPredictions.isEmpty()) return
        val shown = if (kb.shift != ShiftState.OFF) lastPredictions.map { s ->
            s.copy(text = s.text.replaceFirstChar { it.uppercaseChar() })
        } else lastPredictions
        bar.show(shown, false, predLang)
    }

    override fun onPick(index: Int) {
        val ic = currentInputConnection ?: return
        val e = engine ?: return
        val g = gestureState
        if (g != null && composing.isEmpty()) {
            // Replace the swiped word with the chosen alternative.
            val alt = g.alts.getOrNull(index) ?: return
            if ("$alt " != g.committed && ic.getTextBeforeCursor(g.committed.length, 0)?.toString() == g.committed) {
                ic.deleteSurroundingText(g.committed.length, 0)
                ic.commitText("$alt ", 1)
                e.learn(null, alt)
            }
            gestureState = null
            spaceWasAuto = true
            updateSuggestions()
            return
        }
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

    override fun onTool(tool: Int) {
        val p = EngineHolder.prefs(this)
        when (tool) {
            SuggestionBar.TOOL_CLIPBOARD -> {
                captureClipboard()
                showPanel(if (panel == Panel.CLIP) Panel.KEYS else Panel.CLIP)
            }
            SuggestionBar.TOOL_VOICE -> toggleVoice()
            SuggestionBar.TOOL_THEME -> {
                val ids = KbTheme.ALL.map { it.id }.filter { it != "image" || KbTheme.backgroundFile(this).exists() }
                val cur = p.getString(EngineHolder.K_THEME, "dark")
                val next = ids[(ids.indexOf(cur) + 1).mod(ids.size)]
                p.edit().putString(EngineHolder.K_THEME, next).apply()
                applyTheme()
            }
            SuggestionBar.TOOL_NUMBERS -> {
                numberRow = !numberRow
                p.edit().putBoolean(EngineHolder.K_NUMROW, numberRow).apply()
                if (kb.layout.letters) kb.layout = letterLayout()
                if (panel != Panel.KEYS) main.post { showPanel(panel) }
            }
            SuggestionBar.TOOL_SETTINGS -> openSettings(false)
        }
    }

    private fun openSettings(requestMic: Boolean) {
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_REQUEST_MIC, requestMic)
        startActivity(i)
    }

    // ------------------------------------------------------------------ voice

    private fun toggleVoice() {
        if (voice.listening) { voice.finish(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            bar.toolbar = false
            bar.showMessage("Թույլատրիր միկրոֆոնը հավելվածում")
            openSettings(true)
            return
        }
        if (!voice.available()) {
            bar.toolbar = false
            bar.showMessage("Ձայնային ճանաչում չկա (տեղադրիր Google հավելվածը)")
            return
        }
        val ic = currentInputConnection ?: return
        if (composing.isNotEmpty()) commitComposing(ic, autocorrect = false)
        gestureState = null
        val before = ic.getTextBeforeCursor(1, 0)?.toString() ?: ""
        if (before.isNotEmpty() && !before[0].isWhitespace()) ic.commitText(" ", 1)
        val tag = when (letterLayoutId) { Layouts.ID_HY -> "hy-AM"; Layouts.ID_RU -> "ru-RU"; else -> "en-US" }
        voice.start(tag)
    }

    override fun onVoicePartial(text: String) {
        val ic = currentInputConnection ?: return
        voiceComposing = true
        ic.setComposingText(text, 1)
    }

    override fun onVoiceFinal(text: String) {
        val ic = currentInputConnection ?: return
        ic.commitText("$text ", 1)
        voiceComposing = false
        engine?.learn(null, text.substringAfterLast(' '))
        spaceWasAuto = true
    }

    override fun onVoiceState(listening: Boolean, message: String?) {
        if (!::bar.isInitialized) return
        bar.voiceActive = listening
        if (!listening) {
            if (voiceComposing) { currentInputConnection?.finishComposingText(); voiceComposing = false }
            if (message != null) {
                bar.toolbar = false
                bar.showMessage(message)
                main.postDelayed({ updateSuggestions() }, 1600)
            } else {
                updateSuggestions()
            }
        }
    }

    private fun maybeSave() {
        if (++commitsSinceSave >= 25) { commitsSinceSave = 0; EngineHolder.save(this) }
    }
}
