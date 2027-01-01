package com.catime.ime

import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.catime.audio.CatSoundEngine
import com.catime.cat.CatSkinStore
import com.catime.cat.KeyboardLayoutMode
import com.catime.pinyin.Candidate
import com.catime.pinyin.OfflinePinyinEngine

/**
 * Android System InputMethodService for CatIME.
 * Supports Pinyin 9-Grid (T9 + left syllable filter), Pinyin 26-Key (uppercase display), and English 26-Key.
 */
class CatInputMethodService : InputMethodService() {

    private lateinit var pinyinEngine: OfflinePinyinEngine
    private lateinit var soundEngine: CatSoundEngine
    private var container: CatKeyboardContainer? = null
    private var skinPrefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    private val composingBuffer = StringBuilder()
    private var pinnedT9Syllable: String? = null
    private var currentCandidates: List<Candidate> = emptyList()
    private var strokePhraseMode = false
    private var defaultActionLabel: String = "发送"
    private var currentImeAction: Int = EditorInfo.IME_ACTION_UNSPECIFIED
    private var isPasswordField: Boolean = false

    private val t9PunctCycle = listOf("，", "。", "？", "！", "@", ".")
    private var t9PunctIndex = 0
    private var lastT9PunctTapMs = 0L
    private var lastEnglishSpaceMs = 0L

