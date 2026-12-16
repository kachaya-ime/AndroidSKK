package io.github.kachaya.skk

import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent

/**
 * 物理キーボードイベント（ハードウェアキー）のディスパッチおよび SandS（Space and Shift）制御を担当するクラス。
 */
class HardwareKeyDispatcher(
    private val service: InputService
) {
    val forwardedCtrlKeys: MutableSet<Int> = mutableSetOf()
    var isEnterUsed: Boolean = false
    var spacePressed: Boolean = false
    var sandSUsed: Boolean = false

    private fun logI(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.i("HardwareKeyDispatcher", msg)
        }
    }

    /**
     * キーアップイベントを処理します。
     *
     * @param keyCode キーコード
     * @param event キーイベント
     * @param superOnKeyUp デフォルトのキーアップ処理
     * @return イベントを消費した場合は true
     */
    fun onKeyUp(keyCode: Int, event: KeyEvent, superOnKeyUp: (Int, KeyEvent) -> Boolean): Boolean {
        if (service.isInputDisabled || service.engine?.ignoresKeyEvent() == true) {
            return superOnKeyUp(keyCode, event)
        }

        when (keyCode) {
            KeyEvent.KEYCODE_SPACE -> {
                if (event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_ON) != 0) {
                    return superOnKeyUp(keyCode, event)
                }
                if (service.sandS) {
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
            service.currentInputConnection?.let { ic ->
                ic.sendKeyEvent(event)
                return true
            }
        }

        return superOnKeyUp(keyCode, event)
    }

    /**
     * キーダウンイベントを処理します。
     *
     * @param keyCode キーコード
     * @param event キーイベント
     * @param superOnKeyDown デフォルトのキーダウン処理
     * @return イベントを消費した場合は true
     */
    fun onKeyDown(keyCode: Int, event: KeyEvent, superOnKeyDown: (Int, KeyEvent) -> Boolean): Boolean {
        logI("onKeyDown: keyCode=$keyCode (${PhysicalKeyBinding.getSingleKeyLabel(keyCode)}), event=$event")
        if (service.isInputDisabled) {
            return superOnKeyDown(keyCode, event)
        }

        // 絵文字ピッカー呼び出し判定 (PROG_RED キー)
        if (keyCode == KeyEvent.KEYCODE_PROG_RED) {
            logI("Emoji key matched: keyCode=$keyCode (${PhysicalKeyBinding.getSingleKeyLabel(keyCode)})")
            service.toggleEmojiPicker()
            return true
        }

        val currentEngine = service.engine

        if (keyCode == KeyEvent.KEYCODE_LANGUAGE_SWITCH || service.keyToggleEnJp?.matches(event) == true) {
            logI("Toggle En/Jp key matched: keyCode=$keyCode")
            if (currentEngine != null) {
                currentEngine.toggleEnglishJapanese()
                if (service.sandS) sandSUsed = true
                return true
            }
        }

        if (service.keyEnglishMode?.matches(event) == true) {
            logI("keyEnglishMode matched: keyCode=$keyCode")
            if (currentEngine != null) {
                currentEngine.toASCIIMode()
                return true
            }
        }

        if (service.keyJapaneseMode?.matches(event) == true) {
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
                    service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_SPACE) {
                return superOnKeyDown(keyCode, event)
            }
            service.currentInputConnection?.let { ic ->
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
            val isShifted = if (service.sandS) {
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
            return superOnKeyDown(keyCode, event)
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
                if (service.sandS) {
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

        return superOnKeyDown(keyCode, event)
    }

    private fun translateKeyDown(event: KeyEvent): Boolean {
        var meta = event.metaState
        if (service.sandS && spacePressed) {
            meta = meta or KeyEvent.META_SHIFT_ON
            sandSUsed = true
        }
        val c = event.getUnicodeChar(meta)
        if (c == 0 || service.currentInputConnection == null) {
            return false
        }

        if (!Character.isLetter(c) && !Character.isDigit(c) && c.toChar() !in ENGINE_SYMBOL_CHARS) {
            service.engine?.let { eng ->
                if (eng.hasComposing()) {
                    eng.converter.flush()
                }
            }
            service.commitText(c.toChar().toString(), 1)
            return true
        }

        processKey(c)
        return true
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
