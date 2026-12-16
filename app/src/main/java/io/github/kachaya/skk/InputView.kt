package io.github.kachaya.skk

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.preference.PreferenceManager
import com.google.android.flexbox.FlexboxLayout
import io.github.kachaya.skk.engine.Candidate
import io.github.kachaya.skk.keyboard.DefaultLayouts
import io.github.kachaya.skk.keyboard.EmojiKeyboardView
import io.github.kachaya.skk.keyboard.KeyConfig
import io.github.kachaya.skk.keyboard.KeyboardState
import io.github.kachaya.skk.keyboard.KeyboardView
import io.github.kachaya.skk.keyboard.LayoutManager
import io.github.kachaya.skk.keyboard.OnKeyActionListener
import io.github.kachaya.skk.keyboard.QwertyKeyboardView
import io.github.kachaya.skk.keyboard.StrokeKeyboardView
import io.github.kachaya.skk.keyboard.SymbolKeyboardView
import io.github.kachaya.skk.keyboard.TabletKeyboardView
import io.github.kachaya.skk.pref.PrefKeys
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * SKK の入力ビュー（キーボード UI）を管理するクラスです。
 *
 * 変換候補を表示するエリア（HorizontalScrollView）と、記号ボタン等を配置するキーボードエリアを統合して管理します。
 * システム構成（物理キーボードの有無）に応じたレイアウトの自動切り替えや、
 * ユーザー設定（1行表示モード、触覚フィードバック等）に基づく動的な UI 再構築を担当します。
 */
