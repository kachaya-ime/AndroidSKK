package io.github.kachaya.skk

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 入力ビュー（キーボード UI）を管理するクラスです。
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

    private val keyboardLayout: LinearLayout
    val candidateBarController: CandidateBarController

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

    val isExpanded: Boolean
        get() = candidateBarController.isExpanded
    val candidateButtons: List<Button>
        get() = candidateBarController.candidateButtons

    private var lastEditorInfo: EditorInfo? = null
    private var layoutUpdatedAt: Long = 0
    private var rowCount = 4
    val candidatePopupController: CandidatePopupController = CandidatePopupController(
        context = context,
        anchorProvider = { this },
        inputServiceProvider = { inputService }
    )
    val candidatePopup: PopupWindow?
        get() = candidatePopupController.candidatePopup

    /** 絵文字ピッカーが表示中かどうか。 */
    val isEmojiPickerShowing: Boolean
        get() = currentKeyboardView is EmojiKeyboardView

    constructor(context: Context) : this(
        context as? InputService,
        InputService.getThemedContext(context)
    )

    init {
        val layout = LayoutInflater.from(themedContext).inflate(R.layout.input, this)
        keyboardLayout = layout.findViewById(R.id.keyboard_layout)
        candidateBarController = CandidateBarController(
            context = context,
            candidatesLayout = layout.findViewById(R.id.candidates_layout),
            candidateBarLayout = layout.findViewById(R.id.candidate_bar_layout),
            candidatesView = layout.findViewById(R.id.candidate_view),
            candidateExpandedScroll = layout.findViewById(R.id.candidate_expanded_scroll),
            candidateExpandedFlexbox = layout.findViewById(R.id.candidate_expanded_flexbox),
            btnExpandCandidates = layout.findViewById(R.id.btn_expand_candidates),
            onCandidatePicked = { index ->
                inputService?.pickCandidateViewManually(index)
            },
            onExpansionChanged = {
                updateExpansionState()
            },
            isFloatingCandidateEnabled = { inputService?.isFloatingCandidateEnabled == true },
            keyboardTypeProvider = { keyboardType }
        )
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
        val bar = candidateBarController.candidateBarLayout
        val candidateHeight = if (bar != null && bar.visibility != GONE) {
            bar.height.takeIf { it > 0 } ?: adjustedCandidateHeight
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

        candidateBarController.hapticEnabled = haptic
        candidateBarController.showAnnotation = showAnnotation
        candidateBarController.keepCandidateBarVisible = keepCandidateBarVisible
        candidateBarController.adjustedCandidateHeight = adjustedCandidateHeight
        candidateBarController.adjustedCandidateTextSize = adjustedCandidateTextSize

        candidateBarController.btnExpandCandidates?.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, adjustedCandidateTextSize)
            if (adjustedCandidateHeight > 0) {
                minHeight = adjustedCandidateHeight
            }
        }
        if (adjustedCandidateHeight > 0) {
            candidateBarController.candidateBarLayout?.minimumHeight = adjustedCandidateHeight
        }

        currentKeyboardView?.let { kv ->
            kv.rowHeight = if (kv is EmojiKeyboardView && adjustedCandidateHeight > 0) {
                adjustedCandidateHeight
            } else {
                adjustedButtonHeight
            }
            kv.readPrefs()
        }

        if (candidateBarController.candidateButtons.isEmpty()) {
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
            candidateBarController.candidateBarLayout?.visibility = GONE
            candidateBarController.candidateExpandedScroll?.visibility = GONE
            keyboardLayout.visibility = GONE
            height = 1
        } else {
            background = null
            candidateBarController.candidateExpandedScroll?.visibility = GONE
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

    private fun updateExpansionState() {
        val screenHeight = resources.displayMetrics.heightPixels
        val screenWidth = resources.displayMetrics.widthPixels
        val expectedKeyboardHeight = if ("stroke" == keyboardType) {
            (min(screenWidth, screenHeight) * strokeWidthScale).toInt() / 2
        } else {
            adjustedButtonHeight * rowCount
        }

        if (candidateBarController.isExpanded) {
            keyboardLayout.visibility = GONE
        } else {
            keyboardLayout.visibility = if (PrefKeys.KEYBOARD_TYPE_NONE == keyboardType) GONE else VISIBLE
        }
        candidateBarController.updateExpansionUi(expectedKeyboardHeight)
        requestLayout()
    }

    fun setCandidates(candidates: List<String>?) = candidateBarController.setCandidates(candidates)

    fun setCandidateObjects(candidates: List<Candidate>?) = candidateBarController.setCandidateObjects(candidates)

    fun selectCandidate(index: Int) = candidateBarController.selectCandidate(index)

    fun showCandidatesView() {
        candidateBarController.showCandidatesView()
        updateExpansionState()
    }

    fun hideCandidatesView() {
        candidateBarController.hideCandidatesView()
        updateExpansionState()
    }

    fun hideFloatingCandidates() {
        candidatePopupController.hideFloatingCandidates()
    }

    fun hideFullWidthCandidatePopup() {
        candidatePopupController.hideFullWidthCandidatePopup()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        candidatePopupController.hideFullWidthCandidatePopup()
    }

    fun updateCandidatePopupPosition() {
        candidatePopupController.updateCandidatePopupPosition()
    }

    fun navigateCandidateFlexbox2D(dRow: Int, dCol: Int) {
        candidatePopupController.navigateCandidateFlexbox2D(dRow, dCol)
    }

    fun showCandidateFlexboxPopup(header: String?, items: List<String>?, selectedIdx: Int) {
        candidatePopupController.showCandidateFlexboxPopup(header, items, selectedIdx)
    }
}
