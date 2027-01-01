package com.catime.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.catime.cat.KeyFeedbackType
import com.catime.cat.KeyboardLayoutMode

enum class KeyCode {
    CHAR,
    T9_DIGIT,
    T9_SYLLABLE,
    T9_PUNCT,
    STROKE_CODE,
    CLEAR_COMPOSING,
    SHIFT,
    BACKSPACE,
    MODE_SYMBOLS,
    COMMA,
    SPACE,
    LANG_TOGGLE,
    ACTION
}

data class KeySpec(
    val code: KeyCode,
    val label: String,
    val value: String = label,
    val subLabel: String = "",
    val weight: Float = 1f,
    val isFunction: Boolean = false,
    val isAction: Boolean = false,
    val isHighlighted: Boolean = false
)

/**
 * High-speed custom Canvas keyboard view supporting 3 core layouts + Symbols:
 * 1. PINYIN_9   (Chinese 9-Grid T9: uppercase ABC..WXYZ, left dynamic syllable/punct column)
 * 2. PINYIN_26  (Chinese 26-Key QWERTY: uppercase Q..M display, lowercase pinyin input)
 * 3. ENGLISH_26 (English 26-Key QWERTY: lowercase q..m default, Shift toggles Q..M)
 */
class CatKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onKeyTriggered(key: KeySpec, centerX: Float, centerY: Float, feedbackType: KeyFeedbackType)
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private var colors: CatKeyboardColors = CatKeyboardThemes.LIGHT
    private var layoutMode: KeyboardLayoutMode = KeyboardLayoutMode.PINYIN_26
    private var isSymbolsMode: Boolean = false
    private var forceAsciiSymbols: Boolean = false
    private var isShiftOn: Boolean = false
    private var isCompactLandscape: Boolean = false
    private var actionLabel: String = "Send"
    private var copy: LocalizedCopy = AppStrings.current(context)
    private var isComposingActive: Boolean = false
    private var t9Syllables: List<String> = emptyList()
    private var pinnedT9Syllable: String? = null
    var hapticEnabled: Boolean = true

    private class KeyBox(val spec: KeySpec, val rect: RectF = RectF())

    private var rows: List<List<KeyBox>> = emptyList()
    private val activePointers = HashMap<Int, KeyBox>()

    // Repeat backspace handler
    private val handler = Handler(Looper.getMainLooper())
    private var repeatingBackspaceBox: KeyBox? = null
    private val backspaceRepeater = object : Runnable {
        override fun run() {
            val box = repeatingBackspaceBox ?: return
            dispatchKey(box)
            handler.postDelayed(this, 62L)
        }
    }

    private val keyBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.4f)
    }
    private val keyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val smallTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val iconStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = dp(1.55f)
    }

    private val shiftPath = Path()
    private val backspacePath = Path()

    init {
        rebuildModel()
    }

    fun setTheme(newColors: CatKeyboardColors) {
        colors = newColors
        invalidate()
    }

    fun setLayoutMode(mode: KeyboardLayoutMode) {
        if (layoutMode != mode || isSymbolsMode) {
            layoutMode = mode
            isSymbolsMode = false
            forceAsciiSymbols = false
            if (mode.isChinese) {
                isShiftOn = false
            }
            t9Syllables = emptyList()
            pinnedT9Syllable = null
            isComposingActive = false
            rebuildAndRelayout()
        }
    }

    fun getLayoutMode(): KeyboardLayoutMode = layoutMode

    fun isChinese(): Boolean = layoutMode.isChinese

    fun setT9State(composing: Boolean, syllables: List<String>, pinned: String?) {
        if (isComposingActive != composing || t9Syllables != syllables || pinnedT9Syllable != pinned) {
            isComposingActive = composing
            t9Syllables = syllables
            pinnedT9Syllable = pinned
            if (layoutMode == KeyboardLayoutMode.PINYIN_9 && !isSymbolsMode) {
                rebuildAndRelayout()
            }
        }
    }

    fun setComposingActive(composing: Boolean) {
        if (isComposingActive != composing) {
            isComposingActive = composing
            if (layoutMode.isChinese && !isSymbolsMode) {
                rebuildAndRelayout()
            }
        }
    }

    fun setShift(on: Boolean) {
        if (isShiftOn != on) {
            isShiftOn = on
            rebuildAndRelayout()
        }
    }

    fun isShift(): Boolean = isShiftOn

    fun setSymbolsMode(symbols: Boolean, forceAscii: Boolean = false) {
        val nextForceAscii = if (symbols) forceAscii else false
        if (isSymbolsMode != symbols || forceAsciiSymbols != nextForceAscii) {
            isSymbolsMode = symbols
            forceAsciiSymbols = nextForceAscii
            rebuildAndRelayout()
        }
    }

    fun isSymbols(): Boolean = isSymbolsMode

    fun setLocalizedCopy(newCopy: LocalizedCopy) {
        if (copy.lang != newCopy.lang) {
            copy = newCopy
            rebuildAndRelayout()
        }
    }

    fun setActionLabel(label: String) {
        if (actionLabel != label) {
            actionLabel = label
            rebuildAndRelayout()
        }
    }

    fun setCompactLandscape(compact: Boolean) {
        if (isCompactLandscape != compact) {
            isCompactLandscape = compact
            requestLayout()
        }
    }

    fun cancelAllTouches() {
        activePointers.clear()
        stopBackspaceRepeat()
        invalidate()
    }

    private fun rebuildAndRelayout() {
        rebuildModel()
        layoutKeys(width, height)
        invalidate()
    }

    private fun rebuildModel() {
        val modelRows: List<List<KeySpec>> = when {
            isSymbolsMode -> buildSymbolsRows()
            layoutMode == KeyboardLayoutMode.PINYIN_9 -> buildPinyin9Rows()
            layoutMode == KeyboardLayoutMode.STROKE_9 -> buildStroke9Rows()
            layoutMode == KeyboardLayoutMode.PINYIN_26 -> buildQwertyRows(chineseUppercase = true)
            else -> buildQwertyRows(chineseUppercase = false)
        }
        rows = modelRows.map { r -> r.map { KeyBox(it) } }
    }

    private fun buildQwertyRows(chineseUppercase: Boolean): List<List<KeySpec>> {
        fun makeLetterKey(ch: Char): KeySpec {
            return if (chineseUppercase) {
                // Chinese 26-Key: UPPERCASE visual label ("Q"), lowercase pinyin value ("q")
                KeySpec(KeyCode.CHAR, label = ch.uppercase(), value = ch.toString())
            } else {
                // English 26-Key: lowercase default ("q"), Shift -> uppercase ("Q")
                val s = if (isShiftOn) ch.uppercase() else ch.toString()
                KeySpec(KeyCode.CHAR, label = s, value = s)
            }
        }

        val r1 = "qwertyuiop".map { makeLetterKey(it) }
        val r2 = "asdfghjkl".map { makeLetterKey(it) }
        val r3 = buildList {
            if (chineseUppercase) {
                add(
                    if (isComposingActive) {
                        KeySpec(KeyCode.CLEAR_COMPOSING, copy.keyClear, weight = 1.48f, isFunction = true)
                    } else {
                        KeySpec(KeyCode.CHAR, "？", "？", weight = 1.48f, isFunction = true)
                    }
                )
            } else {
                add(KeySpec(KeyCode.SHIFT, "⇧", weight = 1.48f, isFunction = true))
            }
            "zxcvbnm".forEach { add(makeLetterKey(it)) }
            add(KeySpec(KeyCode.BACKSPACE, "⌫", weight = 1.48f, isFunction = true))
        }
        val r4 = listOf(
            KeySpec(KeyCode.MODE_SYMBOLS, "123", weight = 1.55f, isFunction = true),
            KeySpec(KeyCode.COMMA, if (chineseUppercase) "，" else ",", weight = 1.0f),
            KeySpec(KeyCode.SPACE, if (!chineseUppercase && copy.lang == UiLanguage.EN) copy.keySpace else "", value = " ", weight = 3.85f),
            KeySpec(KeyCode.LANG_TOGGLE, "中/英", weight = 1.45f, isFunction = true),
            KeySpec(KeyCode.ACTION, actionLabel, weight = 2.15f, isAction = true)
        )
        return listOf(r1, r2, r3, r4)
    }

    private fun buildPinyin9Rows(): List<List<KeySpec>> {
        // Left column: shows dynamic uppercase T9 syllables (BA / CA / A) while composing, or common punctuation at rest!
        fun leftSlot(rowIdx: Int): KeySpec {
            if (isComposingActive && t9Syllables.isNotEmpty()) {
                val syl = t9Syllables.getOrNull(rowIdx)
                if (syl != null) {
                    val isPinned = pinnedT9Syllable.equals(syl, ignoreCase = true)
                    return KeySpec(
                        code = KeyCode.T9_SYLLABLE,
                        label = syl.uppercase(),
                        value = syl.lowercase(),
                        weight = 0.95f,
                        isFunction = !isPinned,
                        isHighlighted = isPinned
                    )
                }
                return KeySpec(KeyCode.CLEAR_COMPOSING, "", value = "", weight = 0.95f, isFunction = true)
            }
            val punct = when (rowIdx) {
                0 -> "，"
                1 -> "。"
                else -> "？"
            }
            return KeySpec(KeyCode.CHAR, punct, punct, weight = 0.95f, isFunction = true)
        }

        val r1 = listOf(
            leftSlot(0),
            KeySpec(KeyCode.T9_PUNCT, "@ / .", value = "，", subLabel = "1", weight = 1.42f),
            KeySpec(KeyCode.T9_DIGIT, "ABC", value = "2", subLabel = "2", weight = 1.42f),
            KeySpec(KeyCode.T9_DIGIT, "DEF", value = "3", subLabel = "3", weight = 1.42f),
            KeySpec(KeyCode.BACKSPACE, "⌫", weight = 1.05f, isFunction = true)
        )
        val r2 = listOf(
            leftSlot(1),
            KeySpec(KeyCode.T9_DIGIT, "GHI", value = "4", subLabel = "4", weight = 1.42f),
            KeySpec(KeyCode.T9_DIGIT, "JKL", value = "5", subLabel = "5", weight = 1.42f),
            KeySpec(KeyCode.T9_DIGIT, "MNO", value = "6", subLabel = "6", weight = 1.42f),
            if (isComposingActive) {
                KeySpec(KeyCode.CLEAR_COMPOSING, copy.keyClear, weight = 1.05f, isFunction = true)
            } else {
                KeySpec(KeyCode.CHAR, "！", "！", weight = 1.05f, isFunction = true)
            }
        )
        val r3 = listOf(
            leftSlot(2),
            KeySpec(KeyCode.T9_DIGIT, "PQRS", value = "7", subLabel = "7", weight = 1.42f),
            KeySpec(KeyCode.T9_DIGIT, "TUV", value = "8", subLabel = "8", weight = 1.42f),
            KeySpec(KeyCode.T9_DIGIT, "WXYZ", value = "9", subLabel = "9", weight = 1.42f),
            KeySpec(KeyCode.MODE_SYMBOLS, "123", weight = 1.05f, isFunction = true)
        )
        val r4 = listOf(
            KeySpec(KeyCode.MODE_SYMBOLS, copy.keySymbols, weight = 0.95f, isFunction = true),
            KeySpec(KeyCode.COMMA, "，", weight = 0.95f),
            KeySpec(KeyCode.SPACE, copy.keySpace, value = " ", weight = 2.50f),
            KeySpec(KeyCode.LANG_TOGGLE, "中/英", weight = 1.15f, isFunction = true),
            KeySpec(KeyCode.ACTION, actionLabel, weight = 1.35f, isAction = true)
        )
        return listOf(r1, r2, r3, r4)
    }


    private fun buildStroke9Rows(): List<List<KeySpec>> {
        val r1 = listOf(
            KeySpec(KeyCode.STROKE_CODE, "一", "1", subLabel = "横"),
            KeySpec(KeyCode.STROKE_CODE, "丨", "2", subLabel = "竖"),
            KeySpec(KeyCode.STROKE_CODE, "丿", "3", subLabel = "撇"),
            KeySpec(KeyCode.BACKSPACE, "⌫", isFunction = true)
        )
        val r2 = listOf(
            KeySpec(KeyCode.STROKE_CODE, "丶", "4", subLabel = "点"),
            KeySpec(KeyCode.STROKE_CODE, "㇏", "5", subLabel = "捺"),
            KeySpec(KeyCode.STROKE_CODE, "＊", "6", subLabel = "通配"),
            KeySpec(KeyCode.CLEAR_COMPOSING, "清空", isFunction = true)
        )
        val r3 = listOf(
            KeySpec(KeyCode.STROKE_CODE, "词组", "7", isFunction = true),
            KeySpec(KeyCode.CHAR, "！", "！", isFunction = true),
            KeySpec(KeyCode.CHAR, "？", "？", isFunction = true),
            KeySpec(KeyCode.MODE_SYMBOLS, "123", isFunction = true)
        )
        val r4 = listOf(
            KeySpec(KeyCode.STROKE_CODE, "笔画", "0", isFunction = true),
            KeySpec(KeyCode.COMMA, "，"),
            KeySpec(KeyCode.SPACE, copy.keySpace, value = " ", weight = 2.4f),
            KeySpec(KeyCode.LANG_TOGGLE, "中/英", isFunction = true),
            KeySpec(KeyCode.ACTION, actionLabel, isAction = true)
        )
        return listOf(r1, r2, r3, r4)
    }

    private fun buildSymbolsRows(): List<List<KeySpec>> {
        val cnMode = layoutMode.isChinese && !forceAsciiSymbols
        val r1 = "1234567890".map { KeySpec(KeyCode.CHAR, it.toString()) }
        val r2 = if (cnMode) {
            listOf("@", "#", "￥", "%", "&", "*", "-", "+", "(", ")").map { KeySpec(KeyCode.CHAR, it) }
        } else {
            listOf("@", "#", "$", "%", "&", "*", "-", "+", "(", ")").map { KeySpec(KeyCode.CHAR, it) }
        }
        val r3 = buildList {
            if (cnMode) {
                add(KeySpec(KeyCode.CHAR, "。", weight = 1.2f))
                listOf("！", "？", "：", "；", "“", "”", "、").forEach { add(KeySpec(KeyCode.CHAR, it)) }
            } else {
                add(KeySpec(KeyCode.CHAR, "!", weight = 1.2f))
                listOf("?", ":", ";", "\"", "'", "/", "~").forEach { add(KeySpec(KeyCode.CHAR, it)) }
            }
            add(KeySpec(KeyCode.BACKSPACE, "⌫", weight = 1.5f, isFunction = true))
        }
        val r4 = listOf(
            KeySpec(KeyCode.MODE_SYMBOLS, copy.keyReturn, weight = 1.55f, isFunction = true),
            KeySpec(KeyCode.CHAR, ".", weight = 1.0f),
            KeySpec(KeyCode.SPACE, "", value = " ", weight = 3.85f),
            KeySpec(KeyCode.LANG_TOGGLE, "中/英", weight = 1.45f, isFunction = true),
            KeySpec(KeyCode.ACTION, actionLabel, weight = 2.15f, isAction = true)
        )
        return listOf(r1, r2, r3, r4)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val desiredH = dp(if (isCompactLandscape) 168f else 224f).toInt()
        val h = resolveSize(desiredH, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutKeys(w, h)
    }

    private fun layoutKeys(w: Int, h: Int) {
        if (w <= 0 || h <= 0 || rows.isEmpty()) return
        val isNineGrid = (!isSymbolsMode && (layoutMode == KeyboardLayoutMode.PINYIN_9 || layoutMode == KeyboardLayoutMode.STROKE_9))
        val padX = dp(if (isNineGrid) 7f else 6f)
        val padTop = dp(5f)
        val padBottom = dp(7f)
        val hGap = dp(if (isNineGrid) 6.5f else 5.8f)
        val vGap = dp(if (isNineGrid) 7.5f else 9.0f)

        val rowCount = rows.size
        val rowHeight = (h - padTop - padBottom - vGap * (rowCount - 1)) / rowCount

        for ((rowIndex, row) in rows.withIndex()) {
            val top = padTop + rowIndex * (rowHeight + vGap)
            val bottom = top + rowHeight
            val totalWeight = row.sumOf { it.spec.weight.toDouble() }.toFloat()

            // Indent row 2 (A..L) symmetrically only on 26-key QWERTY
            val sideExtra = if (!isSymbolsMode && !isNineGrid && rowIndex == 1) {
                (w - padX * 2f) * 0.048f
            } else {
                0f
            }
            val availW = w - (padX + sideExtra) * 2f - hGap * (row.size - 1)
            var curX = padX + sideExtra

            for (box in row) {
                val kw = availW * (box.spec.weight / totalWeight)
                box.rect.set(curX, top, curX + kw, bottom)
                curX += kw + hGap
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val corner = dp(7.5f)
        val shadowOffset = dp(1.1f)

        for (row in rows) {
            for (box in row) {
                val spec = box.spec
                val r = box.rect
                val isPressed = activePointers.values.any { it === box }

                // Subtle bottom key lip shadow
                keyShadowPaint.color = colors.keyShadow
                canvas.drawRoundRect(
                    r.left,
                    r.top + shadowOffset,
                    r.right,
                    r.bottom + shadowOffset,
                    corner,
                    corner,
                    keyShadowPaint
                )

                // Key surface fill
                keyBgPaint.color = when {
                    spec.isAction -> if (isPressed) colors.actionKeyPressedBg else colors.actionKeyBg
                    spec.isHighlighted -> colors.firstCandidateBg
                    spec.isFunction -> if (isPressed) colors.fnKeyPressedBg else colors.fnKeyBg
                    else -> if (isPressed) colors.keyPressedBg else colors.keyBg
                }
                canvas.drawRoundRect(r, corner, corner, keyBgPaint)

                if (spec.isHighlighted) {
                    keyStrokePaint.color = colors.actionKeyBg
                    canvas.drawRoundRect(r, corner, corner, keyStrokePaint)
                }

                val cx = r.centerX()
                val cy = r.centerY()

                when (spec.code) {
                    KeyCode.SHIFT -> drawShiftIcon(canvas, cx, cy)
                    KeyCode.BACKSPACE -> drawBackspaceIcon(canvas, cx, cy)
                    KeyCode.LANG_TOGGLE -> drawLangToggle(canvas, cx, cy)
                    KeyCode.SPACE -> {
                        if (spec.label.isNotEmpty()) {
                            smallTextPaint.textSize = dp(13.5f)
                            smallTextPaint.color = colors.pinyinText
                            smallTextPaint.alpha = 145
                            val fm = smallTextPaint.fontMetrics
                            canvas.drawText(spec.label, cx, cy - (fm.ascent + fm.descent) * 0.5f, smallTextPaint)
                            smallTextPaint.alpha = 255
                        }
                    }
                    KeyCode.COMMA -> {
                        keyTextPaint.textSize = dp(20f)
                        keyTextPaint.color = colors.keyText
                        val fm = keyTextPaint.fontMetrics
                        val baseline = cy - (fm.ascent + fm.descent) * 0.5f - dp(2.2f)
                        canvas.drawText(",", cx, baseline, keyTextPaint)
                    }
                    KeyCode.T9_DIGIT, KeyCode.T9_PUNCT -> {
                        // Crisp 9-Grid dual-label key: bold/clean UPPERCASE letters + subtle digit badge
                        keyTextPaint.textSize = dp(if (spec.code == KeyCode.T9_DIGIT) 17.5f else 15f)
                        keyTextPaint.color = colors.keyText
                        val fm = keyTextPaint.fontMetrics
                        val mainY = cy - (fm.ascent + fm.descent) * 0.5f + dp(3.0f)
                        canvas.drawText(spec.label, cx, mainY, keyTextPaint)

                        if (spec.subLabel.isNotEmpty()) {
                            subTextPaint.textSize = dp(10.5f)
                            subTextPaint.color = colors.pinyinText
                            subTextPaint.alpha = 160
                            canvas.drawText(spec.subLabel, cx, r.top + dp(12.5f), subTextPaint)
                            subTextPaint.alpha = 255
                        }
                    }
                    KeyCode.T9_SYLLABLE -> {
                        smallTextPaint.textSize = dp(14.5f)
                        smallTextPaint.color = if (spec.isHighlighted) colors.firstCandidateText else colors.fnKeyText
                        smallTextPaint.isFakeBoldText = spec.isHighlighted
                        val fm = smallTextPaint.fontMetrics
                        canvas.drawText(spec.label, cx, cy - (fm.ascent + fm.descent) * 0.5f, smallTextPaint)
                        smallTextPaint.isFakeBoldText = false
                    }
                    else -> {
                        val isSmallFn = (spec.code == KeyCode.ACTION ||
                            spec.code == KeyCode.MODE_SYMBOLS ||
                            spec.code == KeyCode.CLEAR_COMPOSING ||
                            spec.label.length >= 2)
                        val paint = if (isSmallFn) {
                            smallTextPaint.apply {
                                textSize = dp(if (spec.isAction) 15.5f else 14f)
                                color = if (spec.isAction) colors.actionKeyText else colors.fnKeyText
                            }
                        } else {
                            keyTextPaint.apply {
                                // Slightly refined size so UPPERCASE Q..M looks super sleek & balanced!
                                textSize = dp(if (layoutMode == KeyboardLayoutMode.PINYIN_26 && !isSymbolsMode) 19.5f else 21f)
                                color = if (spec.isFunction) colors.fnKeyText else colors.keyText
                            }
                        }
                        if (spec.label.isNotEmpty()) {
                            val fm = paint.fontMetrics
                            val baseline = cy - (fm.ascent + fm.descent) * 0.5f
                            // Optically center full-width CJK punctuation whose glyph sits in the bottom-left quadrant
                            val opticalDx = when (spec.label) {
                                "，", "。", "、" -> dp(3.8f)
                                "？", "！", "：", "；" -> dp(2.0f)
                                else -> 0f
                            }
                            canvas.drawText(spec.label, cx + opticalDx, baseline, paint)
                        }
                    }
                }
            }
        }
    }

    private fun drawShiftIcon(canvas: Canvas, cx: Float, cy: Float) {
        iconStrokePaint.color = if (isShiftOn && !isChinese()) colors.actionKeyBg else colors.fnKeyText
        iconStrokePaint.style = if (isShiftOn && !isChinese()) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        shiftPath.reset()
        shiftPath.moveTo(cx, cy - dp(8.5f))
        shiftPath.lineTo(cx + dp(8.5f), cy + dp(0.5f))
        shiftPath.lineTo(cx + dp(3.8f), cy + dp(0.5f))
        shiftPath.lineTo(cx + dp(3.8f), cy + dp(7.5f))
        shiftPath.lineTo(cx - dp(3.8f), cy + dp(7.5f))
        shiftPath.lineTo(cx - dp(3.8f), cy + dp(0.5f))
        shiftPath.lineTo(cx - dp(8.5f), cy + dp(0.5f))
        shiftPath.close()
        canvas.drawPath(shiftPath, iconStrokePaint)
        iconStrokePaint.style = Paint.Style.STROKE
    }

    private fun drawBackspaceIcon(canvas: Canvas, cx: Float, cy: Float) {
        iconStrokePaint.color = colors.fnKeyText
        val w = dp(11f)
        val h = dp(7.2f)
        backspacePath.reset()
        backspacePath.moveTo(cx - w, cy)
        backspacePath.lineTo(cx - w * 0.42f, cy - h)
        backspacePath.lineTo(cx + w * 0.85f, cy - h)
        backspacePath.lineTo(cx + w * 0.85f, cy + h)
        backspacePath.lineTo(cx - w * 0.42f, cy + h)
        backspacePath.close()
        canvas.drawPath(backspacePath, iconStrokePaint)
        val xr = dp(3.2f)
        val xcx = cx + dp(1.8f)
        canvas.drawLine(xcx - xr, cy - xr, xcx + xr, cy + xr, iconStrokePaint)
        canvas.drawLine(xcx + xr, cy - xr, xcx - xr, cy + xr, iconStrokePaint)
    }

    private fun drawLangToggle(canvas: Canvas, cx: Float, cy: Float) {
        val cnActive = isChinese()
        val p = smallTextPaint
        val enUi = (copy.lang == UiLanguage.EN)
        val leftLabel = if (enUi) "EN" else "中"
        val rightLabel = if (enUi) "中" else "英"
        val leftActive = if (enUi) !cnActive else cnActive

        p.textSize = dp(if (leftActive) 13.5f else 11f)
        p.color = colors.fnKeyText
        p.alpha = if (leftActive) 255 else 135
        val fm1 = p.fontMetrics
        val base1 = cy - (fm1.ascent + fm1.descent) * 0.5f
        canvas.drawText(leftLabel, cx - dp(11f), base1, p)

        p.textSize = dp(10.5f)
        p.alpha = 110
        canvas.drawText("/", cx + dp(1.5f), base1, p)

        p.textSize = dp(if (!leftActive) 13.5f else 11f)
        p.alpha = if (!leftActive) 255 else 135
        canvas.drawText(rightLabel, cx + dp(11.5f), base1, p)
        p.alpha = 255
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val idx = event.actionIndex
        val pointerId = event.getPointerId(idx)

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = event.getX(idx)
                val y = event.getY(idx)
                val hit = findKey(x, y)
                if (hit != null && (hit.spec.label.isNotEmpty() ||
                        hit.spec.code == KeyCode.SPACE ||
                        hit.spec.code == KeyCode.BACKSPACE ||
                        hit.spec.code == KeyCode.SHIFT)
                ) {
                    activePointers[pointerId] = hit
                    dispatchKey(hit)
                    if (hit.spec.code == KeyCode.BACKSPACE) {
                        repeatingBackspaceBox = hit
                        handler.removeCallbacks(backspaceRepeater)
                        handler.postDelayed(backspaceRepeater, 280L)
                    }
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val bs = repeatingBackspaceBox
                if (bs != null) {
                    var stillOnBackspace = false
                    val tol = dp(12f)
                    for (i in 0 until event.pointerCount) {
                        val pid = event.getPointerId(i)
                        if (activePointers[pid] === bs) {
                            val mx = event.getX(i)
                            val my = event.getY(i)
                            if (mx >= bs.rect.left - tol && mx <= bs.rect.right + tol &&
                                my >= bs.rect.top - tol && my <= bs.rect.bottom + tol
                            ) {
                                stillOnBackspace = true
                            } else {
                                activePointers.remove(pid)
                            }
                        }
                    }
                    if (!stillOnBackspace) {
                        stopBackspaceRepeat()
                        invalidate()
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val prev = activePointers.remove(pointerId)
                if (prev != null && prev === repeatingBackspaceBox) {
                    stopBackspaceRepeat()
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelAllTouches()
                return true
            }
        }
        return true
    }

    private fun stopBackspaceRepeat() {
        repeatingBackspaceBox = null
        handler.removeCallbacks(backspaceRepeater)
    }

    private fun dispatchKey(box: KeyBox) {
        if (box.spec.code == KeyCode.CLEAR_COMPOSING && box.spec.label.isEmpty()) return
        if (hapticEnabled) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        val fbType = when (box.spec.code) {
            KeyCode.BACKSPACE, KeyCode.CLEAR_COMPOSING -> KeyFeedbackType.DELETE
            KeyCode.SPACE -> KeyFeedbackType.SPACE
            KeyCode.ACTION -> KeyFeedbackType.ACTION
            KeyCode.CHAR, KeyCode.T9_DIGIT, KeyCode.T9_PUNCT, KeyCode.T9_SYLLABLE, KeyCode.COMMA -> KeyFeedbackType.LETTER
            else -> KeyFeedbackType.OTHER
        }
        listener?.onKeyTriggered(box.spec, box.rect.centerX(), box.rect.centerY(), fbType)
    }

    private fun findKey(x: Float, y: Float): KeyBox? {
        for (row in rows) {
            for (box in row) {
                if (box.rect.contains(x, y)) return box
            }
        }
        var best: KeyBox? = null
        var bestDist = Float.MAX_VALUE
        for (row in rows) {
            for (box in row) {
                val dx = x - box.rect.centerX()
                val dy = y - box.rect.centerY()
                val d = dx * dx + dy * dy
                if (d < bestDist) {
                    bestDist = d
                    best = box
                }
            }
        }
        return best
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) {
            cancelAllTouches()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelAllTouches()
    }
}
