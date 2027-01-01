package com.catime.ime

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.catime.audio.CatSoundEngine
import com.catime.cat.CatExpression
import com.catime.colt.ColtOverlayView
import com.catime.cat.CatSkin
import com.catime.cat.CatSkinStore
import com.catime.cat.CatVectorDrawer
import com.catime.cat.KeyFeedbackType
import com.catime.cat.KeyboardLayoutMode
import com.catime.pinyin.Candidate

/**
 * Reusable live vector mini-preview of any CatSkin breed.
 */
class MiniCatPreviewView(
    context: Context,
    val skin: CatSkin,
    private val previewScale: Float = 0.92f
) : View(context) {
    private val drawer = CatVectorDrawer(resources.displayMetrics.density)
    var darkBackground: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawer.drawCatBodyAndFace(
            canvas = canvas,
            skin = skin,
            cx = width * 0.5f,
            cy = height * 0.50f,
            scale = previewScale,
            sitScale = 1f,
            expression = CatExpression.NORMAL,
            gazeX = 0f,
            gazeY = 0f,
            isDarkMode = darkBackground
        )
    }
}

/**
 * Mini schematic icon illustrating 9-Grid vs 26-Key vs EN-26 inside the Keyboard Layout Picker panel.
 */
private class LayoutSchematicView(
    context: Context,
    private val mode: KeyboardLayoutMode,
    private val strokeColor: Int,
    private val accentColor: Int
) : View(context) {
    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.3f)
        color = strokeColor
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = accentColor
        textSize = dp(10.5f)
        isFakeBoldText = true
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = dp(4f)
        rect.set(pad, pad, width - pad, height - pad)
        canvas.drawRoundRect(rect, dp(5f), dp(5f), boxPaint)

        when (mode) {
            KeyboardLayoutMode.PINYIN_9 -> {
                // Crisp 3x3 grid dots/cells
                val cellW = (rect.width() - dp(8f)) / 3f
                val cellH = (rect.height() - dp(8f)) / 3f
                for (r in 0..2) {
                    for (c in 0..2) {
                        val l = rect.left + dp(3f) + c * (cellW + dp(1f))
                        val t = rect.top + dp(3f) + r * (cellH + dp(1f))
                        canvas.drawRoundRect(l, t, l + cellW - dp(1f), t + cellH - dp(1f), dp(1.5f), dp(1.5f), boxPaint)
                    }
                }
            }
            KeyboardLayoutMode.PINYIN_26 -> {
                val fm = textPaint.fontMetrics
                canvas.drawText("拼 QW", width * 0.5f, height * 0.5f - (fm.ascent + fm.descent) * 0.5f, textPaint)
            }
            KeyboardLayoutMode.ENGLISH_26 -> {
                val fm = textPaint.fontMetrics
                canvas.drawText("EN az", width * 0.5f, height * 0.5f - (fm.ascent + fm.descent) * 0.5f, textPaint)
            }
            KeyboardLayoutMode.STROKE_9 -> {
                val fm = textPaint.fontMetrics
                canvas.drawText("一丨丿丶", width * 0.5f, height * 0.5f - (fm.ascent + fm.descent) * 0.5f, textPaint)
            }
        }
    }
}

/**
 * Custom crisp monochrome vector icon view for the 5-icon minimalist IME toolbar.
 */
