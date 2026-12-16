package io.github.kachaya.skk

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.ViewFlipper
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.preference.PreferenceManager
import io.github.kachaya.skk.engine.Candidate
import io.github.kachaya.skk.engine.Dictionary
import io.github.kachaya.skk.engine.SKKEngine
import io.github.kachaya.skk.engine.SKKIcon
import io.github.kachaya.skk.engine.SKKModeFullHiragana
import io.github.kachaya.skk.keyboard.PhysicalKeyBinding
import io.github.kachaya.skk.pref.PrefKeys
import kotlin.math.max
import kotlin.math.min

/**
 * SKK 入力メソッドのメインサービス実装です。
 *
 * Android の [InputMethodService] を継承し、システムからの入力イベント処理、
 * エディタの状態監視、変換エンジンの制御、および UI の表示管理を統括します。
 * [SharedPreferences.OnSharedPreferenceChangeListener] を実装し、設定変更をリアルタイムに反映します。
 */
class InputService : InputMethodService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private val hideHandler = Handler(Looper.getMainLooper())
    private val forwardedCtrlKeys = mutableSetOf<Int>()

    private var engine: SKKEngine? = null
    private var dictionary: Dictionary? = null
    private var inputView: InputView? = null
    private var prefs: SharedPreferences? = null

    // 設定項目
    private var autoAsciiMode = false
    private var sandS = false
    private var keyToggleEnJp: PhysicalKeyBinding? = null
    private var keyJapaneseMode: PhysicalKeyBinding? = null
    private var keyEnglishMode: PhysicalKeyBinding? = null
    private var tooltipDuration = 1000
    private var tooltipPosition = "top"
    private var startupMode = "japanese"

    private var isInputTypeNull = false
    private var showStatusBarIcon = true
    private var isEnterUsed = false
    private var spacePressed = false
    private var sandSUsed = false
    private var hasComposingText = false

    private var cursorHorizontal = 0f

    /** スクリーン座標系でのキャレットの上端 Y 座標。 */
    var cursorTop = 0f
        private set

    /** スクリーン座標系でのキャレットの下端 Y 座標。 */
    var cursorBottom = 0f
        private set

    /** カーソルが画面上で不可視状態かどうか。 */
    var isCursorInvisible = false
        private set

    private var needsTooltipUpdate = false
    private var isRegistering = false
    private var tooltipPopup: PopupWindow? = null
    private var helpPopup: PopupWindow? = null

    private val hideRunnable = Runnable {
        if (!isRegistering) {
            tooltipPopup?.let { runCatching { it.dismiss() } }
        }
    }

    private val showTooltipRunnable = Runnable { requestUIUpdate() }

    /** 現在選択中の候補インデックス。 */
    var candidateIndex: Int
        get() = engine?.candidateIndex ?: 0
        set(value) {
            engine?.candidateIndex = value
        }

    /** 現在のキーボードタイプに応じたフローティング候補表示が有効かどうか。 */
    val isFloatingCandidateEnabled: Boolean
        get() {
            val sp = PreferenceManager.getDefaultSharedPreferences(this)
            val isPhysical = hasHardwareKeyboardConnected()
            val type = sp.getString(PrefKeys.KEYBOARD_TYPE, PrefKeys.KEYBOARD_TYPE_QWERTY)
                ?: PrefKeys.KEYBOARD_TYPE_QWERTY
            val key = "floating_candidate_${if (isPhysical) "physical_" else ""}$type"

            val defaultVal = isPhysical ||
                type == PrefKeys.KEYBOARD_TYPE_STROKE ||
                type == PrefKeys.KEYBOARD_TYPE_SYMBOLS ||
                type == PrefKeys.KEYBOARD_TYPE_NONE

            return sp.getBoolean(key, defaultVal)
        }

    private val isInputDisabled: Boolean
        get() = isInputTypeNull || currentInputConnection == null

    private fun logI(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.i(javaClass.simpleName, msg)
        }
    }

    private fun logW(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.w(javaClass.simpleName, msg)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        engine?.let {
            it.updateColors()
            requestUIUpdate()
        }
        inputView = null
        setInputView(onCreateInputView())
        tooltipPopup?.takeIf { it.isShowing }?.let { popup ->
            runCatching { popup.dismiss() }
            tooltipPopup = null
        }
    }

    override fun onCreate() {
        logI("onCreate()")
        super.onCreate()

        setupDefaultPreferences(this)

        prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val dict = Dictionary(this)
        dictionary = dict
        engine = SKKEngine(this, dict)

        readPrefs()
        prefs?.registerOnSharedPreferenceChangeListener(this)
    }

    override fun onInitializeInterface() {
        logI("onInitializeInterface()")
        super.onInitializeInterface()
    }

    override fun onCreateInputView(): View {
        logI("onCreateInputView()")
        val view = inputView ?: InputView(this, getThemedContext(this)).also { inputView = it }
        (view.parent as? ViewGroup)?.removeView(view)
        return view
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        logI("onStartInput: Cursor Start=${attribute.initialSelStart}, Cursor End=${attribute.initialSelEnd}")
        logI("onStartInput: restarting=$restarting")
        super.onStartInput(attribute, restarting)

        readPrefs()

        resetCursorState()
        needsTooltipUpdate = false

        currentInputConnection?.requestCursorUpdates(
            InputConnection.CURSOR_UPDATE_IMMEDIATE or InputConnection.CURSOR_UPDATE_MONITOR
        ) ?: logW("InputConnection is null")

        if (sandS) {
            spacePressed = false
            sandSUsed = false
        }

        isInputTypeNull = (attribute.inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_NULL

        if (!restarting) {
            hasComposingText = false
            engine?.resetOnStartInput()

            when (attribute.inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_NUMBER,
                InputType.TYPE_CLASS_DATETIME,
                InputType.TYPE_CLASS_PHONE -> engine?.toASCIIMode()
                InputType.TYPE_CLASS_TEXT -> {
                    when (attribute.inputType and InputType.TYPE_MASK_VARIATION) {
                        InputType.TYPE_TEXT_VARIATION_PASSWORD,
                        InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                        InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                        InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                        InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                        InputType.TYPE_TEXT_VARIATION_FILTER -> engine?.toASCIIMode()
                        InputType.TYPE_TEXT_VARIATION_URI -> applyInitialMode(forceAscii = autoAsciiMode)
                        else -> applyInitialMode(forceAscii = false)
                    }
                }
                InputType.TYPE_NULL -> Unit
                else -> applyInitialMode(forceAscii = false)
            }
        } else {
            logI("onStartInput: restarting session, preserving state.")
        }

        updateStatusIcon()
        updateInputViewShown()
        if (!isInputTypeNull) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                requestShowSelf(0)
            } else {
                @Suppress("DEPRECATION")
                showWindow(true)
            }
        } else {
            requestHideSelf(0)
        }
    }

    private fun applyInitialMode(forceAscii: Boolean) {
        if (forceAscii || "english" == startupMode) {
            engine?.toASCIIMode()
        } else {
            engine?.changeMode(SKKModeFullHiragana, false)
        }
    }

    override fun onStartInputView(editorInfo: EditorInfo, restarting: Boolean) {
        logI("onStartInputView: restarting=$restarting")
        super.onStartInputView(editorInfo, restarting)
        inputView?.let { view ->
            view.readPrefs()
            view.doStartInputView(editorInfo, restarting)
            if (restarting) {
                requestUIUpdate()
            }
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        logI("onFinishInputView: finishingInput=$finishingInput")
        dismissStatusUI()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        logI("onFinishInput()")
        super.onFinishInput()
        dismissStatusUI()
        hideCandidatesView()
        requestHideSelf(0)
    }

    override fun onWindowHidden() {
        logI("onWindowHidden()")
        super.onWindowHidden()
        dismissStatusUI()
    }

    override fun onWindowShown() {
        logI("onWindowShown()")
        super.onWindowShown()
        readPrefs()

        currentInputConnection?.requestCursorUpdates(
            InputConnection.CURSOR_UPDATE_IMMEDIATE or InputConnection.CURSOR_UPDATE_MONITOR
        )

        hideHandler.postDelayed(showTooltipRunnable, 1000)
    }

    override fun onDestroy() {
        logI("onDestroy()")
        prefs?.unregisterOnSharedPreferenceChangeListener(this)
        dictionary?.close()
        super.onDestroy()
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
    }

    override fun onUpdateCursorAnchorInfo(cursorAnchorInfo: CursorAnchorInfo?) {
        super.onUpdateCursorAnchorInfo(cursorAnchorInfo)
        if (cursorAnchorInfo == null) return

        val flags = cursorAnchorInfo.insertionMarkerFlags
        val wasInvisible = isCursorInvisible
        isCursorInvisible = (flags and CursorAnchorInfo.FLAG_HAS_INVISIBLE_REGION) != 0 &&
            (flags and CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION) == 0

        var horizontal = cursorAnchorInfo.insertionMarkerHorizontal
        var top = cursorAnchorInfo.insertionMarkerTop
        var bottom = cursorAnchorInfo.insertionMarkerBottom

        if (horizontal.isNaN() || top.isNaN() || bottom.isNaN()) {
            val charIndex = cursorAnchorInfo.composingTextStart.takeIf { it >= 0 }
                ?: cursorAnchorInfo.selectionStart
            if (charIndex >= 0) {
                cursorAnchorInfo.getCharacterBounds(charIndex)?.let { bounds ->
                    horizontal = bounds.left
                    top = bounds.top
                    bottom = bounds.bottom
                }
            }
        }

        val matrix = cursorAnchorInfo.matrix
        if (matrix != null && !horizontal.isNaN() && !top.isNaN() && !bottom.isNaN()) {
            val points = floatArrayOf(horizontal, top, horizontal, bottom)
            matrix.mapPoints(points)
            if (!points[0].isNaN() && !points[1].isNaN() && !points[3].isNaN()) {
                cursorHorizontal = points[0]
                cursorTop = points[1]
                cursorBottom = points[3]
            }
        }

        if (wasInvisible != isCursorInvisible) {
            updateStatusIcon()
        }

        updateTooltipPosition()
        inputView?.updateCandidatePopupPosition()
        performTooltipUpdate()
    }

    private fun resetCursorState() {
        cursorHorizontal = 0f
        cursorTop = 0f
        cursorBottom = 0f
        isCursorInvisible = false
    }

    private fun updateTooltipPosition() {
        val popup = tooltipPopup?.takeIf { it.isShowing } ?: return
        if (isCursorInvisible) {
            runCatching { popup.dismiss() }
            return
        }

        val (x, y) = calculateTooltipScreenCoordinates(popup.contentView)
        showPopupAtScreenLocation(popup, x, y)
    }

    private fun setTooltipViewText(popupContentView: View?, text: String) {
        if (popupContentView == null) return
        val tv = popupContentView.findViewById<TextView>(R.id.tooltip_text)
        when {
            tv != null -> tv.text = text
            popupContentView is TextView -> popupContentView.text = text
        }
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun getStatusBarHeight(): Int {
        inputView?.let { view ->
            ViewCompat.getRootWindowInsets(view)
                ?.getInsets(WindowInsetsCompat.Type.statusBars())
                ?.top
                ?.takeIf { it > 0 }
                ?.let { return it }
        }
        val resourceId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resourceId > 0) resources.getDimensionPixelSize(resourceId) else 0
    }

    private fun calculateTooltipScreenCoordinates(contentView: View): Pair<Int, Int> {
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        contentView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val density = resources.displayMetrics.density
        val popupWidth = contentView.measuredWidth
        val popupHeight = contentView.measuredHeight
        val margin = (2 * density).toInt()

        var keyboardTop = screenHeight
        inputView?.takeIf { it.isShown }?.let { view ->
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            if (loc[1] > 0) keyboardTop = loc[1]
        }

        if ((cursorTop == 0f && cursorBottom == 0f) || cursorTop.isNaN() || cursorBottom.isNaN()) {
            val statusBarHeight = getStatusBarHeight()
            val targetX = max(0, (screenWidth - popupWidth) / 2)
            val targetY = max(statusBarHeight, keyboardTop - popupHeight - margin)
            return targetX to targetY
        }

        val targetX = (cursorHorizontal.toInt() - (popupWidth / 2))
            .coerceIn(0, max(0, screenWidth - popupWidth))

        val caretTop = min(cursorTop, cursorBottom)
        val caretBottom = max(cursorTop, cursorBottom)
        val topY = caretTop.toInt() - popupHeight - margin
        val bottomY = caretBottom.toInt() + margin

        val rawTargetY = if ("top" == tooltipPosition) {
            if (topY < 0 && (bottomY + popupHeight) <= keyboardTop) bottomY else topY
        } else {
            if ((bottomY + popupHeight) > keyboardTop && topY >= 0) topY else bottomY
        }

        val statusBarHeight = getStatusBarHeight()
        val maxAllowedY = max(statusBarHeight, keyboardTop - popupHeight)
        val targetY = rawTargetY.coerceIn(statusBarHeight, maxAllowedY)

        return targetX to targetY
    }

    private fun getAnchorView(): View? {
        inputView?.takeIf { it.windowToken != null && it.isAttachedToWindow }?.let {
            return it.rootView
        }
        return runCatching {
            window?.window?.decorView?.takeIf { it.windowToken != null && it.isAttachedToWindow }
        }.getOrNull()
    }

    private fun showPopupAtScreenLocation(popup: PopupWindow?, screenX: Int, screenY: Int) {
        val anchor = getAnchorView()
        if (anchor == null || anchor.windowToken == null || !anchor.isAttachedToWindow) {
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
                popup.update(x, y, -1, -1)
            } else {
                popup.isClippingEnabled = false
                popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
            }
        }.onFailure { e ->
            logI("Failed to show/update popup: ${e.message}")
        }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        logI("onSharedPreferenceChanged: key=$key")
        if ("keyboard_theme" == key) {
            inputView = null
            setInputView(onCreateInputView())
        }
        if ("keyboard_type" == key || "physical_keyboard_show_symbol_bar" == key) {
            updateInputViewShown()
        }
        readPrefs()
    }

    private fun readPrefs() {
        val sp = prefs ?: PreferenceManager.getDefaultSharedPreferences(this)
        sandS = sp.getBoolean(PrefKeys.S_AND_S, false)
        keyToggleEnJp = PhysicalKeyBinding.load(sp, PhysicalKeyBinding.KEY_TOGGLE_EN_JP)
        keyJapaneseMode = PhysicalKeyBinding.load(sp, PhysicalKeyBinding.KEY_JAPANESE_MODE)
        keyEnglishMode = PhysicalKeyBinding.load(sp, PhysicalKeyBinding.KEY_ENGLISH_MODE)
        tooltipDuration = sp.getInt(PrefKeys.TOOLTIP_DURATION_SEC, 1) * 1000
        tooltipPosition = sp.getString(PrefKeys.TOOLTIP_POSITION, "top") ?: "top"
        autoAsciiMode = sp.getBoolean(PrefKeys.AUTO_ASCII_MODE, false)
        startupMode = sp.getString(PrefKeys.STARTUP_MODE, "japanese") ?: "japanese"
        showStatusBarIcon = sp.getBoolean(PrefKeys.SHOW_STATUS_BAR_ICON, true)

        updateStatusIcon()

        dictionary?.apply {
            reloadUserDictionary()
            reloadImportedDictionary()
        }
        engine?.readPrefs()
        inputView?.readPrefs()
    }

    @SuppressLint("MissingSuperCall")
    override fun onEvaluateInputViewShown(): Boolean = !isInputTypeNull

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        logI("onShowInputRequested: flags=$flags, configChange=$configChange")
        return !isInputTypeNull
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (isInputDisabled || engine?.ignoresKeyEvent() == true) {
            return super.onKeyUp(keyCode, event)
        }

        when (keyCode) {
            KeyEvent.KEYCODE_SPACE -> {
                if (event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_ON) != 0) {
                    return super.onKeyUp(keyCode, event)
                }
                if (sandS) {
                    spacePressed = false
                    if (!sandSUsed) {
                        processKey(' '.code)
                    }
                    sandSUsed = false
                    return true
                }
            }
            KeyEvent.KEYCODE_ENTER -> {
                if (isEnterUsed) {
                    isEnterUsed = false
                    return true
                }
            }
        }

        if (event.isCtrlPressed && forwardedCtrlKeys.remove(keyCode)) {
            currentInputConnection?.let { ic ->
                ic.sendKeyEvent(event)
                return true
            }
        }

        return super.onKeyUp(keyCode, event)
    }

    override fun onKeyMultiple(keyCode: Int, count: Int, event: KeyEvent): Boolean {
        logI("onKeyMultiple: keyCode=$keyCode (${PhysicalKeyBinding.getSingleKeyLabel(keyCode)}), count=$count")
        return super.onKeyMultiple(keyCode, count, event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        logI("onKeyDown: keyCode=$keyCode (${PhysicalKeyBinding.getSingleKeyLabel(keyCode)}), event=$event")
        if (isInputDisabled) {
            return super.onKeyDown(keyCode, event)
        }

        // 絵文字ピッカー呼び出し判定 (PROG_RED キー)
        if (keyCode == KeyEvent.KEYCODE_PROG_RED) {
            logI("Emoji key matched: keyCode=$keyCode (${PhysicalKeyBinding.getSingleKeyLabel(keyCode)})")
            toggleEmojiPicker()
            return true
        }

        val currentEngine = engine

        if (keyCode == KeyEvent.KEYCODE_LANGUAGE_SWITCH || keyToggleEnJp?.matches(event) == true) {
            logI("Toggle En/Jp key matched: keyCode=$keyCode")
            if (currentEngine != null) {
                currentEngine.toggleEnglishJapanese()
                if (sandS) sandSUsed = true
                return true
            }
        }

        if (keyEnglishMode?.matches(event) == true) {
            logI("keyEnglishMode matched: keyCode=$keyCode")
            if (currentEngine != null) {
                currentEngine.toASCIIMode()
                return true
            }
        }

        if (keyJapaneseMode?.matches(event) == true) {
            logI("keyJapaneseMode matched: keyCode=$keyCode")
            if (currentEngine != null) {
                currentEngine.handleKanaKey()
                return true
            }
        }

        if (event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_ON) != 0) {
            if (currentEngine?.processShortcutKey(keyCode) == true) {
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_DEL) {
                if (currentEngine?.handleBackspace() != true) {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_SPACE) {
                return super.onKeyDown(keyCode, event)
            }
            currentInputConnection?.let { ic ->
                forwardedCtrlKeys.add(keyCode)
                ic.sendKeyEvent(event)
                return true
            }
        }

        if (!event.isCtrlPressed && ((event.metaState and KeyEvent.META_SHIFT_ON) != 0 || event.isShiftPressed)) {
            if (keyCode in SHIFT_SHORTCUT_KEYS && currentEngine?.processShortcutKey(keyCode, true) == true) {
                return true
            }
        }

        if (keyCode == KeyEvent.KEYCODE_TAB) {
            val isShifted = if (sandS) {
                if (spacePressed) {
                    sandSUsed = true
                    true
                } else {
                    false
                }
            } else {
                (event.metaState and KeyEvent.META_SHIFT_ON) != 0
            }
            if (currentEngine?.processTab(isShifted) == true) {
                return true
            }
        }

        if (currentEngine?.ignoresKeyEvent() == true) {
            return super.onKeyDown(keyCode, event)
        }

        when (keyCode) {
            KeyEvent.KEYCODE_ESCAPE -> if (currentEngine?.handleCancel() == true) return true
            KeyEvent.KEYCODE_BACK -> if (currentEngine?.handleBackKey() == true) return true
            KeyEvent.KEYCODE_DEL -> if (currentEngine?.handleBackspace() == true) return true
            KeyEvent.KEYCODE_ENTER -> {
                if (currentEngine?.handleEnter() == true) {
                    isEnterUsed = true
                    return true
                }
            }
            KeyEvent.KEYCODE_SPACE -> {
                if (sandS) {
                    spacePressed = true
                } else {
                    processKey(' '.code)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (currentEngine?.handleDpad(keyCode) == true) return true
            else -> if (translateKeyDown(event)) return true
        }

        return super.onKeyDown(keyCode, event)
    }

    private fun translateKeyDown(event: KeyEvent): Boolean {
        var meta = event.metaState
        if (sandS && spacePressed) {
            meta = meta or KeyEvent.META_SHIFT_ON
            sandSUsed = true
        }
        val c = event.getUnicodeChar(meta)
        if (c == 0 || currentInputConnection == null) {
            return false
        }

        if (!Character.isLetter(c) && !Character.isDigit(c) && c.toChar() !in ENGINE_SYMBOL_CHARS) {
            engine?.let { eng ->
                if (eng.hasComposing()) {
                    eng.converter.flush()
                }
            }
            commitText(c.toChar().toString(), 1)
            return true
        }

        processKey(c)
        return true
    }

    internal fun processKey(code: Int) {
        if (!isInputDisabled) {
            engine?.processKey(code)
        }
    }

    internal fun handleBackspace() {
        if (isInputDisabled) return
        if (engine?.handleBackspace() != true) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
    }

    internal fun handleEnter() {
        if (isInputDisabled) return
        if (engine?.handleEnter() != true) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    internal fun handleCtrlKey(keyCode: Int) {
        if (isInputDisabled) return
        if (keyCode == KeyEvent.KEYCODE_SPACE) {
            engine?.let {
                it.toggleEnglishJapanese()
                return
            }
        }
        if (engine?.processShortcutKey(keyCode) == false) {
            currentInputConnection?.let { ic ->
                val now = SystemClock.uptimeMillis()
                val ctrlMeta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
                ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, ctrlMeta))
                ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, ctrlMeta))
            }
        }
    }

    internal fun handleTab(isShifted: Boolean) {
        if (isInputDisabled) return
        if (engine?.processTab(isShifted) != true) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB)
        }
    }

    internal fun handleEscape() {
        if (isInputDisabled) return
        if (engine?.handleCancel() != true) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ESCAPE)
        }
    }

    internal fun handleDpad(keyCode: Int) {
        if (isInputDisabled) return
        if (engine?.handleDpad(keyCode) != true) {
            sendDownUpKeyEvents(keyCode)
        }
    }

    fun hasHardwareKeyboardConnected(): Boolean {
        val config = resources.configuration
        if (config.keyboard != Configuration.KEYBOARD_NOKEYS &&
            config.keyboard != Configuration.KEYBOARD_UNDEFINED &&
            config.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES
        ) {
            return true
        }

        return InputDevice.getDeviceIds().any { id ->
            val device = InputDevice.getDevice(id)
            device != null &&
                !device.isVirtual &&
                (device.sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD &&
                device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
        }
    }

    fun setCandidates(list: List<String>?) {
        inputView?.let { view ->
            if (list != null && !isFloatingCandidateEnabled) {
                view.setCandidates(list)
                view.showCandidatesView()
            } else {
                view.hideCandidatesView()
            }
        }
    }

    fun openEmojiPicker() {
        logI("openEmojiPicker called")
        setCandidatesViewShown(true)
        inputView?.showEmojiPicker()
    }

    fun toggleEmojiPicker() {
        logI("toggleEmojiPicker called")
        setCandidatesViewShown(true)
        inputView?.let { view ->
            if (view.isEmojiPickerShowing) view.hideEmojiPicker() else view.showEmojiPicker()
        }
    }

    fun setCandidateObjects(candidates: List<Candidate>?) {
        inputView?.let { view ->
            if (candidates != null && !isFloatingCandidateEnabled) {
                view.setCandidateObjects(candidates)
                view.showCandidatesView()
            } else {
                view.hideCandidatesView()
            }
        }
    }

    fun hideCandidatesView() {
        inputView?.hideCandidatesView()
    }

    fun requestChooseCandidate(index: Int) {
        inputView?.selectCandidate(index)
    }

    fun pickCandidateViewManually(index: Int) {
        engine?.pickCandidateViewManually(index)
    }

    fun prepareReConversion(candidate: String): Boolean {
        val ic = currentInputConnection ?: return false
        val textBeforeCursor = ic.getTextBeforeCursor(candidate.length, 0)?.toString()
        if (candidate == textBeforeCursor) {
            ic.deleteSurroundingText(candidate.length, 0)
            return true
        }
        return false
    }

    fun commitText(text: CharSequence, newCursorPosition: Int) {
        currentInputConnection?.let { ic ->
            ic.commitText(text, newCursorPosition)
            hasComposingText = false
        }
    }

    fun setComposingText(text: CharSequence, newCursorPosition: Int) {
        val ic = currentInputConnection
        if (ic == null) {
            hasComposingText = false
            return
        }
        if (!hasComposingText && text.isEmpty()) return
        if (text.isEmpty()) {
            hasComposingText = false
            ic.setComposingText("", newCursorPosition)
            ic.finishComposingText()
            return
        }
        hasComposingText = true
        ic.setComposingText(text, newCursorPosition)
    }

    fun requestUIUpdate() {
        updateStatusIcon()

        engine?.let { eng ->
            inputView?.updateKeys(eng.currentTooltip.orEmpty(), getIconResourceId(eng.currentIcon))
        }

        needsTooltipUpdate = true
        performTooltipUpdate()
    }

    private fun updateStatusIcon() {
        if (isInputDisabled || !showStatusBarIcon) {
            hideStatusIcon()
            return
        }
        val iconRes = getIconResourceId(engine?.currentIcon)
        if (iconRes != 0) showStatusIcon(iconRes) else hideStatusIcon()
    }

    private fun getIconResourceId(icon: SKKIcon?): Int = when (icon) {
        SKKIcon.FULL_HIRAGANA -> R.drawable.ic_mode_full_hiragana
        SKKIcon.FULL_KATAKANA -> R.drawable.ic_mode_full_katakana
        SKKIcon.FULL_LATIN -> R.drawable.ic_mode_full_latin
        SKKIcon.HALF_KATAKANA -> R.drawable.ic_mode_half_katakana
        SKKIcon.ABBREV -> R.drawable.ic_mode_abbrev
        else -> 0
    }

    fun dismissStatusUI() {
        needsTooltipUpdate = false
        isRegistering = false
        hideStatusIcon()
        hideHandler.removeCallbacks(hideRunnable)
        hideHandler.removeCallbacks(showTooltipRunnable)
        tooltipPopup?.let { runCatching { it.dismiss() } }
        inputView?.hideFloatingCandidates()
        helpPopup?.let { runCatching { it.dismiss() } }
    }

    private fun performTooltipUpdate() {
        if (!needsTooltipUpdate || isInputDisabled || isCursorInvisible) return
        needsTooltipUpdate = false

        if (tooltipDuration > 0) {
            engine?.currentTooltip?.takeIf { it.isNotEmpty() }?.let(::showTooltipNow)
        }
    }

    fun hideRegistrationPopup() {
        isRegistering = false
        hideFullWidthCandidatePopup()
    }

    fun hideFloatingCandidates() {
        if (!isRegistering) {
            inputView?.hideFloatingCandidates()
        }
    }

    fun navigateCandidateFlexbox2D(dRow: Int, dCol: Int) {
        inputView?.navigateCandidateFlexbox2D(dRow, dCol)
    }

    fun showCandidateFlexboxPopup(header: String?, items: List<String>?, selectedIdx: Int) {
        inputView?.showCandidateFlexboxPopup(header, items, selectedIdx)
    }

    fun hideFullWidthCandidatePopup() {
        inputView?.hideFullWidthCandidatePopup()
    }

    private fun showTooltipNow(text: String) {
        hideHandler.removeCallbacks(hideRunnable)

        val existingPopup = tooltipPopup
        if (existingPopup != null && existingPopup.isShowing) {
            setTooltipViewText(existingPopup.contentView, text)
            updateTooltipPosition()
        } else {
            val view = LayoutInflater.from(this).inflate(R.layout.tooltip_view, null)
            setTooltipViewText(view, text)

            val popup = PopupWindow(
                view,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                isFocusable = false
                animationStyle = 0
            }
            tooltipPopup = popup

            val (x, y) = calculateTooltipScreenCoordinates(view)
            showPopupAtScreenLocation(popup, x, y)
        }
        if (!isRegistering) {
            hideHandler.postDelayed(hideRunnable, tooltipDuration.toLong())
        }
    }

    fun showStrokeHelp() {
        if (helpPopup?.isShowing == true) return

        val helpView = LayoutInflater.from(this).inflate(R.layout.stroke_help, null)
        val screenWidth = resources.displayMetrics.widthPixels

        helpView.measure(
            View.MeasureSpec.makeMeasureSpec(screenWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val helpHeight = helpView.measuredHeight

        val anchor = getAnchorView()?.takeIf { it.windowToken != null && it.isAttachedToWindow } ?: return
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)

        val popup = PopupWindow(helpView, screenWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            isFocusable = true
            isOutsideTouchable = true
            isTouchable = true
            setBackgroundDrawable(ColorDrawable(0))
            animationStyle = 0
        }
        helpPopup = popup

        (helpView as ViewFlipper).setOnClickListener { helpView.showNext() }

        val targetX = loc[0]
        val targetY = max(getStatusBarHeight(), loc[1] - helpHeight)
        showPopupAtScreenLocation(popup, targetX, targetY)
    }

    companion object {
        private val SHIFT_SHORTCUT_KEYS = setOf(
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_DEL
        )

        private val ENGINE_SYMBOL_CHARS = setOf('.', ',', '/', '>', '<', '?', '-', '~', '[', ']')

        fun setupDefaultPreferences(context: Context?) {
            if (context == null) return
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)

            if (!prefs.contains(PrefKeys.KEYBOARD_TYPE)) {
                prefs.edit().putString(PrefKeys.KEYBOARD_TYPE, PrefKeys.KEYBOARD_TYPE_QWERTY).apply()
            }

            PreferenceManager.setDefaultValues(context, R.xml.root_preferences, false)
            PreferenceManager.setDefaultValues(context, R.xml.preferences_display, false)
            PreferenceManager.setDefaultValues(context, R.xml.preferences_physical_keyboard, false)
            PreferenceManager.setDefaultValues(context, R.xml.preferences_screen_keyboard, false)
        }

        fun getThemedContext(context: Context): Context {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            val themeMode = prefs.getString(PrefKeys.KEYBOARD_THEME, "auto")
            if ("auto" == themeMode) return context

            val config = Configuration(context.resources.configuration).apply {
                uiMode = when (themeMode) {
                    "dark" -> (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
                    "light" -> (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
                    else -> uiMode
                }
            }
            return context.createConfigurationContext(config)
        }
    }
}
