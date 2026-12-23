package io.github.kachaya.skk

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.preference.PreferenceManager
import io.github.kachaya.keyboard.EmojiParser
import io.github.kachaya.keyboard.InputEvent
import io.github.kachaya.keyboard.PhysicalKeyBinding
import io.github.kachaya.keyboard.ShortcutActionRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * 入力メソッド（IME）のメインサービス実装です。
 *
 * Android の [InputMethodService] を継承し、システムからの入力イベント処理、
 * エディタの状態監視、変換エンジンの制御、および UI の表示管理を統括します。
 * [SharedPreferences.OnSharedPreferenceChangeListener] を実装し、設定変更をリアルタイムに反映します。
 */
class InputService : InputMethodService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    val hardwareKeyDispatcher: HardwareKeyDispatcher = HardwareKeyDispatcher(this)

    internal var engine: SKKEngine? = null
    internal var dictionary: Dictionary? = null
    internal var inputView: InputView? = null
    private var prefs: SharedPreferences? = null

    // 設定項目
    internal var autoAsciiMode: Boolean = false
    internal var sandS: Boolean = false
    internal var keyToggleEnJp: PhysicalKeyBinding? = null
    internal var keyJapaneseMode: PhysicalKeyBinding? = null
    internal var keyEnglishMode: PhysicalKeyBinding? = null
    internal var tooltipDuration: Int = 1000
    internal var tooltipPosition: String = "top"
    internal var startupMode: String = "japanese"

    private var isInputTypeNull: Boolean = false
    private var hasComposingText: Boolean = false
    var isCursorInvisible: Boolean = false
        private set
    var needsTooltipUpdate: Boolean = false
    var isRegistering: Boolean = false

    private val hideHandler = Handler(Looper.getMainLooper())
    private val showTooltipRunnable = Runnable {
        if (!needsTooltipUpdate) return@Runnable
        performTooltipUpdate()
    }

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

    internal val isInputDisabled: Boolean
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
        dismissStatusUI()
    }

    override fun onCreate() {
        logI("onCreate()")
        super.onCreate()

        // SKK 専用アクション表示ラベルのオーバーライド登録
        ShortcutActionRegistry.customActionLabels = mapOf(
            "skk_kana_mode" to "SKKかなモード切り替え",
            "skk_kanji_mode" to "SKK見出し語漢字モード切り替え"
        )

        // 絵文字データのバックグラウンド事前パース
        EmojiParser.preloadAsync(this, serviceScope)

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
            hardwareKeyDispatcher.reset()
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
            engine?.changeMode(SKKMode.FullHiragana, false)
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
        serviceScope.cancel()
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
        if (cursorAnchorInfo != null) {
            val flags = cursorAnchorInfo.insertionMarkerFlags
            isCursorInvisible = (flags and CursorAnchorInfo.FLAG_HAS_INVISIBLE_REGION) != 0 &&
                    (flags and CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION) == 0
        }
        inputView?.updateCursorAnchorInfo(cursorAnchorInfo)
        inputView?.updateCandidatePopupPosition()
        performTooltipUpdate()
    }

    private fun resetCursorState() {
        isCursorInvisible = false
        inputView?.updateCursorPosition(false)
    }

    internal fun getAnchorView(): View? {
        inputView?.takeIf { it.windowToken != null && it.isAttachedToWindow }?.let {
            return it.rootView
        }
        return runCatching {
            window?.window?.decorView?.takeIf { it.windowToken != null && it.isAttachedToWindow }
        }.getOrNull()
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

        hardwareKeyDispatcher.hardwareKeyboardHandler.isSandSEnabled = sandS
        hardwareKeyDispatcher.hardwareKeyboardHandler.reloadShortcuts(this, sp.getString("pref_key_shortcuts_json", null))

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

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        hardwareKeyDispatcher.onKeyUp(keyCode, event) { k, e -> super.onKeyUp(k, e) }

    override fun onKeyMultiple(keyCode: Int, count: Int, event: KeyEvent): Boolean {
        logI("onKeyMultiple: keyCode=$keyCode (${PhysicalKeyBinding.getSingleKeyLabel(keyCode)}), count=$count")
        return super.onKeyMultiple(keyCode, count, event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        hardwareKeyDispatcher.onKeyDown(keyCode, event) { k, e -> super.onKeyDown(k, e) }

    internal fun processKey(code: Int) {
        hardwareKeyDispatcher.processKey(code)
    }

    internal fun handleBackspace() {
        hardwareKeyDispatcher.handleBackspace()
    }

    internal fun handleEnter() {
        hardwareKeyDispatcher.handleEnter()
    }

    internal fun handleCtrlKey(keyCode: Int) {
        hardwareKeyDispatcher.handleCtrlKey(keyCode)
    }

    internal fun handleTab(isShifted: Boolean) {
        hardwareKeyDispatcher.handleTab(isShifted)
    }

    internal fun handleEscape() {
        hardwareKeyDispatcher.handleEscape()
    }

    internal fun handleDpad(keyCode: Int) {
        hardwareKeyDispatcher.handleDpad(keyCode)
    }

    /**
     * 統一入力イベント（[InputEvent]）をディスパッチします。
     */
    internal fun dispatchInputEvent(event: InputEvent) {
        hardwareKeyDispatcher.dispatchEvent(event)
    }

    /**
     * 抽象キーアクション（[KeyAction]）を実行します。
     */
    internal fun executeKeyAction(action: KeyAction) {
        hardwareKeyDispatcher.executeAction(action)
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
        engine?.let { eng ->
            inputView?.updateKeys(eng.currentTooltip.orEmpty(), 0)
        }

        needsTooltipUpdate = true
        performTooltipUpdate()
    }

    fun dismissStatusUI() {
        needsTooltipUpdate = false
        isRegistering = false
        hideHandler.removeCallbacks(showTooltipRunnable)
        inputView?.dismissTooltip()
        inputView?.hideFloatingCandidates()
        inputView?.hideStrokeHelp()
    }

    private fun performTooltipUpdate() {
        if (!needsTooltipUpdate || isInputDisabled || isCursorInvisible) return
        needsTooltipUpdate = false

        if (tooltipDuration > 0) {
            engine?.currentTooltip?.takeIf { it.isNotEmpty() }?.let(::showTooltipNow)
        }
    }

    fun showTooltipNow(text: String) {
        val duration = if (isRegistering) 0L else tooltipDuration.toLong()
        inputView?.showTooltip(
            message = text,
            autoDismissDelayMs = if (duration > 0) duration else 3000L,
            tooltipPosition = tooltipPosition
        )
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

    fun showStrokeHelp() {
        inputView?.showStrokeHelp()
    }

    companion object {
        fun setupDefaultPreferences(context: Context?) {
            if (context == null) return
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)

            if (!prefs.contains(PrefKeys.KEYBOARD_TYPE)) {
                prefs.edit().putString(PrefKeys.KEYBOARD_TYPE, PrefKeys.KEYBOARD_TYPE_QWERTY).apply()
            }

            PreferenceManager.setDefaultValues(context, R.xml.root_preferences, false)
            PreferenceManager.setDefaultValues(context, R.xml.preferences_display, false)
            PreferenceManager.setDefaultValues(context, io.github.kachaya.keyboard.R.xml.kb_preferences_physical_keyboard, false)
            PreferenceManager.setDefaultValues(context, io.github.kachaya.keyboard.R.xml.kb_preferences_screen_keyboard, false)
        }

        fun getThemedContext(context: Context): Context = io.github.kachaya.keyboard.KeyboardThemeManager.getThemedContext(context)
    }
}
