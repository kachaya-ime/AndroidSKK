package io.github.kachaya.skk

import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import io.github.kachaya.keyboard.HardwareKeyboardHandler
import io.github.kachaya.keyboard.InputEvent
import io.github.kachaya.keyboard.KeyboardLayoutNiko
import io.github.kachaya.keyboard.PhysicalKeyBinding
import io.github.kachaya.keyboard.ShortcutAction

/**
 * 物理キーボードイベントのディスパッチを担当するクラス。
 * 共通ライブラリの [HardwareKeyboardHandler] を用いて KeyEvent を [InputEvent] に変換し、
 * [KeyAction] または SKK エンジンへディスパッチします。
 */
class HardwareKeyDispatcher(
    private val service: InputService
) {
    val hardwareKeyboardHandler = HardwareKeyboardHandler(
        isSandSEnabled = service.sandS,
        keyInterceptor = { event -> resolveCustomEvent(event) }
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
     * IME 固有の先行キー（設定されたホットキーなど）を [InputEvent] に解決します。
     */
    private fun resolveCustomEvent(event: KeyEvent): InputEvent? {
        val keyCode = event.keyCode

        // 絵文字ピッカー呼び出し判定 (PROG_RED キー)
        if (keyCode == KeyEvent.KEYCODE_PROG_RED) {
            logI("Emoji key matched: keyCode=$keyCode (${PhysicalKeyBinding.getSingleKeyLabel(keyCode)})")
            return InputEvent.Command(InputEvent.CommandType.TOGGLE_EMOJI_PICKER)
        }

        if (keyCode == KeyEvent.KEYCODE_LANGUAGE_SWITCH || service.keyToggleEnJp?.matches(event) == true) {
            logI("Toggle En/Jp key matched: keyCode=$keyCode")
            return InputEvent.Command(InputEvent.CommandType.TOGGLE_EN_JP)
        }

        if (service.keyEnglishMode?.matches(event) == true) {
            logI("keyEnglishMode matched: keyCode=$keyCode")
            return InputEvent.Command(InputEvent.CommandType.TO_ASCII_MODE)
        }

        if (service.keyJapaneseMode?.matches(event) == true) {
            logI("keyJapaneseMode matched: keyCode=$keyCode")
            return InputEvent.Command(InputEvent.CommandType.TO_HIRAGANA_MODE)
        }

        // Shift ショートカットキー判定（SKK 独自ショートカット）
        if (!event.isCtrlPressed && ((event.metaState and KeyEvent.META_SHIFT_ON) != 0 || event.isShiftPressed)) {
            if (keyCode in SHIFT_SHORTCUT_KEYS && service.engine?.processShortcutKey(keyCode, true) == true) {
                return InputEvent.Text("") // エンジン側で直接消費済み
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

        if (hardwareKeyboardHandler.onKeyUp(event) { inputEvent ->
                dispatchEvent(inputEvent)
                true
            }
        ) {
            return true
        }

        return superOnKeyUp(keyCode, event)
    }

    /**
     * キーダウンイベントをディスパッチします。
     */
    fun onKeyDown(keyCode: Int, event: KeyEvent, superOnKeyDown: (Int, KeyEvent) -> Boolean): Boolean {
        if (service.isInputDisabled || service.engine?.ignoresKeyEvent() == true) {
            return superOnKeyDown(keyCode, event)
        }

        // 1. 物理キーボードハンドラで解析
        val handled = hardwareKeyboardHandler.onKeyDown(event) { inputEvent ->
            dispatchEvent(inputEvent)
            true
        }

        if (handled) {
            return true
        }

        // 2. ショートカット・修飾キー処理
        val isCtrl = event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_ON) != 0
        if (isCtrl) {
            return handleCtrlKey(keyCode)
        }

        return superOnKeyDown(keyCode, event)
    }

    /**
     * 抽象キーアクション（[KeyAction]）を実行します。
     */
    fun executeAction(action: KeyAction) {
        logI("executeAction: action=$action")

        when (action) {
            is KeyAction.InputChar -> {
                val text = action.text
                if (text.length == 1) {
                    processKey(text[0].code)
                } else {
                    service.engine?.commitTextSKK(text, 1)
                }
            }

            is KeyAction.KanaInput -> {
                val char = action.char
                if (char.length == 1) {
                    val unicode = char[0].code
                    if (KeyboardLayoutNiko.isDirectCommit(char)) {
                        processKey(unicode)
                    } else {
                        val isShifted = action.char.firstOrNull()?.isUpperCase() == true
                        val event = InputEvent.FunctionalKey(unicode, isShifted = isShifted)
                        dispatchEvent(event)
                    }
                } else {
                    service.engine?.commitTextSKK(char, 1)
                }
            }

            KeyAction.Backspace -> handleBackspace()

            KeyAction.DeleteForward -> {
                service.engine?.processShortcutAction(ShortcutAction.FORWARD_DELETE)
            }

            KeyAction.DeleteSelectedCandidate -> {
                service.engine?.purgeCurrentCandidate()
            }

            KeyAction.SpaceOrConvert -> processKey(' '.code)

            KeyAction.FullWidthSpace -> {
                processKey('　'.code)
            }

            is KeyAction.Commit -> {
                if (action.isShift) {
                    service.sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                } else {
                    service.engine?.handleEnter()
                }
            }

            KeyAction.Escape -> handleEscape()

            is KeyAction.Tab -> handleTab(action.isShift)

            KeyAction.CommitHiragana -> service.engine?.handleKanaKey()

            KeyAction.CommitKatakana -> {
                service.engine?.processShortcutAction(ShortcutAction.TOGGLE_KANA)
            }

            KeyAction.CommitHankakuKatakana -> {
                service.engine?.toggleKana()
            }

            KeyAction.CommitZenkakuAlphanumeric -> {
                service.engine?.toASCIIMode()
            }

            KeyAction.CommitHankakuAlphanumeric -> {
                service.engine?.toASCIIMode()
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
                service.sendDownUpKeyEvents(KeyEvent.KEYCODE_A)
            }

            KeyAction.Undo -> service.engine?.handleCancel()

            KeyAction.Cut -> {
                service.sendDownUpKeyEvents(KeyEvent.KEYCODE_X)
            }

            KeyAction.Copy -> {}

            KeyAction.Paste -> {}

            is KeyAction.MoveLeft -> handleDpad(KeyEvent.KEYCODE_DPAD_LEFT)
            is KeyAction.MoveRight -> handleDpad(KeyEvent.KEYCODE_DPAD_RIGHT)
            is KeyAction.MoveUp -> handleDpad(KeyEvent.KEYCODE_DPAD_UP)
            is KeyAction.MoveDown -> handleDpad(KeyEvent.KEYCODE_DPAD_DOWN)

            KeyAction.MoveHome -> {
                service.engine?.processShortcutAction(ShortcutAction.LINE_START)
            }

            KeyAction.MoveEnd -> {
                service.engine?.processShortcutAction(ShortcutAction.LINE_END)
            }

            KeyAction.PageUp -> service.sendDownUpKeyEvents(KeyEvent.KEYCODE_PAGE_UP)
            KeyAction.PageDown -> service.sendDownUpKeyEvents(KeyEvent.KEYCODE_PAGE_DOWN)

            is KeyAction.CtrlShortcut -> handleCtrlKey(action.keyCode)

            is KeyAction.Shortcut -> {
                service.engine?.processShortcutAction(action.action)
            }

            is KeyAction.DirectCommit -> {
                if (action.text.isNotEmpty()) {
                    service.engine?.commitTextSKK(action.text, 1)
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
                    InputEvent.CommandType.TOGGLE_SYMBOL_PALETTE -> executeAction(KeyAction.ToggleSymbolPalette)
                    InputEvent.CommandType.TOGGLE_CANDIDATE_EXPAND -> executeAction(KeyAction.ToggleCandidateExpand)
                    InputEvent.CommandType.LAUNCH_SETTINGS -> executeAction(KeyAction.LaunchSettings)
                    InputEvent.CommandType.SHOW_STROKE_HELP -> executeAction(KeyAction.ShowStrokeHelp)
                    InputEvent.CommandType.NIKO_TOGGLE -> executeAction(KeyAction.NikoToggle)
                    InputEvent.CommandType.NIKO_TOGGLE_LANG -> executeAction(KeyAction.NikoToggleLanguageMode)
                    InputEvent.CommandType.COMMIT_KATAKANA -> executeAction(KeyAction.CommitKatakana)
                    InputEvent.CommandType.DELETE_FORWARD -> executeAction(KeyAction.DeleteForward)
                    InputEvent.CommandType.DELETE_SELECTED_CANDIDATE -> executeAction(KeyAction.DeleteSelectedCandidate)
                    InputEvent.CommandType.FULL_WIDTH_SPACE -> executeAction(KeyAction.FullWidthSpace)
                    InputEvent.CommandType.RECONVERT -> executeAction(KeyAction.Reconvert)
                }
            }
        }
    }

    fun processKey(code: Int) {
        if (!service.isInputDisabled) {
            service.engine?.processKey(code)
        }
    }

    internal fun handleBackspace() {
        if (!service.isInputDisabled) {
            service.engine?.handleBackspace()
        }
    }

    internal fun handleEnter() {
        if (!service.isInputDisabled) {
            service.engine?.handleEnter()
        }
    }

    internal fun handleTab(isShifted: Boolean) {
        if (!service.isInputDisabled) {
            service.engine?.processTab(isShifted)
        }
    }

    internal fun handleEscape() {
        if (!service.isInputDisabled) {
            service.engine?.handleCancel()
        }
    }

    internal fun handleDpad(keyCode: Int) {
        if (!service.isInputDisabled) {
            service.engine?.handleDpad(keyCode)
        }
    }

    internal fun handleCtrlKey(keyCode: Int): Boolean {
        if (service.isInputDisabled) return false
        val charStr = getCharFromKeyCode(keyCode) ?: return false
        val unicode = charStr.lowercase()[0].code
        val now = SystemClock.uptimeMillis()
        val event = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, KeyEvent.META_CTRL_ON)
        val interceptEvent = resolveCustomEvent(event)
        if (interceptEvent != null) {
            dispatchEvent(interceptEvent)
            return true
        }
        service.engine?.processKey(unicode)
        return true
    }

    private fun getCharFromKeyCode(keyCode: Int): String? = when (keyCode) {
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> ('a' + (keyCode - KeyEvent.KEYCODE_A)).toString()
        KeyEvent.KEYCODE_LEFT_BRACKET -> "["
        KeyEvent.KEYCODE_RIGHT_BRACKET -> "]"
        KeyEvent.KEYCODE_BACKSLASH -> "\\"
        KeyEvent.KEYCODE_SLASH -> "/"
        KeyEvent.KEYCODE_COMMA -> ","
        KeyEvent.KEYCODE_PERIOD -> "."
        else -> null
    }

    companion object {
        private val SHIFT_SHORTCUT_KEYS = setOf(
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_DEL
        )
    }
}
