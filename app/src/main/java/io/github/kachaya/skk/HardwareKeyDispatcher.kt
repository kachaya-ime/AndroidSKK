package io.github.kachaya.skk

import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import io.github.kachaya.keyboard.HardwareKeyboardHandler
import io.github.kachaya.keyboard.InputEvent
import io.github.kachaya.keyboard.KeyAction

/**
 * 物理キーボードイベントのディスパッチを担当するクラス。
 * 共通ライブラリの [HardwareKeyboardHandler] を用いて KeyEvent を [KeyAction] に変換し、
 * SKK エンジンまたはシステム InputConnection へディスパッチします。
 */
class HardwareKeyDispatcher(
    private val service: InputService
) {
    val hardwareKeyboardHandler = HardwareKeyboardHandler(
        isSandSEnabled = service.sandS,
        keyInterceptor = { event -> resolveCustomAction(event) }
    )

    var spacePressed: Boolean
        get() = hardwareKeyboardHandler.isSpacePressed
        set(_) { hardwareKeyboardHandler.reset() }

    var sandSUsed: Boolean
        get() = hardwareKeyboardHandler.isSandSUsed
        set(_) { hardwareKeyboardHandler.reset() }

    var isEnterUsed: Boolean
        get() = hardwareKeyboardHandler.isEnterConsumed
        set(value) { hardwareKeyboardHandler.isEnterConsumed = value }

    fun reset() {
        hardwareKeyboardHandler.reset()
    }

    private fun logI(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.i("HardwareKeyDispatcher", msg)
        }
    }

    /**
     * IME 固有の先行キー（設定されたホットキーなど）を [KeyAction] に解決します。
     */
    private fun resolveCustomAction(event: KeyEvent): KeyAction? {
        val keyCode = event.keyCode

        // 絵文字ピッカー呼び出し判定 (PROG_RED キー)
        if (keyCode == KeyEvent.KEYCODE_PROG_RED) {
            logI("Emoji key matched: keyCode=$keyCode (${PhysicalKeyBinding.getSingleKeyLabel(keyCode)})")
            return KeyAction.ToggleEmojiPalette
        }

        if (keyCode == KeyEvent.KEYCODE_LANGUAGE_SWITCH || service.keyToggleEnJp?.matches(event) == true) {
            logI("Toggle En/Jp key matched: keyCode=$keyCode")
            return KeyAction.ToggleLanguageMode
        }

        if (service.keyEnglishMode?.matches(event) == true) {
            logI("keyEnglishMode matched: keyCode=$keyCode")
            return KeyAction.EisuMode
        }

        if (service.keyJapaneseMode?.matches(event) == true) {
            logI("keyJapaneseMode matched: keyCode=$keyCode")
            return KeyAction.KanaMode
        }

        // Shift ショートカットキー判定（SKK 独自ショートカット）
        if (!event.isCtrlPressed && ((event.metaState and KeyEvent.META_SHIFT_ON) != 0 || event.isShiftPressed)) {
            if (keyCode in SHIFT_SHORTCUT_KEYS && service.engine?.processShortcutKey(keyCode, true) == true) {
                return KeyAction.DirectCommit("") // エンジン側で直接消費済み
            }
        }

        return null
    }

    /**
     * キーアップイベントを処理します。
     */
    fun onKeyUp(keyCode: Int, event: KeyEvent, superOnKeyUp: (Int, KeyEvent) -> Boolean): Boolean {
        if (service.isInputDisabled || service.engine?.ignoresKeyEvent() == true) {
            return superOnKeyUp(keyCode, event)
        }
        hardwareKeyboardHandler.isSandSEnabled = service.sandS

        val handled = hardwareKeyboardHandler.onKeyUp(event) { action ->
            executeAction(action)
            true
        }
        return if (handled) true else superOnKeyUp(keyCode, event)
    }

    /**
     * キーダウンイベントを処理します。
     */
    fun onKeyDown(keyCode: Int, event: KeyEvent, superOnKeyDown: (Int, KeyEvent) -> Boolean): Boolean {
        logI("onKeyDown: keyCode=$keyCode (${PhysicalKeyBinding.getSingleKeyLabel(keyCode)}), event=$event")
        if (service.isInputDisabled) {
            return superOnKeyDown(keyCode, event)
        }

        if (service.engine?.ignoresKeyEvent() == true) {
            return superOnKeyDown(keyCode, event)
        }

        hardwareKeyboardHandler.isSandSEnabled = service.sandS

        // 変換中の Back キーによる候補キャンセル
        if (keyCode == KeyEvent.KEYCODE_BACK && service.engine?.hasComposing() == true) {
            if (service.engine?.handleBackKey() == true) return true
        }

        val handled = hardwareKeyboardHandler.onKeyDown(event) { action ->
            executeAction(action)
            true
        }
        return if (handled) true else superOnKeyDown(keyCode, event)
    }

    /**
     * 抽象キーアクション（[KeyAction]）を実行します。
     */
    fun executeAction(action: KeyAction) {
        if (service.isInputDisabled) return

        when (action) {
            is KeyAction.InputChar -> {
                val text = action.text
                if (text.length == 1) {
                    val c = if (action.isShift) text[0].uppercaseChar() else text[0]
                    val code = c.code
                    if (!Character.isLetter(code) && !Character.isDigit(code) && c !in ENGINE_SYMBOL_CHARS) {
                        service.engine?.let { eng ->
                            if (eng.hasComposing()) {
                                eng.converter.flush()
                            }
                        }
                        service.commitText(c.toString(), 1)
                    } else {
                        processKey(code)
                    }
                } else {
                    service.commitText(text, 1)
                }
            }

            is KeyAction.KanaInput -> {
                val char = action.char
                if (char.length == 1) {
                    processKey(char[0].code)
                } else {
                    service.commitText(char, 1)
                }
            }

            KeyAction.Backspace -> handleBackspace()

            KeyAction.DeleteForward -> {
                service.engine?.processShortcutAction(ShortcutAction.FORWARD_DELETE)
                    ?: service.sendDownUpKeyEvents(KeyEvent.KEYCODE_FORWARD_DEL)
            }

            KeyAction.DeleteSelectedCandidate -> {
                service.engine?.purgeCurrentCandidate()
            }

            KeyAction.SpaceOrConvert -> processKey(' '.code)

            KeyAction.FullWidthSpace -> {
                service.commitText("　", 1)
            }

            is KeyAction.Commit -> {
                if (action.isShift) {
                    service.engine?.sendShiftEnter() ?: handleEnter()
                } else {
                    handleEnter()
                }
            }

            KeyAction.Escape -> handleEscape()

            is KeyAction.Tab -> handleTab(action.isShift)

            KeyAction.CommitHiragana -> service.engine?.handleKanaKey()

            KeyAction.CommitKatakana -> {
                service.engine?.processShortcutAction(ShortcutAction.TOGGLE_KANA)
            }

            KeyAction.CommitHankakuKatakana -> {
                service.engine?.changeMode(SKKMode.HalfKatakana, false)
            }

            KeyAction.CommitZenkakuAlphanumeric -> {
                service.engine?.changeMode(SKKMode.FullLatin, true)
            }

            KeyAction.CommitHankakuAlphanumeric -> {
                service.engine?.changeMode(SKKMode.HalfLatin, true)
            }

            KeyAction.ToggleLanguageMode -> service.engine?.toggleEnglishJapanese()

            KeyAction.KanaMode -> service.engine?.handleKanaKey()

            KeyAction.EisuMode -> service.engine?.toASCIIMode()

            KeyAction.KatakanaHiraganaToggle -> service.engine?.toggleKana()

            KeyAction.NikoToggle -> {}

            KeyAction.NikoToggleLanguageMode -> service.engine?.toggleEnglishJapanese()

            KeyAction.ToggleEmojiPalette -> service.toggleEmojiPicker()

            KeyAction.ToggleSymbolPalette -> {
                service.inputView?.toggleSymbolPalette()
            }

            KeyAction.ToggleCandidateExpand -> {
                service.inputView?.toggleCandidateExpand()
            }

            KeyAction.Reconvert -> service.engine?.reConversion()

            KeyAction.SelectAll -> {
                service.engine?.processShortcutAction(ShortcutAction.LINE_START)
            }

            KeyAction.Undo -> service.engine?.handleCancel()

            KeyAction.Cut -> {
                service.engine?.processShortcutAction(ShortcutAction.KILL_LINE)
            }

            KeyAction.Copy -> {}

            KeyAction.Paste -> {}

            is KeyAction.MoveLeft -> handleDpad(KeyEvent.KEYCODE_DPAD_LEFT)
            is KeyAction.MoveRight -> handleDpad(KeyEvent.KEYCODE_DPAD_RIGHT)
            is KeyAction.MoveUp -> handleDpad(KeyEvent.KEYCODE_DPAD_UP)
            is KeyAction.MoveDown -> handleDpad(KeyEvent.KEYCODE_DPAD_DOWN)

            KeyAction.MoveHome -> {
                service.engine?.processShortcutAction(ShortcutAction.LINE_START)
                    ?: service.sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_HOME)
            }

            KeyAction.MoveEnd -> {
                service.engine?.processShortcutAction(ShortcutAction.LINE_END)
                    ?: service.sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_END)
            }

            KeyAction.PageUp -> service.sendDownUpKeyEvents(KeyEvent.KEYCODE_PAGE_UP)
            KeyAction.PageDown -> service.sendDownUpKeyEvents(KeyEvent.KEYCODE_PAGE_DOWN)

            is KeyAction.CtrlShortcut -> handleCtrlKey(action.keyCode)

            is KeyAction.Shortcut -> {
                service.engine?.processShortcutAction(action.action)
            }

            is KeyAction.DirectCommit -> {
                if (action.text.isNotEmpty()) {
                    service.commitText(action.text, 1)
                }
            }

            KeyAction.LaunchSettings -> service.engine?.launchSettings()

            KeyAction.ShowStrokeHelp -> service.showStrokeHelp()
        }
    }

    /**
     * 共通入力イベント（[InputEvent]）を処理します。
     */
    fun dispatchEvent(event: InputEvent) {
        if (service.isInputDisabled) return

        when (event) {
            is InputEvent.Character -> executeAction(KeyAction.InputChar(String(Character.toChars(event.code))))

            is InputEvent.FunctionalKey -> {
                val action = when (event.keyCode) {
                    KeyEvent.KEYCODE_DEL -> KeyAction.Backspace
                    KeyEvent.KEYCODE_ENTER -> KeyAction.Commit(false)
                    KeyEvent.KEYCODE_TAB -> KeyAction.Tab(event.isShifted)
                    KeyEvent.KEYCODE_ESCAPE -> KeyAction.Escape
                    KeyEvent.KEYCODE_DPAD_UP -> KeyAction.MoveUp()
                    KeyEvent.KEYCODE_DPAD_DOWN -> KeyAction.MoveDown()
                    KeyEvent.KEYCODE_DPAD_LEFT -> KeyAction.MoveLeft()
                    KeyEvent.KEYCODE_DPAD_RIGHT -> KeyAction.MoveRight()
                    KeyEvent.KEYCODE_SPACE -> KeyAction.SpaceOrConvert
                    else -> null
                }
                if (action != null) {
                    executeAction(action)
                } else {
                    service.sendDownUpKeyEvents(event.keyCode)
                }
            }

            is InputEvent.ControlKey -> executeAction(KeyAction.CtrlShortcut(event.keyCode))

            is InputEvent.Shortcut -> executeAction(KeyAction.Shortcut(event.action))

            is InputEvent.Text -> executeAction(KeyAction.DirectCommit(event.text))

            is InputEvent.Command -> {
                when (event.command) {
                    InputEvent.CommandType.TOGGLE_EN_JP -> executeAction(KeyAction.ToggleLanguageMode)
                    InputEvent.CommandType.TO_ASCII_MODE -> executeAction(KeyAction.EisuMode)
                    InputEvent.CommandType.TO_HIRAGANA_MODE -> executeAction(KeyAction.KanaMode)
                    InputEvent.CommandType.TOGGLE_EMOJI_PICKER -> executeAction(KeyAction.ToggleEmojiPalette)
                    InputEvent.CommandType.LAUNCH_SETTINGS -> executeAction(KeyAction.LaunchSettings)
                    InputEvent.CommandType.SHOW_STROKE_HELP -> executeAction(KeyAction.ShowStrokeHelp)
                }
            }
        }
    }

    fun processKey(code: Int) {
        if (!service.isInputDisabled) {
            service.engine?.processKey(code)
        }
    }

    fun handleBackspace() {
        if (service.isInputDisabled) return
        if (service.engine?.handleBackspace() != true) {
            service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
    }

    fun handleEnter() {
        if (service.isInputDisabled) return
        if (service.engine?.handleEnter() != true) {
            service.sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    fun handleCtrlKey(keyCode: Int) {
        if (service.isInputDisabled) return
        if (keyCode == KeyEvent.KEYCODE_SPACE) {
            service.engine?.let {
                it.toggleEnglishJapanese()
                return
            }
        }
        if (service.engine?.processShortcutKey(keyCode) == false) {
            service.currentInputConnection?.let { ic ->
                val now = SystemClock.uptimeMillis()
                val ctrlMeta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
                ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, ctrlMeta))
                ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, ctrlMeta))
            }
        }
    }

    fun handleTab(isShifted: Boolean) {
        if (service.isInputDisabled) return
        if (service.engine?.processTab(isShifted) != true) {
            service.sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB)
        }
    }

    fun handleEscape() {
        if (service.isInputDisabled) return
        if (service.engine?.handleCancel() != true) {
            service.sendDownUpKeyEvents(KeyEvent.KEYCODE_ESCAPE)
        }
    }

    fun handleDpad(keyCode: Int) {
        if (service.isInputDisabled) return
        if (service.engine?.handleDpad(keyCode) != true) {
            service.sendDownUpKeyEvents(keyCode)
        }
    }

    companion object {
        val SHIFT_SHORTCUT_KEYS: Set<Int> = setOf(
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_DEL
        )

        val ENGINE_SYMBOL_CHARS: Set<Char> = setOf(
            '.', ',', '/', '>', '<', '?', '-', '~', '[', ']'
        )
    }
}
