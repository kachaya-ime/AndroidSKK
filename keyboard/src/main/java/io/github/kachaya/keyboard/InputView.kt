package io.github.kachaya.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.preference.PreferenceManager
import kotlin.math.max
import kotlin.math.min

/**
 * ソフトウェアキーボードと候補バーを統合管理する最上位の入力ビューコンテナです。
 *
 * 画面キーボード（QWERTY, Tablet, Niko, Stroke, Emoji, Symbol）の切り替え、
 * 候補バーおよび展開候補リストの制御、高さのスケーリング、修飾キー状態の同期を担当します。
 */
@SuppressLint("ViewConstructor")
open class InputView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    /** IME ホストとの連携リスナー */
    var listener: InputViewListener? = null

    /** 外部からプラグイン可能なレイアウトプロバイダ検索関数 */
    var layoutProviderResolver: (String) -> KeyboardLayoutProvider? = { null }

    /** 外部からプラグイン可能なフローティング／ポップアップ候補ハンドラー */
    var candidatePopupHandler: CandidatePopupHandler? = null

    val keyboardLayout: LinearLayout
    val candidateBarController: CandidateBarController

    var currentKeyboardView: KeyboardView? = null
        protected set

    protected var hapticEnabled = false
    protected var showAnnotation = true
    protected var keepCandidateBarVisible = false

    protected var adjustedButtonHeight = 0
    protected var adjustedCandidateHeight = 0
    protected var adjustedCandidateTextSize = 0f

    var keyboardType: String? = null
        protected set
    protected var activeLayoutProvider: KeyboardLayoutProvider? = null
    protected var strokeAlign = "right"
    protected var strokeWidthScale = 1.0f
    protected var tabletAlign = "right"
    protected var tabletWidthScale = 1.0f

    protected var isShifted = false
    protected var isShiftLocked = false
    protected var isControl = false
    protected var isSymbol = false
    protected var isSymbolLocked = false
    protected var modeText = ""
    protected var modeIconResId = 0

    val isExpanded: Boolean
        get() = candidateBarController.isExpanded
    val candidateButtons: List<View>
        get() = candidateBarController.candidateButtons

    protected var lastEditorInfo: EditorInfo? = null
    protected var layoutUpdatedAt: Long = 0
    protected var rowCount = 4

    /** 絵文字ピッカーが表示中かどうか。 */
    val isEmojiPickerShowing: Boolean
        get() = currentKeyboardView is EmojiKeyboardView

    init {
        orientation = VERTICAL
        val themedContext = KeyboardThemeManager.getThemedContext(context)
        val layout = LayoutInflater.from(themedContext).inflate(R.layout.kb_layout_input_view, this)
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
                listener?.onCandidatePicked(index)
            },
            onExpansionChanged = {
                updateExpansionState()
            },
            isFloatingCandidateEnabled = { listener?.isFloatingCandidateEnabled() == true },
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
        if ("none" == keyboardType) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(1, MeasureSpec.EXACTLY))
            return
        }
        val screenHeight = resources.displayMetrics.heightPixels
        val screenWidth = resources.displayMetrics.widthPixels
        val expectedKeyboardHeight = when (keyboardType) {
            "stroke" -> (min(screenWidth, screenHeight) * strokeWidthScale).toInt() / 2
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

    /**
     * 共有設定（SharedPreferences）から最新の設定を読み込み、内部状態を更新します。
     */
    open fun readPrefs() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)

        val haptic = prefs.getBoolean("haptic_feedback", true)
        showAnnotation = prefs.getBoolean("show_annotation", true)
        keepCandidateBarVisible = prefs.getBoolean("keep_candidate_bar_visible", false)

        val config = context.resources.configuration
        val hasHardwareKeyboard = config.keyboard != Configuration.KEYBOARD_NOKEYS &&
                config.keyboard != Configuration.KEYBOARD_UNDEFINED &&
                config.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES

        val isPhysical = listener?.hasHardwareKeyboardConnected() ?: hasHardwareKeyboard
        val showSymbolBar = prefs.getBoolean("physical_keyboard_show_symbol_bar", true)
        val type = if (isPhysical) {
            if (showSymbolBar) "symbols" else "none"
        } else {
            val prefType = prefs.getString("keyboard_type", "qwerty") ?: "qwerty"
            val normalizedType = if (prefType == "graffiti") "stroke" else prefType
            if ("symbols" == normalizedType && !showSymbolBar) {
                "none"
            } else {
                normalizedType
            }
        }

        val prevStrokeAlign = strokeAlign
        val prevTabletAlign = tabletAlign
        val prevStrokeWidthScale = strokeWidthScale
        val prevTabletWidthScale = tabletWidthScale

        val newStrokeWidthScale = prefs.getString("stroke_width_scale", "1.0")?.toFloatOrNull() ?: 1.0f
        val newTabletWidthScale = prefs.getString("tablet_width_scale", "1.0")?.toFloatOrNull() ?: 1.0f
        val heightScale = (prefs.getString("keyboard_height_scale_$type", null)
            ?: prefs.getString("keyboard_height_scale", "1.0"))?.toFloatOrNull() ?: 1.0f
        val candidateHeightScale = prefs.getString("candidate_height_scale", "1.0")?.toFloatOrNull() ?: 1.0f
        val candidateFontSizeSp = prefs.getString("candidate_font_size", "24")?.toFloatOrNull() ?: 24.0f
        val updatedAt = prefs.getLong(KeyboardLayoutManager.PREF_LAYOUT_UPDATED, 0)

        val newStrokeAlign = prefs.getString("stroke_align", "right") ?: "right"
        val newTabletAlign = prefs.getString("tablet_align", "right") ?: "right"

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
        val defaultButtonHeight = (resources.getDimension(R.dimen.kb_button_height) * heightScale).toInt()

        rowCount = when (type) {
            "stroke", "none" -> 0
            "symbols", "symbol" -> 1
            "emoji" -> 5
            "niko" -> 4
            else -> {
                val layoutName = if ("tablet" == type) "tablet" else "qwerty"
                val layout = KeyboardLayoutManager.loadUnifiedLayout(context, layoutName)
                max(1, layout?.size ?: 5)
            }
        }

        val minButtonHeight = if (type == "stroke" || type == "none") {
            0
        } else {
            (32 * density).toInt()
        }

        val availableHeight = max(0, screenHeight - paddingBottom)
        val totalRows = when (type) {
            "stroke" -> 5
            "none" -> 1
            else -> rowCount + 1
        }
        val maxAllowedHeight = (availableHeight / 2) / totalRows
        val newAdjustedButtonHeight = defaultButtonHeight.coerceIn(minButtonHeight, max(minButtonHeight, maxAllowedHeight))

        val newAdjustedCandidateTextSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            candidateFontSizeSp,
            resources.displayMetrics
        )
        val newAdjustedCandidateHeight = (resources.getDimension(R.dimen.kb_candidate_height) *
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
     * 指定されたレイアウト名に対応するプロバイダを解決します。
     */
    protected open fun resolveLayoutProvider(targetType: String): KeyboardLayoutProvider {
        layoutProviderResolver(targetType)?.let { return it }

        return when (targetType.lowercase()) {
            "niko" -> KeyboardLayoutNiko
            "symbol", "symbols" -> object : KeyboardLayoutProvider {
                override val layoutId: String = "symbol"
                override val displayName: String = "記号バー"
                override val rowCount: Int = 1
                override fun createContainer(context: Context, rowHeight: Int, onAction: (KeyAction) -> Unit): View {
                    return SymbolKeyboardView(context).apply { this.rowHeight = rowHeight }
                }
            }
            "emoji" -> object : KeyboardLayoutProvider {
                override val layoutId: String = "emoji"
                override val displayName: String = "絵文字"
                override val rowCount: Int = 5
                override fun createContainer(context: Context, rowHeight: Int, onAction: (KeyAction) -> Unit): View {
                    return EmojiKeyboardView(context).apply { this.rowHeight = rowHeight }
                }
            }
            "tablet" -> object : KeyboardLayoutProvider {
                override val layoutId: String = "tablet"
                override val displayName: String = "Tablet"
                override val rowCount: Int = 5
                override fun createContainer(context: Context, rowHeight: Int, onAction: (KeyAction) -> Unit): View {
                    return BaseLayoutKeyboardView.Tablet(context).apply { this.rowHeight = rowHeight }
                }
            }
            "none" -> object : KeyboardLayoutProvider {
                override val layoutId: String = "none"
                override val displayName: String = "なし"
                override val rowCount: Int = 0
                override fun createContainer(context: Context, rowHeight: Int, onAction: (KeyAction) -> Unit): View = View(context)
            }
            else -> object : KeyboardLayoutProvider {
                override val layoutId: String = "qwerty"
                override val displayName: String = "QWERTY"
                override val rowCount: Int = 5
                override fun createContainer(context: Context, rowHeight: Int, onAction: (KeyAction) -> Unit): View {
                    return BaseLayoutKeyboardView.Qwerty(context).apply { this.rowHeight = rowHeight }
                }
            }
        }
    }

    /**
     * 入力ビューが表示される際の再初期化処理を行います。
     */
    open fun doStartInputView(editorInfo: EditorInfo, restarting: Boolean) {
        lastEditorInfo = editorInfo

        keyboardLayout.removeAllViews()
        currentKeyboardView = null

        var height = LayoutParams.WRAP_CONTENT

        val targetType = keyboardType ?: "qwerty"
        if ("none" == targetType) {
            setBackgroundColor(Color.TRANSPARENT)
            candidateBarController.candidateBarLayout?.visibility = GONE
            candidateBarController.candidateExpandedScroll?.visibility = GONE
            keyboardLayout.visibility = GONE
            height = 1
        } else {
            background = null
            candidateBarController.candidateExpandedScroll?.visibility = GONE
            keyboardLayout.visibility = VISIBLE

            val provider = resolveLayoutProvider(targetType)
            activeLayoutProvider = provider

            val calculatedRowHeight = when (targetType) {
                "emoji" -> adjustedCandidateHeight.takeIf { it > 0 } ?: adjustedButtonHeight
                else -> adjustedButtonHeight
            }

            height = when (targetType) {
                "stroke" -> {
                    val baseSize = min(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
                    (baseSize * strokeWidthScale).toInt() / 2
                }
                "emoji" -> adjustedButtonHeight * 5
                "symbol", "symbols" -> adjustedButtonHeight
                else -> LayoutParams.WRAP_CONTENT
            }

            val view = provider.createContainer(context, calculatedRowHeight) { action ->
                listener?.onKeyAction(action)
            }

            if (view is KeyboardView) {
                view.onKeyAction = ::onClickKey
                currentKeyboardView = view
            }
        }

        currentKeyboardView?.let { kv ->
            val lp = LayoutParams(LayoutParams.MATCH_PARENT, height)
            val isStroke = targetType == "stroke"
            if (isStroke) {
                val baseSize = min(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
                val targetWidth = (baseSize * strokeWidthScale).toInt()
                lp.width = targetWidth
                lp.height = targetWidth / 2
                lp.gravity = if ("left" == strokeAlign) Gravity.START else Gravity.END
            } else if (targetType == "tablet" || kv is BaseLayoutKeyboardView.Tablet) {
                val targetWidth = (resources.displayMetrics.widthPixels * tabletWidthScale).toInt()
                lp.width = if (tabletWidthScale >= 1.0f) LayoutParams.MATCH_PARENT else targetWidth
                lp.gravity = if ("left" == tabletAlign) Gravity.START else Gravity.END
            }
            keyboardLayout.addView(kv, lp)
        }
        updateKeys()
        if (!restarting) {
            hideCandidatesView()
        } else {
            listener?.requestUIUpdate()
        }
    }

    /**
     * 絵文字ピッカーを表示します。
     */
    fun showEmojiPicker() {
        keyboardLayout.removeAllViews()
        val ev = EmojiKeyboardView(context).apply {
            onKeyAction = ::onClickKey
            onClose = ::hideEmojiPicker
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
        val state = KeyboardState(
            shifted = isShifted,
            shiftLocked = isShiftLocked,
            control = isControl,
            symbol = isSymbol,
            symbolLocked = isSymbolLocked,
            modeText = this.modeText,
            modeIconResId = this.modeIconResId
        )
        currentKeyboardView?.updateState(state)
        activeLayoutProvider?.updateState(state)
    }

    protected open fun resetModifiers() {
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

    protected open fun onClickKey(config: KeyConfig) {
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
                    val action = if (isControl) KeyAction.CtrlShortcut(KeyEvent.KEYCODE_TAB)
                    else KeyAction.Tab(isShifted)
                    listener?.onKeyAction(action)
                    resetModifiers()
                }

                KeyConfig.CODE_ESC -> {
                    listener?.onKeyAction(KeyAction.Escape)
                    resetModifiers()
                }

                KeyConfig.CODE_LEFT -> {
                    listener?.onKeyAction(KeyAction.MoveLeft(isShifted))
                    resetModifiers()
                }

                KeyConfig.CODE_RIGHT -> {
                    listener?.onKeyAction(KeyAction.MoveRight(isShifted))
                    resetModifiers()
                }

                KeyConfig.CODE_UP -> {
                    listener?.onKeyAction(KeyAction.MoveUp(isShifted))
                    resetModifiers()
                }

                KeyConfig.CODE_DOWN -> {
                    listener?.onKeyAction(KeyAction.MoveDown(isShifted))
                    resetModifiers()
                }

                KeyConfig.CODE_BACKSPACE -> {
                    val action = if (isControl) KeyAction.CtrlShortcut(KeyEvent.KEYCODE_DEL)
                    else KeyAction.Backspace
                    listener?.onKeyAction(action)
                    resetModifiers()
                }

                KeyConfig.CODE_ENTER -> {
                    val action = if (isControl) KeyAction.CtrlShortcut(KeyEvent.KEYCODE_ENTER)
                    else KeyAction.Commit(false)
                    listener?.onKeyAction(action)
                    resetModifiers()
                }

                KeyConfig.CODE_SPACE -> {
                    val action = if (isControl) KeyAction.CtrlShortcut(KeyEvent.KEYCODE_SPACE)
                    else KeyAction.SpaceOrConvert
                    listener?.onKeyAction(action)
                    resetModifiers()
                }
            }
        } else {
            val key = config.label
            if (key.isEmpty()) return
            when {
                currentKeyboardView is EmojiKeyboardView -> {
                    listener?.onKeyAction(KeyAction.DirectCommit(key))
                    resetModifiers()
                }

                key.length == 1 -> {
                    if (isControl) {
                        val keyCode = getKeyCode(key[0])
                        if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
                            listener?.onKeyAction(KeyAction.CtrlShortcut(keyCode))
                        }
                        isControl = false
                        isShifted = isShiftLocked
                        updateKeys()
                    } else {
                        listener?.onKeyAction(KeyAction.InputChar(key, isShifted))
                        resetModifiers()
                    }
                }

                else -> {
                    listener?.onKeyAction(KeyAction.DirectCommit(key))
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

    protected open fun updateExpansionState() {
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
            keyboardLayout.visibility = if ("none" == keyboardType) GONE else VISIBLE
        }
        candidateBarController.updateExpansionUi(expectedKeyboardHeight)
        requestLayout()
    }

    fun setCandidates(candidates: List<String>?) = candidateBarController.setCandidates(candidates)

    fun setCandidateItems(candidates: List<CandidateItem>?) = candidateBarController.setCandidateItems(candidates)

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
        candidatePopupHandler?.hideFloatingCandidates()
    }

    fun hideFullWidthCandidatePopup() {
        candidatePopupHandler?.hideFullWidthCandidatePopup()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        candidatePopupHandler?.hideFullWidthCandidatePopup()
    }

    fun updateCandidatePopupPosition() {
        candidatePopupHandler?.updateCandidatePopupPosition()
    }

    fun navigateCandidateFlexbox2D(dRow: Int, dCol: Int) {
        candidatePopupHandler?.navigateCandidateFlexbox2D(dRow, dCol)
    }

    fun showCandidateFlexboxPopup(header: String?, items: List<String>?, selectedIdx: Int) {
        candidatePopupHandler?.showCandidateFlexboxPopup(header, items, selectedIdx)
    }

    /**
     * 候補バーの展開/折りたたみをトグルします。
     */
    fun toggleCandidateExpand() {
        candidateBarController.toggleExpanded()
    }

    /**
     * 記号パレット表示をトグルします。
     */
    fun toggleSymbolPalette() {
        isSymbol = !isSymbol
        isSymbolLocked = false
        updateKeys()
    }
}