@SuppressLint("ViewConstructor")
class InputView(
    private val inputService: InputService?,
    themedContext: Context
) : LinearLayout(themedContext) {

    private val candidatesLayout: LinearLayout?
    private val candidateBarLayout: View?
    private val candidatesView: HorizontalScrollView?
    private val keyboardLayout: LinearLayout
    private val candidateExpandedScroll: ScrollView?
    private val candidateExpandedFlexbox: FlexboxLayout?
    private val btnExpandCandidates: Button?

    private var isExpanded = false
    private var currentKeyboardView: KeyboardView? = null

    private var hapticEnabled = false
    private var showAnnotation = true
    private var keepCandidateBarVisible = false

    private var adjustedButtonHeight = 0
    private var adjustedCandidateHeight = 0
    private var adjustedCandidateTextSize = 0f

    private var keyboardType: String? = null
    private var strokeAlign = "right"
    private var strokeWidthScale = 1.0f
    private var tabletAlign = "right"
    private var tabletWidthScale = 1.0f

    private var isShifted = false
    private var isShiftLocked = false
    private var isControl = false
    private var isSymbol = false
    private var isSymbolLocked = false
    private var modeText = ""
    private var modeIconResId = 0

    private var candidateButtons: List<Button> = emptyList()
    private var lastEditorInfo: EditorInfo? = null
    private var layoutUpdatedAt: Long = 0
    private var rowCount = 4
    private var candidatePopup: PopupWindow? = null

    /** 絵文字ピッカーが表示中かどうか。 */
    val isEmojiPickerShowing: Boolean
        get() = currentKeyboardView is EmojiKeyboardView

    constructor(context: Context) : this(
        context as? InputService,
        InputService.getThemedContext(context)
    )

    init {
        val layout = LayoutInflater.from(themedContext).inflate(R.layout.input, this)
        candidateBarLayout = layout.findViewById(R.id.candidate_bar_layout)
        candidatesView = layout.findViewById(R.id.candidate_view)
        candidatesLayout = layout.findViewById(R.id.candidates_layout)
        keyboardLayout = layout.findViewById(R.id.keyboard_layout)
        candidateExpandedScroll = layout.findViewById(R.id.candidate_expanded_scroll)
        candidateExpandedFlexbox = layout.findViewById(R.id.candidate_expanded_flexbox)
        btnExpandCandidates = layout.findViewById(R.id.btn_expand_candidates)
        btnExpandCandidates?.setOnClickListener { toggleExpanded() }
        hideCandidatesView()

        readPrefs()

        // システムナビゲーションバー（3ボタンナビ等）との重なりを防止するためのインセット処理
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, v.paddingTop, systemBars.right, systemBars.bottom)
            readPrefs()
            insets
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (PrefKeys.KEYBOARD_TYPE_NONE == keyboardType) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(1, MeasureSpec.EXACTLY))
            return
        }
        val screenHeight = resources.displayMetrics.heightPixels
        val screenWidth = resources.displayMetrics.widthPixels
        val expectedKeyboardHeight = when (keyboardType) {
            PrefKeys.KEYBOARD_TYPE_STROKE -> (min(screenWidth, screenHeight) * strokeWidthScale).toInt() / 2
            "emoji" -> adjustedButtonHeight * 5
            else -> adjustedButtonHeight * rowCount
        }
        val candidateHeight = if (candidateBarLayout != null && candidateBarLayout.visibility != GONE) {
            candidateBarLayout.height.takeIf { it > 0 } ?: adjustedCandidateHeight
        } else {
            0
        }
        val maxHeight = max(screenHeight / 2, candidateHeight + expectedKeyboardHeight) + paddingBottom

        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val requestedHeight = MeasureSpec.getSize(heightMeasureSpec)
        val (finalSize, finalMode) = when (heightMode) {
            MeasureSpec.EXACTLY, MeasureSpec.AT_MOST -> min(requestedHeight, maxHeight) to heightMode
            else -> maxHeight to MeasureSpec.AT_MOST
        }

        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(finalSize, finalMode))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        readPrefs()
    }

    private fun logI(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.i(javaClass.simpleName, msg)
        }
    }

    /**
     * 最新の設定値を SharedPreferences から読み込み、内部状態を更新します。
     */
    fun readPrefs() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)

        val haptic = prefs.getBoolean(PrefKeys.HAPTIC_FEEDBACK, true)
        showAnnotation = prefs.getBoolean(PrefKeys.SHOW_ANNOTATION, true)
        keepCandidateBarVisible = prefs.getBoolean(PrefKeys.KEEP_CANDIDATE_BAR_VISIBLE, false)

        val config = context.resources.configuration
        val hasHardwareKeyboard = config.keyboard != Configuration.KEYBOARD_NOKEYS &&
            config.keyboard != Configuration.KEYBOARD_UNDEFINED &&
            config.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES

        val isPhysical = inputService?.hasHardwareKeyboardConnected() ?: hasHardwareKeyboard
        val showSymbolBar = prefs.getBoolean(PrefKeys.PHYSICAL_KEYBOARD_SHOW_SYMBOL_BAR, true)
        val type = if (isPhysical) {
            if (showSymbolBar) PrefKeys.KEYBOARD_TYPE_SYMBOLS else PrefKeys.KEYBOARD_TYPE_NONE
        } else {
            val prefType = prefs.getString(PrefKeys.KEYBOARD_TYPE, PrefKeys.KEYBOARD_TYPE_QWERTY)
                ?: PrefKeys.KEYBOARD_TYPE_QWERTY
            if (PrefKeys.KEYBOARD_TYPE_SYMBOLS == prefType && !showSymbolBar) {
                PrefKeys.KEYBOARD_TYPE_NONE
            } else {
                prefType
            }
        }

        val prevStrokeAlign = strokeAlign
        val prevTabletAlign = tabletAlign
        val prevStrokeWidthScale = strokeWidthScale
        val prevTabletWidthScale = tabletWidthScale

        val newStrokeWidthScale = prefs.getString(PrefKeys.STROKE_WIDTH_SCALE, "1.0")?.toFloatOrNull() ?: 1.0f
        val newTabletWidthScale = prefs.getString(PrefKeys.TABLET_WIDTH_SCALE, "1.0")?.toFloatOrNull() ?: 1.0f
        val heightScale = (prefs.getString("keyboard_height_scale_$type", null)
            ?: prefs.getString(PrefKeys.KEYBOARD_HEIGHT_SCALE, "1.0"))?.toFloatOrNull() ?: 1.0f
        val candidateHeightScale = prefs.getString(PrefKeys.CANDIDATE_HEIGHT_SCALE, "1.0")?.toFloatOrNull() ?: 1.0f
        val candidateFontSizeSp = prefs.getString(PrefKeys.CANDIDATE_FONT_SIZE, "24")?.toFloatOrNull() ?: 24.0f
        val updatedAt = prefs.getLong(LayoutManager.PREF_LAYOUT_UPDATED, 0)

        val newStrokeAlign = prefs.getString(PrefKeys.STROKE_ALIGN, "right") ?: "right"
        val newTabletAlign = prefs.getString(PrefKeys.TABLET_ALIGN, "right") ?: "right"

        var changed = keyboardType == null ||
            type != keyboardType ||
            updatedAt != layoutUpdatedAt ||
            prevStrokeWidthScale != newStrokeWidthScale ||
            prevTabletWidthScale != newTabletWidthScale ||
            prevStrokeAlign != newStrokeAlign ||
            prevTabletAlign != newTabletAlign

        strokeAlign = newStrokeAlign
        tabletAlign = newTabletAlign
        strokeWidthScale = newStrokeWidthScale
        tabletWidthScale = newTabletWidthScale
        hapticEnabled = haptic
        keyboardType = type
        layoutUpdatedAt = updatedAt

        val screenHeight = resources.displayMetrics.heightPixels
        val density = resources.displayMetrics.density
        val defaultButtonHeight = (resources.getDimension(R.dimen.button_height) * heightScale).toInt()

        rowCount = when (type) {
            PrefKeys.KEYBOARD_TYPE_STROKE, PrefKeys.KEYBOARD_TYPE_NONE -> 0
            PrefKeys.KEYBOARD_TYPE_SYMBOLS -> 1
            "emoji" -> 5
            else -> {
                val baseKey = if (PrefKeys.KEYBOARD_TYPE_TABLET == type) {
                    "custom_tablet_layout"
                } else {
                    "custom_qwerty_layout"
                }
                val layoutStr = LayoutManager.loadLayout(
                    context,
                    "${baseKey}_normal",
                    DefaultLayouts.get(context, "${baseKey}_normal")
                )
                max(1, KeyConfig.layoutFromAnyString(layoutStr).size)
            }
        }

        val minButtonHeight = if (type == PrefKeys.KEYBOARD_TYPE_STROKE || type == PrefKeys.KEYBOARD_TYPE_NONE) {
            0
        } else {
            (32 * density).toInt()
        }

        val availableHeight = max(0, screenHeight - paddingBottom)
        val totalRows = when (type) {
            PrefKeys.KEYBOARD_TYPE_STROKE -> 5
            PrefKeys.KEYBOARD_TYPE_NONE -> 1
            else -> rowCount + 1
        }
        val maxAllowedHeight = (availableHeight / 2) / totalRows
        val newAdjustedButtonHeight = defaultButtonHeight.coerceIn(minButtonHeight, max(minButtonHeight, maxAllowedHeight))

        val newAdjustedCandidateTextSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            candidateFontSizeSp,
            resources.displayMetrics
        )
        val newAdjustedCandidateHeight = (resources.getDimension(R.dimen.candidate_height) *
            (candidateFontSizeSp / 24.0f) * candidateHeightScale).toInt()

        if (adjustedButtonHeight != newAdjustedButtonHeight ||
            adjustedCandidateHeight != newAdjustedCandidateHeight ||
            adjustedCandidateTextSize != newAdjustedCandidateTextSize
        ) {
            adjustedButtonHeight = newAdjustedButtonHeight
            adjustedCandidateHeight = newAdjustedCandidateHeight
            adjustedCandidateTextSize = newAdjustedCandidateTextSize
            changed = keyboardType != null
        }

        btnExpandCandidates?.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, adjustedCandidateTextSize)
            if (adjustedCandidateHeight > 0) {
                minHeight = adjustedCandidateHeight
            }
        }
        if (adjustedCandidateHeight > 0) {
            candidateBarLayout?.minimumHeight = adjustedCandidateHeight
        }

        currentKeyboardView?.let { kv ->
            kv.rowHeight = if (kv is EmojiKeyboardView && adjustedCandidateHeight > 0) {
                adjustedCandidateHeight
            } else {
                adjustedButtonHeight
            }
            kv.readPrefs()
        }

        if (candidateButtons.isEmpty()) {
            hideCandidatesView()
        }

        val editorInfo = lastEditorInfo
        if (changed && editorInfo != null) {
            doStartInputView(editorInfo, true)
        }
    }

    /**
     * 入力ビューが表示される際の再初期化処理を行います。
     */
    fun doStartInputView(editorInfo: EditorInfo, restarting: Boolean) {
        logI("doStartInputView: editorInfo=$editorInfo, restarting=$restarting")
        lastEditorInfo = editorInfo

        keyboardLayout.removeAllViews()
        currentKeyboardView = null

        var height = LayoutParams.WRAP_CONTENT

        if (PrefKeys.KEYBOARD_TYPE_NONE == keyboardType) {
            setBackgroundColor(Color.TRANSPARENT)
            candidateBarLayout?.visibility = GONE
            candidateExpandedScroll?.visibility = GONE
            keyboardLayout.visibility = GONE
            height = 1
        } else {
            background = null
            candidateExpandedScroll?.visibility = GONE
            keyboardLayout.visibility = VISIBLE

            currentKeyboardView = when (keyboardType) {
                PrefKeys.KEYBOARD_TYPE_TABLET -> TabletKeyboardView(context).apply {
                    rowHeight = adjustedButtonHeight
                    onKeyActionListener = OnKeyActionListener(::onClickKey)
                }
                PrefKeys.KEYBOARD_TYPE_QWERTY -> QwertyKeyboardView(context).apply {
                    rowHeight = adjustedButtonHeight
                    onKeyActionListener = OnKeyActionListener(::onClickKey)
                }
                PrefKeys.KEYBOARD_TYPE_STROKE -> {
                    val baseSize = min(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
                    height = (baseSize * strokeWidthScale).toInt() / 2
                    StrokeKeyboardView(context).apply {
                        onKeyActionListener = OnKeyActionListener(::onClickKey)
                        inputService?.let { service ->
                            onHelpListener = StrokeKeyboardView.OnHelpListener { service.showStrokeHelp() }
                        }
                    }
                }
                "emoji" -> {
                    height = adjustedButtonHeight * 5
                    EmojiKeyboardView(context).apply {
                        onKeyActionListener = OnKeyActionListener(::onClickKey)
                        rowHeight = adjustedCandidateHeight.takeIf { it > 0 } ?: adjustedButtonHeight
                    }
                }
                else -> {
                    height = adjustedButtonHeight
                    SymbolKeyboardView(context).apply {
                        onKeyActionListener = OnKeyActionListener(::onClickKey)
                    }
                }
            }
        }

        currentKeyboardView?.let { kv ->
            val lp = LayoutParams(LayoutParams.MATCH_PARENT, height)
            when (kv) {
                is StrokeKeyboardView -> {
                    val baseSize = min(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
                    val targetWidth = (baseSize * strokeWidthScale).toInt()
                    lp.width = targetWidth
                    lp.height = targetWidth / 2
                    lp.gravity = if ("left" == strokeAlign) Gravity.START else Gravity.END
                }
                is TabletKeyboardView -> {
                    val targetWidth = (resources.displayMetrics.widthPixels * tabletWidthScale).toInt()
                    lp.width = if (tabletWidthScale >= 1.0f) LayoutParams.MATCH_PARENT else targetWidth
                    lp.gravity = if ("left" == tabletAlign) Gravity.START else Gravity.END
                }
            }
            keyboardLayout.addView(kv, lp)
        }
        updateKeys()
        if (!restarting) {
            hideCandidatesView()
        } else {
            inputService?.requestUIUpdate()
        }
    }

    /**
     * 絵文字ピッカーを表示します。
     */
    fun showEmojiPicker() {
        keyboardLayout.removeAllViews()
        val ev = EmojiKeyboardView(context).apply {
            onKeyActionListener = OnKeyActionListener(::onClickKey)
            onCloseListener = EmojiKeyboardView.OnCloseListener(::hideEmojiPicker)
            rowHeight = adjustedCandidateHeight.takeIf { it > 0 } ?: adjustedButtonHeight
        }
        currentKeyboardView = ev
        keyboardLayout.addView(ev, LayoutParams(LayoutParams.MATCH_PARENT, adjustedButtonHeight * 5))
        keyboardLayout.visibility = VISIBLE
    }

    /**
     * 絵文字ピッカーを閉じ、通常のキーボードビューに戻します。
     */
    fun hideEmojiPicker() {
        lastEditorInfo?.let { doStartInputView(it, true) }
    }

    /**
     * キーボードのラベルを現在の状態に合わせて更新します。
     */
    fun updateKeys(modeText: String = this.modeText, modeIconResId: Int = this.modeIconResId) {
        this.modeText = modeText
        this.modeIconResId = modeIconResId
        currentKeyboardView?.updateState(
            KeyboardState(
                shifted = isShifted,
                shiftLocked = isShiftLocked,
                control = isControl,
                symbol = isSymbol,
                symbolLocked = isSymbolLocked,
                modeText = this.modeText,
                modeIconResId = this.modeIconResId
            )
        )
    }

    private fun resetModifiers() {
        var changed = false
        if (!isShiftLocked && isShifted) {
            isShifted = false
            changed = true
        }
        if (!isSymbolLocked && isSymbol) {
            isSymbol = false
            changed = true
        }
        if (isControl) {
            isControl = false
            changed = true
        }
        if (changed) {
            updateKeys()
        }
    }

    private fun onClickKey(config: KeyConfig) {
        logI("onClickKey: label=${config.label}, code=${config.code}, shift=$isShifted")
        if (config.code != KeyConfig.CODE_NONE) {
            when (config.code) {
                KeyConfig.CODE_SHIFT -> {
                    when {
                        isShiftLocked -> {
                            isShiftLocked = false
                            isShifted = false
                        }
                        isShifted -> isShiftLocked = true
                        else -> isShifted = true
                    }
                    isControl = false
                    isSymbol = false
                    isSymbolLocked = false
                    updateKeys()
                }
                KeyConfig.CODE_CTRL -> {
                    isControl = !isControl
                    isShifted = isShiftLocked && !isControl
                    isSymbol = false
                    isSymbolLocked = false
                    updateKeys()
                }
                KeyConfig.CODE_SYM -> {
                    when {
                        isSymbolLocked -> {
                            isSymbolLocked = false
                            isSymbol = false
                        }
                        isSymbol -> isSymbolLocked = true
                        else -> isSymbol = true
                    }
                    isShifted = isShiftLocked && !isSymbol
                    isControl = false
                    updateKeys()
                }
                KeyConfig.CODE_ABC -> {
                    isSymbol = false
                    isSymbolLocked = false
                    isControl = false
                    isShifted = isShiftLocked
                    updateKeys()
                }
                KeyConfig.CODE_TAB -> {
                    if (isControl) inputService?.handleCtrlKey(KeyEvent.KEYCODE_TAB)
                    else inputService?.handleTab(isShifted)
                    resetModifiers()
                }
                KeyConfig.CODE_ESC -> {
                    inputService?.handleEscape()
                    resetModifiers()
                }
                KeyConfig.CODE_LEFT -> {
                    inputService?.handleDpad(KeyEvent.KEYCODE_DPAD_LEFT)
                    resetModifiers()
                }
                KeyConfig.CODE_RIGHT -> {
                    inputService?.handleDpad(KeyEvent.KEYCODE_DPAD_RIGHT)
                    resetModifiers()
                }
                KeyConfig.CODE_UP -> {
                    inputService?.handleDpad(KeyEvent.KEYCODE_DPAD_UP)
                    resetModifiers()
                }
                KeyConfig.CODE_DOWN -> {
                    inputService?.handleDpad(KeyEvent.KEYCODE_DPAD_DOWN)
                    resetModifiers()
                }
                KeyConfig.CODE_BACKSPACE -> {
                    if (isControl) inputService?.handleCtrlKey(KeyEvent.KEYCODE_DEL)
                    else inputService?.handleBackspace()
                    resetModifiers()
                }
                KeyConfig.CODE_ENTER -> {
                    if (isControl) inputService?.handleCtrlKey(KeyEvent.KEYCODE_ENTER)
                    else inputService?.handleEnter()
                    resetModifiers()
                }
                KeyConfig.CODE_SPACE -> {
                    if (isControl) inputService?.handleCtrlKey(KeyEvent.KEYCODE_SPACE)
                    else inputService?.processKey(' '.code)
                    resetModifiers()
                }
            }
        } else {
            val key = config.label
            if (key.isEmpty()) return
            when {
                currentKeyboardView is EmojiKeyboardView -> {
                    inputService?.commitText(key, 1)
                    resetModifiers()
                }
                key.length == 1 -> {
                    if (isControl) {
                        val keyCode = getKeyCode(key[0])
                        if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
                            inputService?.handleCtrlKey(keyCode)
                        }
                        isControl = false
                        isShifted = isShiftLocked
                        updateKeys()
                    } else {
                        val c = if (isShifted) key[0].uppercaseChar() else key[0]
                        inputService?.processKey(c.code)
                        resetModifiers()
                    }
                }
                else -> {
                    inputService?.commitText(key, 1)
                    resetModifiers()
                }
            }
        }
    }

    private fun getKeyCode(c: Char): Int {
        val lower = c.lowercaseChar()
        return when (lower) {
            in 'a'..'z' -> KeyEvent.KEYCODE_A + (lower - 'a')
            '[' -> KeyEvent.KEYCODE_LEFT_BRACKET
            ']' -> KeyEvent.KEYCODE_RIGHT_BRACKET
            '\\' -> KeyEvent.KEYCODE_BACKSLASH
            '/' -> KeyEvent.KEYCODE_SLASH
            ',' -> KeyEvent.KEYCODE_COMMA
            '.' -> KeyEvent.KEYCODE_PERIOD
            else -> KeyEvent.KEYCODE_UNKNOWN
        }
    }

    private fun onClickCandidateButton(v: View) {
        if (hapticEnabled) {
            v.isHapticFeedbackEnabled = true
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        inputService?.pickCandidateViewManually(v.tag as Int)
    }

    private fun toggleExpanded() {
        isExpanded = !isExpanded
        updateExpansionState()
    }

    private fun updateExpansionState() {
        val screenHeight = resources.displayMetrics.heightPixels
        val screenWidth = resources.displayMetrics.widthPixels
        val expectedKeyboardHeight = if ("stroke" == keyboardType) {
            (min(screenWidth, screenHeight) * strokeWidthScale).toInt() / 2
        } else {
            adjustedButtonHeight * rowCount
        }

        if (isExpanded) {
            keyboardLayout.visibility = GONE
            candidateExpandedScroll?.let { scroll ->
                scroll.layoutParams = scroll.layoutParams.apply { height = expectedKeyboardHeight }
                scroll.visibility = VISIBLE

                scroll.post {
                    val flexbox = candidateExpandedFlexbox ?: return@post
                    val selectedIdx = candidateButtons.indexOfFirst { it.isSelected }.coerceAtLeast(0)
                    flexbox.getChildAt(selectedIdx)?.let { selectedChip ->
                        val chipTop = selectedChip.top + flexbox.top
                        val density = resources.displayMetrics.density
                        scroll.scrollTo(0, max(0, chipTop - (8 * density).toInt()))
                    }
                }
            }
            btnExpandCandidates?.text = "▲"
        } else {
            keyboardLayout.visibility = if (PrefKeys.KEYBOARD_TYPE_NONE == keyboardType) GONE else VISIBLE
            candidateExpandedScroll?.visibility = GONE
            btnExpandCandidates?.text = "▼"
        }
        requestLayout()
    }

    private fun clearCandidates() {
        candidatesLayout?.removeAllViews()
        candidateExpandedFlexbox?.removeAllViews()
        candidateButtons = emptyList()
    }

    private fun createCandidateButton(
        parent: ViewGroup,
        index: Int,
        text: String,
        isUserDict: Boolean
    ): Button = (LayoutInflater.from(context)
        .inflate(R.layout.candidate_inputview_chip_item, parent, false) as Button).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, adjustedCandidateTextSize)
        if (adjustedCandidateHeight > 0) {
            minHeight = adjustedCandidateHeight
        }
        this.text = text
        if (isUserDict) {
            setTextColor(ContextCompat.getColor(context, R.color.candidate_user_dict_fg))
        }
        setOnClickListener(::onClickCandidateButton)
        tag = index
    }

    fun setCandidates(candidates: List<String>?) {
        clearCandidates()
        val bar = candidatesLayout ?: return
        val flexbox = candidateExpandedFlexbox ?: return
        if (candidates == null) return

        candidateButtons = candidates.mapIndexed { i, text ->
            createCandidateButton(bar, i, text, isUserDict = false).also { bar.addView(it) }
                .also { flexbox.addView(createCandidateButton(flexbox, i, text, isUserDict = false)) }
        }
        selectCandidate(0)
    }

    fun setCandidateObjects(candidates: List<Candidate>?) {
        clearCandidates()
        val bar = candidatesLayout ?: return
        val flexbox = candidateExpandedFlexbox ?: return
        if (candidates == null) return

        val seen = mutableSetOf<String>()
        val filtered = candidates.mapNotNull { c ->
            val label = formatCandidateLabel(c)
            if (seen.add(label)) c to label else null
        }

        candidateButtons = filtered.mapIndexed { i, (c, label) ->
            createCandidateButton(bar, i, label, c.isUserDict).also { bar.addView(it) }
                .also { flexbox.addView(createCandidateButton(flexbox, i, label, c.isUserDict)) }
        }
        selectCandidate(0)
    }

    private fun formatCandidateLabel(c: Candidate): String =
        if (showAnnotation && !c.annotation.isNullOrEmpty()) "${c.candidate};${c.annotation}" else c.candidate

    fun selectCandidate(index: Int) {
        if (index !in candidateButtons.indices) return
        candidatesView?.post {
            if (index !in candidateButtons.indices) return@post
            candidateButtons.forEachIndexed { i, button ->
                button.isSelected = (i == index)
            }
            val selectedButton = candidateButtons[index]
            val scrollToX = selectedButton.left + (selectedButton.width / 2) - (candidatesView.width / 2)
            candidatesView.scrollTo(scrollToX, 0)

            val flexbox = candidateExpandedFlexbox
            val scroll = candidateExpandedScroll
            if (flexbox != null && scroll != null) {
                for (i in 0 until flexbox.childCount) {
                    flexbox.getChildAt(i).isSelected = (i == index)
                }
                flexbox.getChildAt(index)?.let { selectedChip ->
                    val padding = (8 * resources.displayMetrics.density).toInt()
                    val chipTop = selectedChip.top + flexbox.top
                    val chipBottom = chipTop + selectedChip.height
                    val viewHeight = scroll.height

                    if (viewHeight > 0) {
                        when {
                            chipTop < scroll.scrollY + padding ->
                                scroll.smoothScrollTo(0, max(0, chipTop - padding))
                            chipBottom > scroll.scrollY + viewHeight - padding ->
                                scroll.smoothScrollTo(0, chipBottom - viewHeight + padding)
                        }
                    }
                }
            }
        }
    }

    fun showCandidatesView() {
        if (inputService?.isFloatingCandidateEnabled == true) {
            candidateBarLayout?.visibility = GONE
            candidatesView?.visibility = GONE
            btnExpandCandidates?.visibility = GONE
            candidateExpandedScroll?.visibility = GONE
            keyboardLayout.visibility = if (PrefKeys.KEYBOARD_TYPE_NONE == keyboardType) GONE else VISIBLE
            return
        }
        candidateBarLayout?.visibility = VISIBLE
        candidatesView?.visibility = VISIBLE
        btnExpandCandidates?.visibility = VISIBLE
        updateExpansionState()
    }

    fun hideCandidatesView() {
        isExpanded = false
        val showBarWhenEmpty = keepCandidateBarVisible &&
            PrefKeys.KEYBOARD_TYPE_NONE != keyboardType &&
            inputService?.isFloatingCandidateEnabled != true

        val barVisibility = if (showBarWhenEmpty) VISIBLE else GONE
        candidateBarLayout?.visibility = barVisibility
        candidatesView?.visibility = barVisibility
        btnExpandCandidates?.visibility = GONE
        candidateExpandedScroll?.visibility = GONE

        keyboardLayout.visibility = if (PrefKeys.KEYBOARD_TYPE_NONE == keyboardType) GONE else VISIBLE
        updateExpansionState()
    }

    fun hideFloatingCandidates() {
        hideFullWidthCandidatePopup()
    }

    fun hideFullWidthCandidatePopup() {
        candidatePopup?.takeIf { it.isShowing }?.let { popup ->
            runCatching { popup.dismiss() }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        hideFullWidthCandidatePopup()
    }

    fun updateCandidatePopupPosition() {
        val popup = candidatePopup?.takeIf { it.isShowing } ?: return
        if (inputService?.isCursorInvisible == true) {
            runCatching { popup.dismiss() }
            return
        }

        val (x, y, height) = calculateCandidatePopupScreenCoordinates(popup.contentView)
        showPopupAtScreenLocationWithSize(popup, x, y, resources.displayMetrics.widthPixels, height)
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun getStatusBarHeight(): Int {
        ViewCompat.getRootWindowInsets(this)
            ?.getInsets(WindowInsetsCompat.Type.statusBars())
            ?.top
            ?.takeIf { it > 0 }
            ?.let { return it }

        val resourceId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resourceId > 0) resources.getDimensionPixelSize(resourceId) else 0
    }

    private fun calculateTopMaxHeight(contentView: View): Int {
        val density = resources.displayMetrics.density
        val header = contentView.findViewById<View>(R.id.candidate_header)
        val headerHeight = if (header?.visibility == VISIBLE) header.measuredHeight else 0

        val flexbox = contentView.findViewById<FlexboxLayout>(R.id.candidate_flexbox)
        val rowHeight = if (flexbox != null && flexbox.childCount > 0) {
            val maxChildHeight = (0 until flexbox.childCount)
                .maxOfOrNull { flexbox.getChildAt(it).measuredHeight }
                ?.takeIf { it > 0 }
                ?: (40 * density).toInt()
            val verticalMargin = (flexbox.getChildAt(0)?.layoutParams as? MarginLayoutParams)
                ?.let { it.topMargin + it.bottomMargin }
                ?: (6 * density).toInt()
            maxChildHeight + verticalMargin
        } else {
            (44 * density).toInt()
        }

        // 4 rows of chips + header + padding
        return headerHeight + (4 * rowHeight) + (16 * density).toInt()
    }

    private fun calculateCandidatePopupScreenCoordinates(contentView: View): Triple<Int, Int, Int> {
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        val density = resources.displayMetrics.density
        val margin = (2 * density).toInt()

        var keyboardTop = screenHeight
        if (isShown) {
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            if (loc[1] > 0) keyboardTop = loc[1]
        }

        val cursorTop = inputService?.cursorTop ?: 0f
        val cursorBottom = inputService?.cursorBottom ?: 0f

        if ((cursorTop == 0f && cursorBottom == 0f) || cursorTop.isNaN() || cursorBottom.isNaN()) {
            contentView.measure(
                MeasureSpec.makeMeasureSpec(screenWidth, MeasureSpec.EXACTLY),
                MeasureSpec.UNSPECIFIED
            )
            val statusBarHeight = getStatusBarHeight()
            val maxAllowedHeight = max((40 * density).toInt(), keyboardTop - statusBarHeight - margin)
            val finalPopupHeight = min(contentView.measuredHeight, maxAllowedHeight)
            val targetY = max(statusBarHeight, keyboardTop - finalPopupHeight - margin)
            return Triple(0, targetY, finalPopupHeight)
        }

        val caretTop = min(cursorTop, cursorBottom)
        val caretBottom = max(cursorTop, cursorBottom)

        val statusBarHeight = getStatusBarHeight()
        val spaceTop = max(0, caretTop.toInt() - statusBarHeight - margin)
        val spaceBottom = max(0, keyboardTop - caretBottom.toInt() - margin)

        val useTop = spaceTop >= spaceBottom
        val chosenSpace = if (useTop) spaceTop else spaceBottom

        contentView.measure(
            MeasureSpec.makeMeasureSpec(screenWidth, MeasureSpec.EXACTLY),
            MeasureSpec.UNSPECIFIED
        )

        val allowedMaxHeight = if (useTop) {
            min(chosenSpace, calculateTopMaxHeight(contentView))
        } else {
            max((40 * density).toInt(), chosenSpace)
        }

        val finalPopupHeight = min(contentView.measuredHeight, allowedMaxHeight)
        val rawTargetY = if (useTop) {
            caretTop.toInt() - finalPopupHeight - margin
        } else {
            caretBottom.toInt() + margin
        }
        val targetY = rawTargetY.coerceIn(statusBarHeight, max(statusBarHeight, keyboardTop - finalPopupHeight))

        return Triple(0, targetY, finalPopupHeight)
    }

    private fun showPopupAtScreenLocationWithSize(
        popup: PopupWindow?,
        screenX: Int,
        screenY: Int,
        width: Int,
        height: Int
    ) {
        val anchor = rootView ?: this
        if (anchor.windowToken == null || !anchor.isAttachedToWindow) {
            popup?.takeIf { it.isShowing }?.let { runCatching { it.dismiss() } }
            return
        }
        if (popup == null) return

        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val x = screenX - loc[0]
        val y = screenY - loc[1]

        runCatching {
            if (popup.isShowing) {
                popup.update(x, y, width, height)
            } else {
                popup.isClippingEnabled = false
                popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
                popup.update(x, y, width, height)
            }
        }
    }

    fun navigateCandidateFlexbox2D(dRow: Int, dCol: Int) {
        val popup = candidatePopup?.takeIf { it.isShowing } ?: return
        val flexbox = popup.contentView?.findViewById<FlexboxLayout>(R.id.candidate_flexbox)
        if (flexbox == null || flexbox.childCount == 0) return

        val count = flexbox.childCount
        val currentIdx = inputService?.candidateIndex ?: 0

        if (dCol != 0) {
            val nextIdx = currentIdx + if (dCol > 0) 1 else -1
            if (nextIdx in 0 until count) {
                inputService?.candidateIndex = nextIdx
            }
            return
        }

        if (dRow != 0) {
            val currentChip = flexbox.getChildAt(currentIdx) ?: return
            val currX = currentChip.left + currentChip.width / 2
            val currY = currentChip.top + currentChip.height / 2
            val chipHeight = currentChip.height

            val bestIndex = (0 until count)
                .asSequence()
                .filter { it != currentIdx }
                .mapNotNull { i ->
                    val targetChip = flexbox.getChildAt(i) ?: return@mapNotNull null
                    val targetX = targetChip.left + targetChip.width / 2
                    val targetY = targetChip.top + targetChip.height / 2
                    val inDirection = if (dRow > 0) {
                        targetY >= currY + chipHeight * 0.4f
                    } else {
                        targetY <= currY - chipHeight * 0.4f
                    }
                    if (!inDirection) return@mapNotNull null
                    val dy = abs(targetY - currY)
                    val dx = abs(targetX - currX)
                    i to ((dy * dy) + (dx * dx * 2.5))
                }
                .minByOrNull { it.second }
                ?.first

            when {
                bestIndex != null -> inputService?.candidateIndex = bestIndex
                dRow > 0 && currentIdx < count - 1 -> inputService?.candidateIndex = count - 1
                dRow < 0 && currentIdx > 0 -> inputService?.candidateIndex = 0
            }
        }
    }

    fun showCandidateFlexboxPopup(header: String?, items: List<String>?, selectedIdx: Int) {
        val screenWidth = resources.displayMetrics.widthPixels

        val popupView = candidatePopup
            ?.takeIf { it.isShowing }
            ?.contentView
            ?.takeIf { it.findViewById<View>(R.id.candidate_flexbox) != null }
            ?: LayoutInflater.from(context).inflate(R.layout.candidate_floating, null).also { inflated ->
                val existing = candidatePopup
                if (existing != null && existing.isShowing) {
                    existing.contentView = inflated
                } else {
                    candidatePopup = PopupWindow(inflated, screenWidth, LayoutParams.WRAP_CONTENT).apply {
                        isFocusable = false
                        animationStyle = 0
                    }
                }
            }

        popupView.findViewById<TextView>(R.id.candidate_header)?.apply {
            if (!header.isNullOrEmpty()) {
                visibility = VISIBLE
                text = header
            } else {
                visibility = GONE
            }
        }

        val flexbox = popupView.findViewById<FlexboxLayout>(R.id.candidate_flexbox)
        if (flexbox != null && items != null) {
            if (flexbox.childCount == items.size) {
                items.forEachIndexed { i, item ->
                    (flexbox.getChildAt(i) as? TextView)?.apply {
                        text = item
                        isSelected = (i == selectedIdx)
                    }
                }
                scrollToSelectedChip(popupView, flexbox, selectedIdx)
            } else {
                flexbox.removeAllViews()
                val inflater = LayoutInflater.from(context)
                items.forEachIndexed { index, item ->
                    val chip = (inflater.inflate(R.layout.candidate_floating_chip_item, flexbox, false) as TextView).apply {
                        text = item
                        isSelected = (index == selectedIdx)
                        setOnClickListener { inputService?.pickCandidateViewManually(index) }
                    }
                    flexbox.addView(chip)
                }

                flexbox.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        flexbox.viewTreeObserver.removeOnGlobalLayoutListener(this)
                        scrollToSelectedChip(popupView, flexbox, selectedIdx)
                    }
                })
            }
        }

        val (x, y, height) = calculateCandidatePopupScreenCoordinates(popupView)
        showPopupAtScreenLocationWithSize(candidatePopup, x, y, screenWidth, height)
    }

    private fun scrollToSelectedChip(popupView: View, flexbox: FlexboxLayout, selectedIdx: Int) {
        if (selectedIdx !in 0 until flexbox.childCount) return
        val scroll = popupView.findViewById<ScrollView>(R.id.candidate_scroll) ?: return
        val selectedChip = flexbox.getChildAt(selectedIdx) ?: return

        val viewHeight = scroll.height
        if (viewHeight <= 0) {
            scroll.post { scrollToSelectedChip(popupView, flexbox, selectedIdx) }
            return
        }

        val padding = (8 * resources.displayMetrics.density).toInt()
        val chipTop = selectedChip.top + flexbox.top
        val chipBottom = chipTop + selectedChip.height

        when {
            chipTop - padding < scroll.scrollY ->
                scroll.smoothScrollTo(0, max(0, chipTop - padding))
            chipBottom + padding > scroll.scrollY + viewHeight ->
                scroll.smoothScrollTo(0, chipBottom + padding - viewHeight)
        }
    }
}