internal class ToolbarIconView(
    context: Context,
    private val iconType: Type
) : View(context) {

    enum class Type {
        SETTINGS, KEYBOARD, CAT_SKIN, SMILE, SOUND, HIDE_KB, BACK
    }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    var iconColor: Int = Color.parseColor("#2C2F36")
        set(value) {
            field = value
            invalidate()
        }
    var pillColor: Int = Color.TRANSPARENT
        set(value) {
            field = value
            invalidate()
        }
    var isMuted: Boolean = false
        set(value) {
            field = value
            invalidate()
        }
    var isNineGridBadge: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = dp(1.4f)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val tempRect = RectF()
    private val tempPath = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f

        // Plump rounded pill active highlight following whichever panel is currently open!
        if (pillColor != Color.TRANSPARENT) {
            fillPaint.color = pillColor
            val halfW = dp(17.5f)
            val halfH = dp(13.5f)
            tempRect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
            canvas.drawRoundRect(tempRect, halfH, halfH, fillPaint)
        }

        strokePaint.color = iconColor
        fillPaint.color = iconColor

        when (iconType) {
            Type.SETTINGS -> {
                val teeth = 6
                val outerR = dp(7.8f)
                val innerR = dp(5.5f)
                val step = (2.0 * Math.PI) / (teeth * 4)
                tempPath.reset()
                for (i in 0 until teeth * 4) {
                    val phase = i % 4
                    val r = if (phase == 0 || phase == 1) outerR else innerR
                    val angle = i * step - Math.PI / 2.0
                    val x = cx + (Math.cos(angle) * r).toFloat()
                    val y = cy + (Math.sin(angle) * r).toFloat()
                    if (i == 0) tempPath.moveTo(x, y) else tempPath.lineTo(x, y)
                }
                tempPath.close()
                canvas.drawPath(tempPath, strokePaint)
                canvas.drawCircle(cx, cy, dp(2.4f), strokePaint)
            }
            Type.KEYBOARD -> {
                if (isNineGridBadge) {
                    // Draw a sleek 3x3 9-grid icon when user is in Pinyin 9-Grid mode!
                    tempRect.set(cx - dp(7.2f), cy - dp(6.4f), cx + dp(7.2f), cy + dp(6.4f))
                    canvas.drawRoundRect(tempRect, dp(2.2f), dp(2.2f), strokePaint)
                    for (r in -1..1) {
                        for (c in -1..1) {
                            canvas.drawCircle(cx + c * dp(3.4f), cy + r * dp(3.1f), dp(0.95f), fillPaint)
                        }
                    }
                } else {
                    // Standard 26-key keyboard line icon
                    tempRect.set(cx - dp(8.5f), cy - dp(5.5f), cx + dp(8.5f), cy + dp(5.5f))
                    canvas.drawRoundRect(tempRect, dp(2f), dp(2f), strokePaint)
                    for (i in -2..2) {
                        canvas.drawCircle(cx + i * dp(2.7f), cy - dp(1.8f), dp(0.75f), fillPaint)
                    }
                    canvas.drawLine(cx - dp(4.5f), cy + dp(2.3f), cx + dp(4.5f), cy + dp(2.3f), strokePaint)
                }
            }
            Type.CAT_SKIN -> {
                tempPath.reset()
                tempPath.moveTo(cx - dp(6.8f), cy - dp(1.5f))
                tempPath.lineTo(cx - dp(5.8f), cy - dp(7.6f))
                tempPath.lineTo(cx - dp(1.8f), cy - dp(4.5f))
                tempPath.lineTo(cx + dp(1.8f), cy - dp(4.5f))
                tempPath.lineTo(cx + dp(5.8f), cy - dp(7.6f))
                tempPath.lineTo(cx + dp(6.8f), cy - dp(1.5f))
                tempPath.quadTo(cx + dp(7.6f), cy + dp(6.5f), cx, cy + dp(6.6f))
                tempPath.quadTo(cx - dp(7.6f), cy + dp(6.5f), cx - dp(6.8f), cy - dp(1.5f))
                tempPath.close()
                canvas.drawPath(tempPath, strokePaint)
                canvas.drawCircle(cx - dp(2.4f), cy + dp(0.5f), dp(1.0f), fillPaint)
                canvas.drawCircle(cx + dp(2.4f), cy + dp(0.5f), dp(1.0f), fillPaint)
            }
            Type.SMILE -> {
                canvas.drawCircle(cx, cy, dp(7.6f), strokePaint)
                canvas.drawCircle(cx - dp(2.6f), cy - dp(1.6f), dp(1.0f), fillPaint)
                canvas.drawCircle(cx + dp(2.6f), cy - dp(1.6f), dp(1.0f), fillPaint)
                tempRect.set(cx - dp(3.8f), cy - dp(1.5f), cx + dp(3.8f), cy + dp(3.8f))
                canvas.drawArc(tempRect, 20f, 140f, false, strokePaint)
            }
            Type.SOUND -> {
                tempPath.reset()
                tempPath.moveTo(cx - dp(6.5f), cy - dp(2.4f))
                tempPath.lineTo(cx - dp(3.2f), cy - dp(2.4f))
                tempPath.lineTo(cx + dp(0.8f), cy - dp(6.0f))
                tempPath.lineTo(cx + dp(0.8f), cy + dp(6.0f))
                tempPath.lineTo(cx - dp(3.2f), cy + dp(2.4f))
                tempPath.lineTo(cx - dp(6.5f), cy + dp(2.4f))
                tempPath.close()
                canvas.drawPath(tempPath, strokePaint)
                if (isMuted) {
                    canvas.drawLine(cx + dp(3.2f), cy - dp(2.6f), cx + dp(7.6f), cy + dp(2.6f), strokePaint)
                    canvas.drawLine(cx + dp(7.6f), cy - dp(2.6f), cx + dp(3.2f), cy + dp(2.6f), strokePaint)
                } else {
                    tempRect.set(cx - dp(1f), cy - dp(4.2f), cx + dp(5.2f), cy + dp(4.2f))
                    canvas.drawArc(tempRect, -45f, 90f, false, strokePaint)
                    tempRect.set(cx - dp(1.5f), cy - dp(6.8f), cx + dp(7.8f), cy + dp(6.8f))
                    canvas.drawArc(tempRect, -45f, 90f, false, strokePaint)
                }
            }
            Type.HIDE_KB -> {
                tempRect.set(cx - dp(7.5f), cy - dp(6.5f), cx + dp(7.5f), cy + dp(2.2f))
                canvas.drawRoundRect(tempRect, dp(1.8f), dp(1.8f), strokePaint)
                canvas.drawLine(cx - dp(3.8f), cy - dp(2.2f), cx + dp(3.8f), cy - dp(2.2f), strokePaint)
                canvas.drawLine(cx - dp(3.2f), cy + dp(5.0f), cx, cy + dp(7.8f), strokePaint)
                canvas.drawLine(cx, cy + dp(7.8f), cx + dp(3.2f), cy + dp(5.0f), strokePaint)
            }
            Type.BACK -> {
                // Crisp minimalist left-arrow back icon in exact same position as Settings gear
                canvas.drawLine(cx + dp(6.5f), cy, cx - dp(6.5f), cy, strokePaint)
                canvas.drawLine(cx - dp(1.0f), cy - dp(5.6f), cx - dp(6.8f), cy, strokePaint)
                canvas.drawLine(cx - dp(6.8f), cy, cx - dp(1.0f), cy + dp(5.6f), strokePaint)
            }
        }
    }
}