    override fun onCreate() {
        super.onCreate()
        pinyinEngine = OfflinePinyinEngine(this)
        soundEngine = CatSoundEngine(this)
        Thread { pinyinEngine.ensureLoaded() }.start()
        skinPrefListener = CatSkinStore.registerListener(
            context = this,
            onSkinChanged = { newSkin -> container?.setCatSkin(newSkin) },
            onLanguageChanged = {
                container?.refreshLocalization()
                refreshActionLabelForCurrentCopy()
            }
        )
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View {
        val root = CatKeyboardContainer(this, soundEngine)
        root.callbacks = object : CatKeyboardContainer.HostCallbacks {
            override fun onKeyPressed(key: KeySpec) = handleKey(key)
            override fun onCandidateSelected(candidate: Candidate) = commitCandidate(candidate)
            override fun onDirectTextInsert(text: String) {
                commitComposingIfNeeded()
                currentInputConnection?.commitText(text, 1)
            }
            override fun onLayoutModeChanged(mode: KeyboardLayoutMode) {
                resetComposing()
            }
            override fun onSwitchImeRequested() {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }
            override fun onHideKeyboardRequested() {
                requestHideSelf(0)
            }
            override fun onOpenSettingsRequested() {
                val intent = Intent(this@CatInputMethodService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
            }
            override fun onThemeChanged(isDark: Boolean, backgroundColor: Int) {
                syncSystemNavBar(isDark, backgroundColor)
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            root.setBottomSystemInset(navBottom)
            insets
        }

        syncSystemNavBar(root.isDarkTheme(), root.getCurrentThemeBackground())

        container = root
        return root
    }

    private fun syncSystemNavBar(isDark: Boolean, bgColor: Int) {
        window?.window?.let { win ->
            win.navigationBarColor = bgColor
            WindowInsetsControllerCompat(win, win.decorView).isAppearanceLightNavigationBars = !isDark
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lastT9PunctTapMs = 0L
        lastEnglishSpaceMs = 0L
        resetComposing()
        container?.refreshLocalization()
        applyEditorInfo(info)
        container?.setCatSkin(CatSkinStore.getSkin(this))
        container?.let { syncSystemNavBar(it.isDarkTheme(), it.getCurrentThemeBackground()) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        container?.applyConfiguration(newConfig)
        refreshActionLabelForCurrentCopy()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (composingBuffer.isNotEmpty()) {
            val noComposingInHost = (candidatesStart == -1 && candidatesEnd == -1)
            val cursorLeftComposing = (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)
            if (noComposingInHost || cursorLeftComposing) {
                clearComposingInternal(finishInHost = false)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && isInputViewShown && container?.handleBackPressed() == true) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        container?.onHideCleanup()
        resetComposing()
    }

    override fun onDestroy() {
        super.onDestroy()
        skinPrefListener?.let { CatSkinStore.unregisterListener(this, it) }
        soundEngine.release()
    }

    private fun applyEditorInfo(info: EditorInfo?) {
        val root = container ?: return
        val inputType = info?.inputType ?: InputType.TYPE_CLASS_TEXT
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val cls = inputType and InputType.TYPE_MASK_CLASS

        isPasswordField = (cls == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )) || (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)

        val preferAsciiEnglish = cls == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_URI ||
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
            )

        root.setFieldContext(isPassword = isPasswordField, preferAsciiEnglish = preferAsciiEnglish)

        val isNumericOrDateTime = (cls == InputType.TYPE_CLASS_NUMBER ||
            cls == InputType.TYPE_CLASS_PHONE ||
            cls == InputType.TYPE_CLASS_DATETIME)
        if (isNumericOrDateTime) {
            root.keyboardView.setSymbolsMode(true, forceAscii = true)
        } else {
            root.keyboardView.setSymbolsMode(false)
        }

        val imeOptions = info?.imeOptions ?: 0
        currentImeAction = imeOptions and EditorInfo.IME_MASK_ACTION
        refreshActionLabelForCurrentCopy()
    }

    private fun refreshActionLabelForCurrentCopy() {
        val copy = AppStrings.current(this)
        defaultActionLabel = when (currentImeAction) {
            EditorInfo.IME_ACTION_SEND -> copy.keySend
            EditorInfo.IME_ACTION_SEARCH -> copy.keySearch
            EditorInfo.IME_ACTION_GO -> copy.keyGo
            EditorInfo.IME_ACTION_NEXT -> copy.keyNext
            EditorInfo.IME_ACTION_DONE -> copy.keyDone
            else -> copy.keySend
        }
        updateActionButtonLabel()
    }

    private fun updateActionButtonLabel() {
        val kb = container?.keyboardView ?: return
        val copy = AppStrings.current(this)
        kb.setActionLabel(if (composingBuffer.isNotEmpty()) copy.keyConfirm else defaultActionLabel)
    }

    private fun handleKey(key: KeySpec) {
        val ic = currentInputConnection ?: return
        val root = container ?: return
        val kb = root.keyboardView
        val mode = kb.getLayoutMode()

        when (key.code) {
            KeyCode.CHAR -> {
                val ch = key.value
                val isAsciiLetter = ch.length == 1 && ch[0].lowercaseChar() in 'a'..'z'
                if (mode == KeyboardLayoutMode.PINYIN_26 && !kb.isSymbols() && !isPasswordField && isAsciiLetter) {
                    composingBuffer.append(ch.lowercase())
                    refreshCandidates()
                } else {
                    commitComposingIfNeeded()
                    ic.commitText(ch, 1)
                    if (kb.isShift() && mode == KeyboardLayoutMode.ENGLISH_26) {
                        kb.setShift(false)
                    }
                }
            }

            KeyCode.T9_DIGIT -> {
                val digit = key.value
                if (digit.length == 1 && digit[0] in '2'..'9' && !isPasswordField) {
                    composingBuffer.append(digit)
                    pinnedT9Syllable = null
                    refreshCandidates()
                }
            }

            KeyCode.T9_SYLLABLE -> {
                val syl = key.value
                if (composingBuffer.isNotEmpty() && syl.isNotEmpty()) {
                    pinnedT9Syllable = if (pinnedT9Syllable.equals(syl, ignoreCase = true)) null else syl
                    refreshCandidates()
                }
            }

            KeyCode.T9_PUNCT -> {
                commitComposingIfNeeded()
                val now = System.currentTimeMillis()
                val prevPunct = t9PunctCycle[t9PunctIndex]
                val before = ic.getTextBeforeCursor(prevPunct.length, 0)?.toString()
                if (now - lastT9PunctTapMs < 650L && before == prevPunct) {
                    // Multi-tap cycling on T9 '1' key: ， -> 。 -> ？ -> ！ -> @ -> .
                    t9PunctIndex = (t9PunctIndex + 1) % t9PunctCycle.size
                    ic.deleteSurroundingText(prevPunct.length, 0)
                    ic.commitText(t9PunctCycle[t9PunctIndex], 1)
                } else {
                    t9PunctIndex = 0
                    ic.commitText(t9PunctCycle[0], 1)
                }
                lastT9PunctTapMs = now
            }

            KeyCode.STROKE_CODE -> {
                if (mode == KeyboardLayoutMode.STROKE_9 && !isPasswordField) {
                    when (key.value) {
                        "7" -> { strokePhraseMode = !strokePhraseMode; refreshCandidates() }
                        "0" -> { /* dedicated stroke-mode indicator key */ }
                        else -> if (key.value in listOf("1", "2", "3", "4", "5", "6")) {
                            composingBuffer.append(key.value)
                            refreshCandidates()
                        }
                    }
                }
            }

            KeyCode.CLEAR_COMPOSING -> {
                resetComposing()
            }

            KeyCode.COMMA -> {
                commitComposingIfNeeded()
                ic.commitText(key.value, 1)
            }

            KeyCode.BACKSPACE -> {
                if (composingBuffer.isNotEmpty()) {
                    composingBuffer.deleteCharAt(composingBuffer.length - 1)
                    pinnedT9Syllable = null
                    refreshCandidates()
                } else {
                    val selected = ic.getSelectedText(0)
                    if (!selected.isNullOrEmpty()) {
                        ic.commitText("", 1)
                    } else {
                        deleteOneGraphemeBeforeCursor(ic)
                    }
                }
            }

            KeyCode.SPACE -> {
                if (composingBuffer.isNotEmpty() && currentCandidates.isNotEmpty()) {
                    commitCandidate(currentCandidates[0])
                } else if (mode == KeyboardLayoutMode.ENGLISH_26 && !isPasswordField) {
                    // Classic English typing ergonomics: double-tap space within 420ms -> ". "
                    val now = System.currentTimeMillis()
                    val before = ic.getTextBeforeCursor(2, 0)
                    if (now - lastEnglishSpaceMs < 420L &&
                        before != null && before.length == 2 &&
                        before[1] == ' ' && before[0].isLetterOrDigit()
                    ) {
                        ic.deleteSurroundingText(1, 0)
                        ic.commitText(". ", 1)
                        lastEnglishSpaceMs = 0L
                    } else {
                        ic.commitText(" ", 1)
                        lastEnglishSpaceMs = now
                    }
                } else {
                    ic.commitText(" ", 1)
                }
            }

            KeyCode.SHIFT -> {
                if (mode == KeyboardLayoutMode.ENGLISH_26) {
                    kb.setShift(!kb.isShift())
                }
            }

            KeyCode.MODE_SYMBOLS -> {
                commitComposingIfNeeded()
                kb.setSymbolsMode(!kb.isSymbols())
            }

            KeyCode.LANG_TOGGLE -> {
                if (!isPasswordField) {
                    commitComposingIfNeeded()
                    val nextMode = if (mode.isChinese) {
                        KeyboardLayoutMode.ENGLISH_26
                    } else {
                        CatSkinStore.getPreferredChineseLayout(this)
                    }
                    root.applyLayoutMode(nextMode, persist = true)
                }
            }

            KeyCode.ACTION -> {
                if (composingBuffer.isNotEmpty()) {
                    if (currentCandidates.isNotEmpty()) {
                        commitCandidate(currentCandidates[0])
                    } else {
                        ic.commitText(composingBuffer.toString(), 1)
                        resetComposing()
                    }
                } else {
                    val performed = when (currentImeAction) {
                        EditorInfo.IME_ACTION_SEND,
                        EditorInfo.IME_ACTION_SEARCH,
                        EditorInfo.IME_ACTION_GO,
                        EditorInfo.IME_ACTION_NEXT,
                        EditorInfo.IME_ACTION_DONE -> ic.performEditorAction(currentImeAction)
                        else -> false
                    }
                    if (!performed) {
                        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                    }
                }
            }
        }
    }

    private fun refreshCandidates() {
        val raw = composingBuffer.toString()
        val ic = currentInputConnection
        val root = container ?: return
        val mode = root.keyboardView.getLayoutMode()

        if (raw.isEmpty()) {
            clearComposingInternal(finishInHost = true)
            return
        }

        if (mode == KeyboardLayoutMode.STROKE_9) {
            currentCandidates = strokeCandidates(raw, strokePhraseMode)
            ic?.setComposingText(raw, 1)
            root.updateCandidates(if (strokePhraseMode) "词组 $raw" else "笔画 $raw", currentCandidates)
            root.keyboardView.setComposingActive(true)
        } else if (mode == KeyboardLayoutMode.PINYIN_9) {
            val t9Res = pinyinEngine.queryT9(raw, pinnedT9Syllable)
            currentCandidates = t9Res.candidates
            ic?.setComposingText(t9Res.displayPinyin, 1)
            root.updateCandidates(t9Res.displayPinyin, currentCandidates)
            root.keyboardView.setT9State(true, t9Res.matchedSyllables, pinnedT9Syllable)
        } else {
            currentCandidates = pinyinEngine.query(raw)
            val displayPinyin = pinyinEngine.formatComposing(raw)
            ic?.setComposingText(raw, 1)
            root.updateCandidates(displayPinyin, currentCandidates)
            root.keyboardView.setComposingActive(true)
        }
        updateActionButtonLabel()
    }

    private fun strokeCandidates(code: String, phrases: Boolean): List<Candidate> {
        if (code.isEmpty()) return emptyList()
        // Small starter table for validating the input path; this is not a full standard stroke dictionary.
        val chars = mapOf(
            "1" to "一乙", "11" to "二十丁", "111" to "三王丰", "12" to "七", "121" to "工土士",
            "1211" to "干开", "1212" to "井", "1215" to "木本", "2" to "丨中", "21" to "上止",
            "211" to "口日目", "212" to "四田由", "3" to "丿人入", "31" to "大天", "311" to "白自",
            "32" to "月用", "4" to "丶六文", "41" to "主立", "412" to "衣", "5" to "乙乛",
            "51" to "了子", "52" to "也", "6" to "一二三十口日人大木中"
        )
        val phraseMap = mapOf("1211" to "工作", "211" to "中国", "31" to "大家", "412" to "衣服", "51" to "了解")
        val source = if (phrases) phraseMap else chars
        val out = ArrayList<Candidate>()
        source[code]?.forEach { out.add(Candidate(it.toString(), code.length)) }
        if (out.isEmpty()) {
            source.entries.filter { it.key.startsWith(code) }.sortedBy { it.key.length }.take(4).forEach { e ->
                e.value.forEach { ch -> out.add(Candidate(ch.toString(), code.length)) }
            }
        }
        return out.distinctBy { it.text }.take(12)
    }

    private fun commitCandidate(candidate: Candidate) {
        val ic = currentInputConnection ?: return
        val mode = container?.keyboardView?.getLayoutMode()
        if (composingBuffer.length <= candidate.consumedLen) {
            ic.commitText(candidate.text, 1)
            if (mode != KeyboardLayoutMode.STROKE_9) pinyinEngine.recordSelection(candidate.text)
            clearComposingInternal(finishInHost = false)
        } else {
            // Partial prefix selection: commit chosen prefix word and continue composing remaining buffer!
            ic.commitText(candidate.text, 1)
            if (mode != KeyboardLayoutMode.STROKE_9) pinyinEngine.recordSelection(candidate.text)
            val consumed = candidate.consumedLen.coerceAtMost(composingBuffer.length)
            composingBuffer.delete(0, consumed)
            if (mode == KeyboardLayoutMode.PINYIN_9) pinnedT9Syllable = null
            refreshCandidates()
        }
    }

    private fun commitComposingIfNeeded() {
        if (composingBuffer.isNotEmpty()) {
            val kbMode = container?.keyboardView?.getLayoutMode()
            val textToCommit = if ((kbMode == KeyboardLayoutMode.PINYIN_9 || kbMode == KeyboardLayoutMode.STROKE_9) && currentCandidates.isNotEmpty()) {
                currentCandidates[0].text
            } else {
                composingBuffer.toString()
            }
            currentInputConnection?.commitText(textToCommit, 1)
            clearComposingInternal(finishInHost = false)
        }
    }

    private fun clearComposingInternal(finishInHost: Boolean) {
        composingBuffer.clear()
        pinnedT9Syllable = null
        if (container?.keyboardView?.getLayoutMode() != KeyboardLayoutMode.STROKE_9) strokePhraseMode = false
        currentCandidates = emptyList()
        if (finishInHost) {
            currentInputConnection?.setComposingText("", 1)
            currentInputConnection?.finishComposingText()
        }
        container?.updateCandidates("", emptyList())
        container?.keyboardView?.setT9State(false, emptyList(), null)
        container?.keyboardView?.setComposingActive(false)
        updateActionButtonLabel()
    }

    private fun deleteOneGraphemeBeforeCursor(ic: InputConnection) {
        val before = ic.getTextBeforeCursor(12, 0)
        if (before.isNullOrEmpty()) {
            ic.deleteSurroundingText(1, 0)
            return
        }
        var idx = before.length
        var deleteCount = 0

        fun stepBackCodePoint(): Int {
            if (idx <= 0) return -1
            val low = before[idx - 1]
            if (Character.isLowSurrogate(low) && idx >= 2 && Character.isHighSurrogate(before[idx - 2])) {
                val cp = Character.toCodePoint(before[idx - 2], low)
                idx -= 2
                deleteCount += 2
                return cp
            }
            idx -= 1
            deleteCount += 1
            return low.code
        }

        var cp = stepBackCodePoint()
        if (cp == 0x20E3) {
            cp = stepBackCodePoint()
            if (cp == 0xFE0F) {
                stepBackCodePoint()
            }
        } else {
            while (cp == 0xFE0F || cp == 0xFE0E || cp in 0x1F3FB..0x1F3FF) {
                cp = stepBackCodePoint()
            }
            if (cp in 0x1F1E6..0x1F1FF && idx >= 2) {
                val prevLow = before[idx - 1]
                val prevHigh = before[idx - 2]
                if (Character.isLowSurrogate(prevLow) && Character.isHighSurrogate(prevHigh)) {
                    val prevCp = Character.toCodePoint(prevHigh, prevLow)
                    if (prevCp in 0x1F1E6..0x1F1FF) {
                        stepBackCodePoint()
                    }
                }
            }
            while (idx > 0 && before[idx - 1].code == 0x200D) {
                stepBackCodePoint()
                var nextCp = stepBackCodePoint()
                while (nextCp == 0xFE0F || nextCp == 0xFE0E || nextCp in 0x1F3FB..0x1F3FF) {
                    nextCp = stepBackCodePoint()
                }
            }
        }

        ic.deleteSurroundingText(deleteCount.coerceAtLeast(1), 0)
    }

    private fun resetComposing() {
        clearComposingInternal(finishInHost = true)
    }
}
