package io.github.kachaya.skk

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import io.github.kachaya.keyboard.HardwareKeyboardHandler
import io.github.kachaya.keyboard.InputEvent
import io.github.kachaya.keyboard.KeyShortcutItem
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
                    val handled = service.engine?.handleEnter() ?: false
                    if (!handled) {
                        service.sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                    }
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

            KeyAction.SelectAll -> handleSystemShortcut(KeyEvent.KEYCODE_A)

            KeyAction.Undo -> handleSystemShortcut(KeyEvent.KEYCODE_Z)

            KeyAction.Cut -> handleSystemShortcut(KeyEvent.KEYCODE_X)

            KeyAction.Copy -> handleSystemShortcut(KeyEvent.KEYCODE_C)

            KeyAction.Paste -> handleSystemShortcut(KeyEvent.KEYCODE_V)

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
                    KeyEvent.KEYCODE_ENTER -> KeyAction.Commit(event.isShifted)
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
                    InputEvent.CommandType.COMMIT_HIRAGANA -> executeAction(KeyAction.CommitHiragana)
                    InputEvent.CommandType.COMMIT_HANKAKU_KATAKANA -> executeAction(KeyAction.CommitHankakuKatakana)
                    InputEvent.CommandType.COMMIT_ZENKAKU_ALPHA -> executeAction(KeyAction.CommitZenkakuAlphanumeric)
                    InputEvent.CommandType.COMMIT_HANKAKU_ALPHA -> executeAction(KeyAction.CommitHankakuAlphanumeric)
                    InputEvent.CommandType.DELETE_FORWARD -> executeAction(KeyAction.DeleteForward)
                    InputEvent.CommandType.DELETE_SELECTED_CANDIDATE -> executeAction(KeyAction.DeleteSelectedCandidate)
                    InputEvent.CommandType.FULL_WIDTH_SPACE -> executeAction(KeyAction.FullWidthSpace)
                    InputEvent.CommandType.RECONVERT -> executeAction(KeyAction.Reconvert)
                    InputEvent.CommandType.CLAUSE_SHRINK -> executeAction(KeyAction.MoveLeft(isShift = true))
                    InputEvent.CommandType.CLAUSE_EXTEND -> executeAction(KeyAction.MoveRight(isShift = true))
                    InputEvent.CommandType.PREV_CLAUSE -> executeAction(KeyAction.MoveLeft())
                    InputEvent.CommandType.NEXT_CLAUSE -> executeAction(KeyAction.MoveRight())
                    InputEvent.CommandType.PREV_CANDIDATE -> executeAction(KeyAction.MoveUp())
                    InputEvent.CommandType.NEXT_CANDIDATE -> executeAction(KeyAction.MoveDown())
                    InputEvent.CommandType.COMMIT_CANDIDATE -> executeAction(KeyAction.Commit())
                    InputEvent.CommandType.SELECT_ALL -> executeAction(KeyAction.SelectAll)
                    InputEvent.CommandType.UNDO -> executeAction(KeyAction.Undo)
                    InputEvent.CommandType.CUT -> executeAction(KeyAction.Cut)
                    InputEvent.CommandType.COPY -> executeAction(KeyAction.Copy)
                    InputEvent.CommandType.PASTE -> executeAction(KeyAction.Paste)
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
            val handled = service.engine?.handleBackspace() ?: false
            if (!handled) {
                service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            }
        }
    }

    internal fun handleEnter() {
        if (!service.isInputDisabled) {
            val handled = service.engine?.handleEnter() ?: false
            if (!handled) {
                service.sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            }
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

    /**
     * システム標準ショートカット（Ctrl+A, Z, X, C, V 等）をエディタ（システム）に送信します。
     * 未確定文字列がある状態（入力中・変換中）では誤動作防止のため無視（ブロック）します。
     */
    private fun handleSystemShortcut(keyCode: Int): Boolean {
        val engine = service.engine
        val isComposing = engine?.isComposing == true || engine?.state != SKKState.Direct
        if (isComposing) {
            // 入力中・変換中はシステム標準ショートカットを無視して安全に消費
            return true
        }

        val ic = service.currentInputConnection ?: return false
        val now = SystemClock.uptimeMillis()
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta))
        return true
    }

    internal fun handleCtrlKey(keyCode: Int): Boolean {
        if (service.isInputDisabled) return false
        val charStr = HardwareKeyboardHandler.getCharFromKeyCode(keyCode) ?: return false
        val now = SystemClock.uptimeMillis()
        val event = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, KeyEvent.META_CTRL_ON)
        val interceptEvent = resolveCustomEvent(event)
        if (interceptEvent != null) {
            dispatchEvent(interceptEvent)
            return true
        }

        val shortcuts = KeyShortcutItem.fromJsonString(
            service.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getString("pref_key_shortcuts_json", null),
            service
        )
        val charKey = charStr.lowercase()
        val matchedShortcut = shortcuts.firstOrNull { it.shortcutKey == charKey }
        if (matchedShortcut != null) {
            val shortcutAction = ShortcutAction.fromId(matchedShortcut.actionId)
            when (shortcutAction) {
                ShortcutAction.SELECT_ALL -> return handleSystemShortcut(KeyEvent.KEYCODE_A)
                ShortcutAction.UNDO -> return handleSystemShortcut(KeyEvent.KEYCODE_Z)
                ShortcutAction.CUT -> return handleSystemShortcut(KeyEvent.KEYCODE_X)
                ShortcutAction.COPY -> return handleSystemShortcut(KeyEvent.KEYCODE_C)
                ShortcutAction.PASTE -> return handleSystemShortcut(KeyEvent.KEYCODE_V)
                ShortcutAction.NONE -> {
                    // 未割当の場合は未入力時のみシステムへ透過
                    return handleSystemShortcut(keyCode)
                }
                else -> {
                    Log.i("HardwareKeyDispatcher", "Matched shortcut action: ${shortcutAction.id} for key $charKey")
                    val handled = service.engine?.processShortcutAction(shortcutAction) ?: false
                    if (handled) return true
                }
            }
        }

        // 予約・システムキー
        when (keyCode) {
            KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_X,
            KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_V, KeyEvent.KEYCODE_Y -> {
                return handleSystemShortcut(keyCode)
            }
        }

        // エンジンやショートカットで処理されなかった Ctrl キーは文字入力せず消費（無効化）
        return true
    }
}

