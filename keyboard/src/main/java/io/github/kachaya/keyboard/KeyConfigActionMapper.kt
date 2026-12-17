package io.github.kachaya.keyboard

import android.view.KeyEvent

/**
 * 従来の [KeyConfig] から新しい [KeyAction] への変換マッピングを行うオブジェクト。
 * 画面キーボードの旧レイアウト資産を活用しつつ、KeyAction 統一アーキテクチャへと繋ぎます。
 */
object KeyConfigActionMapper {

    /**
     * KeyConfig と現在の修飾キー状態から [KeyAction] を生成します。
     */
    fun map(
        config: KeyConfig,
        keyboardView: KeyboardView?,
        isControl: Boolean = false,
        isShifted: Boolean = false
    ): KeyAction? {
        if (config.code != KeyConfig.CODE_NONE) {
            return when (config.code) {
                KeyConfig.CODE_TAB -> if (isControl) KeyAction.CtrlShortcut(KeyEvent.KEYCODE_TAB) else KeyAction.Tab(isShifted)
                KeyConfig.CODE_ESC -> KeyAction.Escape
                KeyConfig.CODE_LEFT -> KeyAction.MoveLeft(isShifted)
                KeyConfig.CODE_RIGHT -> KeyAction.MoveRight(isShifted)
                KeyConfig.CODE_UP -> KeyAction.MoveUp(isShifted)
                KeyConfig.CODE_DOWN -> KeyAction.MoveDown(isShifted)
                KeyConfig.CODE_BACKSPACE -> if (isControl) KeyAction.CtrlShortcut(KeyEvent.KEYCODE_DEL) else KeyAction.Backspace
                KeyConfig.CODE_ENTER -> if (isControl) KeyAction.CtrlShortcut(KeyEvent.KEYCODE_ENTER) else KeyAction.Commit(false)
                KeyConfig.CODE_SPACE -> if (isControl) KeyAction.CtrlShortcut(KeyEvent.KEYCODE_SPACE) else KeyAction.SpaceOrConvert
                else -> null
            }
        }

        val key = config.label
        if (key.isEmpty()) return null

        return if (key.length == 1) {
            if (isControl) {
                val keyCode = getKeyCode(key[0])
                if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
                    KeyAction.CtrlShortcut(keyCode)
                } else null
            } else {
                KeyAction.InputChar(key, isShifted)
            }
        } else {
            KeyAction.DirectCommit(key)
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

    fun mapKeyTypeToCode(type: KeyType): Int = when (type) {
        KeyType.SHIFT -> KeyConfig.CODE_SHIFT
        KeyType.CTRL -> KeyConfig.CODE_CTRL
        KeyType.SYMBOL -> KeyConfig.CODE_SYM
        KeyType.NORMAL -> KeyConfig.CODE_ABC
        KeyType.ENTER -> KeyConfig.CODE_ENTER
        KeyType.BACKSPACE -> KeyConfig.CODE_BACKSPACE
        KeyType.SPACE -> KeyConfig.CODE_SPACE
        KeyType.TAB -> KeyConfig.CODE_TAB
        KeyType.ESC -> KeyConfig.CODE_ESC
        KeyType.DPAD_LEFT -> KeyConfig.CODE_LEFT
        KeyType.DPAD_RIGHT -> KeyConfig.CODE_RIGHT
        KeyType.DPAD_UP -> KeyConfig.CODE_UP
        KeyType.DPAD_DOWN -> KeyConfig.CODE_DOWN
        KeyType.GAP -> KeyConfig.CODE_GAP
        else -> KeyConfig.CODE_NONE
    }

    fun mapCodeToKeyType(code: Int): KeyType = when (code) {
        KeyConfig.CODE_SHIFT -> KeyType.SHIFT
        KeyConfig.CODE_CTRL -> KeyType.CTRL
        KeyConfig.CODE_SYM -> KeyType.SYMBOL
        KeyConfig.CODE_ABC -> KeyType.NORMAL
        KeyConfig.CODE_ENTER -> KeyType.ENTER
        KeyConfig.CODE_BACKSPACE -> KeyType.BACKSPACE
        KeyConfig.CODE_SPACE -> KeyType.SPACE
        KeyConfig.CODE_TAB -> KeyType.TAB
        KeyConfig.CODE_ESC -> KeyType.ESC
        KeyConfig.CODE_LEFT -> KeyType.DPAD_LEFT
        KeyConfig.CODE_RIGHT -> KeyType.DPAD_RIGHT
        KeyConfig.CODE_UP -> KeyType.DPAD_UP
        KeyConfig.CODE_DOWN -> KeyType.DPAD_DOWN
        KeyConfig.CODE_GAP -> KeyType.GAP
        else -> KeyType.CHARACTER
    }
}