/**
 * Complete self-contained Cat IME keyboard root view.
 * Top toolbar features a clean 5-icon minimalist UX with dynamic pink capsule focus tracking.
 */
class CatKeyboardContainer(
    context: Context,
    private val soundEngine: CatSoundEngine
) : FrameLayout(context) {

    interface HostCallbacks {
        fun onKeyPressed(key: KeySpec)
        fun onCandidateSelected(candidate: Candidate)
        fun onDirectTextInsert(text: String)
        fun onLayoutModeChanged(mode: KeyboardLayoutMode)
        fun onSwitchImeRequested()
        fun onHideKeyboardRequested()
        fun onOpenSettingsRequested()
        fun onThemeChanged(isDark: Boolean, backgroundColor: Int)
    }

    var callbacks: HostCallbacks? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private fun dpF(v: Float): Float = v * density

    private var isDarkMode = CatSkinStore.isDarkMode(context)
    private var themeColors = if (isDarkMode) CatKeyboardThemes.DARK else CatKeyboardThemes.LIGHT
    private var copy: LocalizedCopy = AppStrings.current(context)
    private var savedModeBeforeAutoEnglish: KeyboardLayoutMode? = null

    private val rootColumn: LinearLayout
    private val headerFrame: FrameLayout
    private val toolbarRow: LinearLayout
    private val panelHeaderRow: LinearLayout
    private lateinit var panelBackBtn: ToolbarIconView
    private lateinit var panelTitleText: TextView
    private lateinit var panelHideBtn: ToolbarIconView
    private val candidateColumn: LinearLayout
    private val pinyinPreviewText: TextView
    private val candidateRecycler: RecyclerView
    private val candidateAdapter: CandidateAdapter
    private val clearOrHideBtn: TextView

    private val bodyStack: FrameLayout
    val keyboardView: CatKeyboardView
    private val panelScroll: ScrollView
    private val panelContainer: LinearLayout
    private var activePanel: String? = null // null | "layouts" | "settings" | "cats" | "emoji"

    val catOverlay: ColtOverlayView

    private val toolbarIcons = ArrayList<ToolbarIconView>()
    private lateinit var settingsTabBtn: ToolbarIconView
    private lateinit var kbTabBtn: ToolbarIconView
    private lateinit var catTabBtn: ToolbarIconView
    private lateinit var emojiTabBtn: ToolbarIconView
    private lateinit var soundBtn: ToolbarIconView

    private val emojis = listOf(
        "😂", "🤣", "😊", "🥰", "😍", "😘", "😎", "🥳",
        "🐱", "🐈‍⬛", "🐾", "🐶", "🐰", "🐻", "🐼", "🦊",
        "😭", "😤", "😠", "🥺", "😳", "🤔", "😴", "🤯",
        "👍", "👏", "🙏", "💪", "👌", "❤️", "🔥", "✨",
        "🎉", "🌸", "🌙", "☀️", "☕", "🧋", "🍔", "🎂"
    )

    init {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        clipChildren = false
        clipToPadding = false

        rootColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }

        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val headerDp = if (isLandscape) 46f else 56f
        val bodyDp = if (isLandscape) 168f else 224f
        val headerH = dp(headerDp)
        headerFrame = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, headerH)
            setPadding(dp(8f), dp(4f), dp(8f), dp(2f))
        }

        toolbarRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        // Dedicated sub-panel header: [← Back] [Panel Title] [Cat Stage] [Hide KB]
        panelHeaderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        buildPanelHeader()

        candidateColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        pinyinPreviewText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(dp(8f), dp(1f), dp(96f), 0)
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(18f))
        }
        candidateColumn.addView(pinyinPreviewText)

        val candRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(30f))
        }
        candidateAdapter = CandidateAdapter { cand ->
            soundEngine.playKeySound(KeyFeedbackType.ACTION)
            callbacks?.onCandidateSelected(cand)
        }
        candidateRecycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = candidateAdapter
            clipToPadding = false
            setPadding(dp(4f), 0, dp(64f), 0)
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        }
        clearOrHideBtn = TextView(context).apply {
            text = "⌄"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            layoutParams = LinearLayout.LayoutParams(dp(34f), LayoutParams.MATCH_PARENT)
            setOnClickListener { callbacks?.onHideKeyboardRequested() }
        }
        candRow.addView(candidateRecycler)
        candRow.addView(clearOrHideBtn)
        candidateColumn.addView(candRow)

        bodyStack = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(bodyDp))
        }

        catOverlay = ColtOverlayView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            setHeaderHeight(dpF(headerDp))
            setCatScale(if (isLandscape) 0.84f else 1f)
            setSkin(CatSkinStore.getSkin(context))
        }

        val initialLayout = CatSkinStore.getLayoutMode(context)
        keyboardView = CatKeyboardView(context).apply {
            hapticEnabled = CatSkinStore.isHapticEnabled(context)
            setCompactLandscape(isLandscape)
            setLayoutMode(initialLayout)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            listener = object : CatKeyboardView.Listener {
                override fun onKeyTriggered(
                    key: KeySpec,
                    centerX: Float,
                    centerY: Float,
                    feedbackType: KeyFeedbackType
                ) {
                    soundEngine.playGunshot()
                    val overlayX = centerX + bodyStack.left
                    val overlayY = centerY + bodyStack.top
                    catOverlay.onKeyStrike(overlayX, overlayY, feedbackType)
                    callbacks?.onKeyPressed(key)
                }
            }
        }

        buildToolbar()
        headerFrame.addView(toolbarRow)
        headerFrame.addView(panelHeaderRow)
        headerFrame.addView(candidateColumn)
        rootColumn.addView(headerFrame)

        bodyStack.addView(keyboardView)

        panelScroll = ScrollView(context).apply {
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            setPadding(dp(8f), dp(4f), dp(8f), dp(6f))
        }
        panelContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        panelScroll.addView(panelContainer)
        bodyStack.addView(panelScroll)

        rootColumn.addView(bodyStack)
        addView(rootColumn)
        addView(catOverlay)

        syncKeyboardIconBadge()
        applyTheme()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val childWSpec = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val hSize = MeasureSpec.getSize(heightMeasureSpec)
        val childHSpec = if (hMode == MeasureSpec.UNSPECIFIED || hSize == 0) {
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        } else {
            MeasureSpec.makeMeasureSpec(hSize, MeasureSpec.AT_MOST)
        }
        rootColumn.measure(childWSpec, childHSpec)
        val exactH = rootColumn.measuredHeight
        catOverlay.measure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(exactH, MeasureSpec.EXACTLY)
        )
        setMeasuredDimension(w, exactH)
    }

    /**
     * 5-Icon Minimalist Golden Toolbar:
     * [Settings (1.425)] [Keyboard/Layouts (1.425)] [Cat Skin (1.425)] [Emoji (1.425)] [Sound (1.425)]
     * + [Cat Stage (1.95 -> center at 81.0%!)] + [Hide Keyboard (0.925)] = 10.0 total weight!
     */
    private fun buildToolbar() {
        fun addIcon(type: ToolbarIconView.Type, weight: Float = 1.425f, onClick: () -> Unit): ToolbarIconView {
            val view = ToolbarIconView(context, type).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(36f), weight)
                setOnClickListener {
                    soundEngine.playKeySound(KeyFeedbackType.ACTION)
                    onClick()
                }
            }
            toolbarIcons.add(view)
            toolbarRow.addView(view)
            return view
        }

        settingsTabBtn = addIcon(ToolbarIconView.Type.SETTINGS) { togglePanel("settings") }

        // Smart Keyboard button UX:
        // - If another drawer (settings/cats/emoji) is open -> 1 tap immediately returns to typing keyboard!
        // - If already on typing keyboard -> 1 tap opens the 3-card Keyboard Layout Switcher (9宫格 / 26键 / 英文26键)!
        kbTabBtn = addIcon(ToolbarIconView.Type.KEYBOARD) {
            when (activePanel) {
                null -> showPanel("layouts")
                "layouts" -> showPanel(null)
                else -> showPanel(null)
            }
        }

        catTabBtn = addIcon(ToolbarIconView.Type.CAT_SKIN) { togglePanel("cats") }
        emojiTabBtn = addIcon(ToolbarIconView.Type.SMILE) { togglePanel("emoji") }

        soundBtn = addIcon(ToolbarIconView.Type.SOUND) {
            soundEngine.soundEnabled = !soundEngine.soundEnabled
            CatSkinStore.setSoundEnabled(context, soundEngine.soundEnabled)
            soundBtn.isMuted = !soundEngine.soundEnabled
            if (activePanel == "settings") showPanel("settings")
        }
        soundBtn.isMuted = !soundEngine.soundEnabled

        // Spacious Cat Stage centered around x = 81.2% (zero icon crowding!)
        val catSlot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(36f), 1.95f)
            isClickable = false
        }
        toolbarRow.addView(catSlot)

        addIcon(ToolbarIconView.Type.HIDE_KB, weight = 0.925f) { callbacks?.onHideKeyboardRequested() }
    }

    private fun buildPanelHeader() {
        // Exact same 1.425 weight as leftmost Settings gear so ⚙ morphs in-place into ← !
        panelBackBtn = ToolbarIconView(context, ToolbarIconView.Type.BACK).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(36f), 1.425f)
            setOnClickListener {
                soundEngine.playKeySound(KeyFeedbackType.ACTION)
                showPanel(null)
            }
        }
        panelTitleText = TextView(context).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            paint.isFakeBoldText = true
            setPadding(dp(4f), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, dp(36f), 5.70f)
        }
        val catSlot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(36f), 1.95f)
            isClickable = false
        }
        panelHideBtn = ToolbarIconView(context, ToolbarIconView.Type.HIDE_KB).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(36f), 0.925f)
            setOnClickListener {
                soundEngine.playKeySound(KeyFeedbackType.ACTION)
                callbacks?.onHideKeyboardRequested()
            }
        }
        panelHeaderRow.addView(panelBackBtn)
        panelHeaderRow.addView(panelTitleText)
        panelHeaderRow.addView(catSlot)
        panelHeaderRow.addView(panelHideBtn)
    }

    fun handleBackPressed(): Boolean {
        if (activePanel != null) {
            showPanel(null)
            return true
        }
        return false
    }

    private fun togglePanel(name: String) {
        if (activePanel == name) showPanel(null) else showPanel(name)
    }

    private fun syncKeyboardIconBadge() {
        kbTabBtn.isNineGridBadge = (keyboardView.getLayoutMode() == KeyboardLayoutMode.PINYIN_9)
    }

    fun applyLayoutMode(mode: KeyboardLayoutMode, persist: Boolean = true) {
        keyboardView.setLayoutMode(mode)
        if (persist) {
            savedModeBeforeAutoEnglish = null
            CatSkinStore.setLayoutMode(context, mode)
        }
        syncKeyboardIconBadge()
        if (activePanel == "layouts") {
            showPanel("layouts")
        }
    }

    fun refreshLocalization() {
        copy = AppStrings.current(context)
        keyboardView.setLocalizedCopy(copy)
        activePanel?.let { showPanel(it) }
    }

    fun showPanel(name: String?) {
        activePanel = name
        if (name == null) {
            panelScroll.visibility = View.GONE
            keyboardView.visibility = View.VISIBLE
            panelHeaderRow.visibility = View.GONE
            if (candidateColumn.visibility != View.VISIBLE) {
                toolbarRow.visibility = View.VISIBLE
            }
            updateToolbarFocusPill()
            return
        }
        keyboardView.visibility = View.GONE
        panelScroll.visibility = View.VISIBLE
        toolbarRow.visibility = View.GONE
        panelHeaderRow.visibility = View.VISIBLE
        panelTitleText.text = when (name) {
            "layouts" -> copy.panelLayouts
            "settings" -> copy.panelSettings
            "cats" -> copy.panelCats
            "emoji" -> copy.panelEmoji
            else -> ""
        }
        updateToolbarFocusPill()

        panelContainer.removeAllViews()
        panelScroll.scrollTo(0, 0)
        when (name) {
            "layouts" -> {
                val cur = keyboardView.getLayoutMode()
                // Show English 26-Key first for English UI, Pinyin 9-Grid first for Chinese UI
                val orderedModes = if (copy.lang == UiLanguage.EN) {
                    listOf(KeyboardLayoutMode.ENGLISH_26, KeyboardLayoutMode.PINYIN_26, KeyboardLayoutMode.PINYIN_9, KeyboardLayoutMode.STROKE_9)
                } else {
                    listOf(KeyboardLayoutMode.PINYIN_9, KeyboardLayoutMode.STROKE_9, KeyboardLayoutMode.PINYIN_26, KeyboardLayoutMode.ENGLISH_26)
                }
                orderedModes.forEach { mode ->
                    panelContainer.addView(buildLayoutModeCard(mode, selected = (mode == cur && !keyboardView.isSymbols())))
                }
            }
            "settings" -> {
                val uiPref = CatSkinStore.getUiLanguage(context)
                val tiles = listOf(
                    buildSettingTile(
                        title = copy.setSound,
                        status = if (soundEngine.soundEnabled) copy.stateOn else copy.stateMuted,
                        active = soundEngine.soundEnabled
                    ) {
                        soundEngine.soundEnabled = !soundEngine.soundEnabled
                        CatSkinStore.setSoundEnabled(context, soundEngine.soundEnabled)
                        soundBtn.isMuted = !soundEngine.soundEnabled
                        showPanel("settings")
                    },
                    buildSettingTile(
                        title = copy.setHaptic,
                        status = if (keyboardView.hapticEnabled) copy.stateOn else copy.stateOff,
                        active = keyboardView.hapticEnabled
                    ) {
                        keyboardView.hapticEnabled = !keyboardView.hapticEnabled
                        CatSkinStore.setHapticEnabled(context, keyboardView.hapticEnabled)
                        showPanel("settings")
                    },
                    buildSettingTile(
                        title = copy.setBtMute,
                        status = if (soundEngine.muteOnBluetooth) copy.stateOn else copy.stateOff,
                        active = soundEngine.muteOnBluetooth
                    ) {
                        soundEngine.muteOnBluetooth = !soundEngine.muteOnBluetooth
                        CatSkinStore.setMuteOnBluetooth(context, soundEngine.muteOnBluetooth)
                        showPanel("settings")
                    },
                    buildSettingTile(
                        title = copy.setTheme,
                        status = if (isDarkMode) copy.stateDark else copy.stateLight,
                        active = isDarkMode
                    ) {
                        isDarkMode = !isDarkMode
                        CatSkinStore.setDarkMode(context, isDarkMode)
                        applyTheme()
                    },
                    buildSettingTile(
                        title = copy.setUiLang,
                        status = AppStrings.uiLangLabel(uiPref, copy.lang),
                        active = uiPref != UiLanguage.AUTO
                    ) {
                        val nextLang = uiPref.next()
                        CatSkinStore.setUiLanguage(context, nextLang)
                        refreshLocalization()
                    },
                    buildSettingTile(
                        title = copy.setSwitchIme,
                        status = copy.setSwitchImeSub,
                        active = false
                    ) {
                        callbacks?.onSwitchImeRequested()
                    }
                )
                addChunkedRows(tiles, columns = 2)
                val credit = TextView(context).apply {
                    text = "CatIME · X: @maobao_ai"
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(themeColors.pinyinText)
                    alpha = 0.72f
                    setPadding(0, dp(4f), 0, dp(2f))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }
                panelContainer.addView(credit)
            }
            "cats" -> {
                val currentSkin = catOverlay.getSkin()
                val cards = CatSkin.values().map { skin ->
                    buildCatSkinCard(skin, selected = (skin == currentSkin))
                }
                addChunkedRows(cards, columns = 2)
                val credit = TextView(context).apply {
                    text = "CatIME · X: @maobao_ai"
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(themeColors.pinyinText)
                    alpha = 0.72f
                    setPadding(0, dp(6f), 0, dp(2f))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }
                panelContainer.addView(credit)
            }
            "emoji" -> {
                val emojiViews = emojis.map { e ->
                    buildPanelCell(e, 22f) {
                        soundEngine.playKeySound(KeyFeedbackType.LETTER)
                        callbacks?.onDirectTextInsert(e)
                    }
                }
                addChunkedRows(emojiViews, columns = 8)
                val phraseViews = copy.quickPhrases.map { p ->
                    buildPanelCell(p, 12.5f) {
                        soundEngine.playKeySound(KeyFeedbackType.LETTER)
                        callbacks?.onDirectTextInsert(p)
                    }
                }
                addChunkedRows(phraseViews, columns = 2)
            }
        }
    }

    private fun addChunkedRows(views: List<View>, columns: Int) {
        views.chunked(columns).forEach { chunk ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            for (v in chunk) {
                row.addView(v)
            }
            // Pad incomplete final row with invisible weighted spacers so columns stay uniform
            repeat(columns - chunk.size) {
                row.addView(View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                })
            }
            panelContainer.addView(row)
        }
    }

    private fun buildLayoutModeCard(mode: KeyboardLayoutMode, selected: Boolean): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            background = GradientDrawable().apply {
                setColor(themeColors.keyBg)
                cornerRadius = dpF(12f)
                if (selected) {
                    setStroke(dp(2f), themeColors.actionKeyBg)
                } else {
                    setStroke(dp(1f), themeColors.keyShadow)
                }
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(62f)
            ).apply {
                setMargins(dp(4f), dp(4f), dp(4f), dp(4f))
            }
            setOnClickListener {
                soundEngine.playKeySound(KeyFeedbackType.ACTION)
                applyLayoutMode(mode, persist = true)
                callbacks?.onLayoutModeChanged(mode)
                showPanel(null)
            }
        }

        val schematic = LayoutSchematicView(
            context = context,
            mode = mode,
            strokeColor = if (selected) themeColors.actionKeyBg else themeColors.toolbarIcon,
            accentColor = if (selected) themeColors.actionKeyBg else themeColors.keyText
        ).apply {
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(36f)).apply {
                marginEnd = dp(12f)
            }
        }

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(context).apply {
            text = AppStrings.layoutTitle(mode, copy.lang)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(if (selected) themeColors.actionKeyBg else themeColors.keyText)
            paint.isFakeBoldText = true
        })
        col.addView(TextView(context).apply {
            text = AppStrings.layoutSubtitle(mode, copy.lang)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(themeColors.pinyinText)
            setPadding(0, dp(2f), 0, 0)
        })

        val badge = TextView(context).apply {
            text = if (selected) copy.badgeCurrent else copy.badgeSwitch
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            paint.isFakeBoldText = true
            setPadding(dp(11f), dp(5f), dp(11f), dp(5f))
            setTextColor(if (selected) Color.WHITE else themeColors.keyText)
            background = GradientDrawable().apply {
                setColor(if (selected) themeColors.actionKeyBg else themeColors.background)
                cornerRadius = dpF(14f)
            }
        }

        row.addView(schematic)
        row.addView(col)
        row.addView(badge)
        return row
    }

    private fun buildSettingTile(
        title: String,
        status: String,
        active: Boolean,
        clickable: Boolean = true,
        onClick: () -> Unit
    ): View {
        val tile = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
            background = GradientDrawable().apply {
                setColor(themeColors.keyBg)
                cornerRadius = dpF(11f)
                if (active) {
                    setStroke(dp(1.6f), themeColors.actionKeyBg)
                } else {
                    setStroke(dp(1f), themeColors.keyShadow)
                }
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(60f), 1f).apply {
                setMargins(dp(4f), dp(4f), dp(4f), dp(4f))
            }
            if (clickable) {
                setOnClickListener {
                    soundEngine.playKeySound(KeyFeedbackType.ACTION)
                    onClick()
                }
            }
        }
        tile.addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(themeColors.keyText)
            paint.isFakeBoldText = true
        })
        tile.addView(TextView(context).apply {
            text = status
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(if (active) themeColors.actionKeyBg else themeColors.pinyinText)
            setPadding(0, dp(2f), 0, 0)
        })
        return tile
    }

    private fun buildCatSkinCard(skin: CatSkin, selected: Boolean): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10f), dp(8f), dp(12f), dp(8f))
            background = GradientDrawable().apply {
                setColor(themeColors.keyBg)
                cornerRadius = dpF(12f)
                if (selected) {
                    setStroke(dp(2f), themeColors.actionKeyBg)
                } else {
                    setStroke(dp(1f), themeColors.keyShadow)
                }
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(84f), 1f).apply {
                setMargins(dp(5f), dp(5f), dp(5f), dp(5f))
            }
            setOnClickListener {
                soundEngine.playKeySound(KeyFeedbackType.ACTION)
                setCatSkin(skin)
                CatSkinStore.setSkin(context, skin)
                showPanel(null)
            }
        }

        val preview = MiniCatPreviewView(context, skin, previewScale = 0.85f).apply {
            darkBackground = isDarkMode
            layoutParams = LinearLayout.LayoutParams(dp(52f), dp(56f)).apply {
                marginEnd = dp(8f)
            }
        }

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        val nameText = AppStrings.catName(skin, copy.lang)
        col.addView(TextView(context).apply {
            text = if (selected) "$nameText ✓" else nameText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setTextColor(if (selected) themeColors.actionKeyBg else themeColors.keyText)
            paint.isFakeBoldText = true
        })
        col.addView(TextView(context).apply {
            text = AppStrings.catTag(skin, copy.lang)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(themeColors.pinyinText)
            setPadding(0, dp(2f), 0, 0)
        })

        card.addView(preview)
        card.addView(col)
        return card
    }

    fun setCatSkin(skin: CatSkin) {
        catOverlay.setSkin(skin)
        if (activePanel == "cats") {
            showPanel("cats")
        }
    }

    private fun buildPanelCell(text: String, textSp: Float, onClick: () -> Unit): View {
        return TextView(context).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            setTextColor(themeColors.keyText)
            setPadding(dp(4f), dp(10f), dp(4f), dp(10f))
            background = GradientDrawable().apply {
                setColor(themeColors.keyBg)
                cornerRadius = dpF(8f)
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
            }
            setOnClickListener { onClick() }
        }
    }

    /**
     * Clean minimalist toolbar styling: uniform line icons with no permanent background pill.
     */
    private fun updateToolbarFocusPill() {
        for (icon in toolbarIcons) {
            icon.pillColor = Color.TRANSPARENT
            icon.iconColor = themeColors.toolbarIcon
        }
    }

    fun updateCandidates(composingText: String, candidates: List<Candidate>) {
        if (composingText.isEmpty()) {
            candidateColumn.visibility = View.GONE
            if (activePanel == null) {
                toolbarRow.visibility = View.VISIBLE
                panelHeaderRow.visibility = View.GONE
            } else {
                toolbarRow.visibility = View.GONE
                panelHeaderRow.visibility = View.VISIBLE
            }
            candidateAdapter.submitList(emptyList())
        } else {
            toolbarRow.visibility = View.GONE
            panelHeaderRow.visibility = View.GONE
            candidateColumn.visibility = View.VISIBLE
            pinyinPreviewText.text = composingText
            candidateAdapter.submitList(candidates)
            candidateRecycler.scrollToPosition(0)
        }
    }

    fun setFieldContext(isPassword: Boolean, preferAsciiEnglish: Boolean) {
        catOverlay.setPasswordMode(isPassword)
        if (isPassword || preferAsciiEnglish) {
            if (isPassword) showPanel(null)
            if (savedModeBeforeAutoEnglish == null) {
                savedModeBeforeAutoEnglish = CatSkinStore.getLayoutMode(context)
            }
            applyLayoutMode(KeyboardLayoutMode.ENGLISH_26, persist = false)
        } else {
            savedModeBeforeAutoEnglish?.let { prevMode ->
                applyLayoutMode(prevMode, persist = false)
                savedModeBeforeAutoEnglish = null
            } ?: run {
                applyLayoutMode(CatSkinStore.getLayoutMode(context), persist = false)
            }
        }
    }

    fun onHideCleanup() {
        keyboardView.cancelAllTouches()
        if (activePanel != null) {
            showPanel(null)
        }
    }

    fun applyConfiguration(newConfig: Configuration) {
        val isLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        val headerDp = if (isLandscape) 46f else 56f
        val bodyDp = if (isLandscape) 168f else 224f
        val targetHeaderH = dp(headerDp)
        val targetBodyH = dp(bodyDp)
        var changed = false
        if (headerFrame.layoutParams.height != targetHeaderH) {
            headerFrame.layoutParams.height = targetHeaderH
            changed = true
        }
        if (bodyStack.layoutParams.height != targetBodyH) {
            bodyStack.layoutParams.height = targetBodyH
            changed = true
        }
        catOverlay.setHeaderHeight(dpF(headerDp))
        catOverlay.setCatScale(if (isLandscape) 0.84f else 1f)
        keyboardView.setCompactLandscape(isLandscape)
        refreshLocalization()
        if (changed) {
            headerFrame.requestLayout()
            bodyStack.requestLayout()
            requestLayout()
        }
    }

    fun getCurrentThemeBackground(): Int = themeColors.background
    fun isDarkTheme(): Boolean = isDarkMode

    fun setBottomSystemInset(bottomPx: Int) {
        rootColumn.setPadding(0, 0, 0, bottomPx)
        requestLayout()
    }

    private fun applyTheme() {
        themeColors = if (isDarkMode) CatKeyboardThemes.DARK else CatKeyboardThemes.LIGHT
        background = GradientDrawable().apply {
            setColor(themeColors.background)
            cornerRadii = floatArrayOf(
                dpF(18f), dpF(18f),
                dpF(18f), dpF(18f),
                0f, 0f, 0f, 0f
            )
        }
        keyboardView.setTheme(themeColors)
        candidateAdapter.setTheme(themeColors)
        catOverlay.setDarkMode(isDarkMode)
        pinyinPreviewText.setTextColor(themeColors.pinyinText)
        clearOrHideBtn.setTextColor(themeColors.toolbarIcon)
        panelBackBtn.iconColor = themeColors.toolbarIcon
        panelHideBtn.iconColor = themeColors.toolbarIcon
        panelTitleText.setTextColor(themeColors.keyText)
        updateToolbarFocusPill()
        activePanel?.let { showPanel(it) }
        callbacks?.onThemeChanged(isDarkMode, themeColors.background)
    }
}
