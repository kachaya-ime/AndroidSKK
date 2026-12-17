package io.github.kachaya.keyboard

import android.view.KeyEvent

/**
 * 物理キーボードからの Android [KeyEvent] を解釈し、共通の [KeyAction] に変換する汎用ハンドラ。
 *
 * 画面キーボードと同様に「KeyAction を発行する入力ソース」として物理キーボードを抽象化します。
 * SandS (Space and Shift)、Ctrl ショートカット、ファンクションキー、Unicode 文字入力を一元処理します。
 */
class HardwareKeyboardHandler(
    /** SandS (Space and Shift) 機能を有効にするかどうか */
    var isSandSEnabled: Boolean = false,

    /**
     * IME 固有の先行キーインターセプター。
     * 英語/日本語切り替えキーや特殊キーなど、汎用変換の前に処理したい [KeyAction] を返します。
     * null を返した場合は通常のキー変換処理が行われます。
     */
    var keyInterceptor: ((KeyEvent) -> KeyAction?)? = null
) {
    /** SandS: スペースキーが現在押下中かどうか */
    var isSpacePressed: Boolean = false
        private set

    /** SandS: スペースキー押下中に他のキーが打鍵されたか（Shiftとして消費されたか） */
    var isSandSUsed: Boolean = false
        private set

    /** Enter キーが消費されたかどうか（KeyUp での誤送信防止用フラグ） */
    var isEnterConsumed: Boolean = false

    /**
     * キーダウンイベントを解釈し、対応する [KeyAction] を [onAction] コールバック経由で通知します。
     *
     * @param event キーイベント
     * @param onAction 生成された [KeyAction] を受け取るコールバック。消費した場合は true を返す。
     * @return イベントが処理・消費された場合は true
     */
    fun onKeyDown(event: KeyEvent, onAction: (KeyAction) -> Boolean): Boolean {
        // 1. IME 固有の先行インターセプターチェック
        keyInterceptor?.invoke(event)?.let { action ->
            if (isSandSEnabled && isSpacePressed) {
                isSandSUsed = true
            }
            if (onAction(action)) {
                return true
            }
        }

        val keyCode = event.keyCode
        val isCtrl = event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_ON) != 0

        // 2. Ctrl ショートカット処理
        if (isCtrl) {
            when (keyCode) {
                KeyEvent.KEYCODE_DEL -> return onAction(KeyAction.Backspace)
                KeyEvent.KEYCODE_SPACE -> return false // 通常はシステム/IME切替に委ねる
                else -> {
                    val action = KeyAction.CtrlShortcut(keyCode)
                    if (onAction(action)) {
                        return true
                    }
                }
            }
        }

        // 3. Shift 状態の判定（SandS 考慮）
        var isShift = event.isShiftPressed || (event.metaState and KeyEvent.META_SHIFT_ON) != 0
        if (isSandSEnabled && isSpacePressed && keyCode != KeyEvent.KEYCODE_SPACE) {
            isShift = true
            isSandSUsed = true
        }

        // 4. 特殊機能キーの変換
        val standardAction: KeyAction? = when (keyCode) {
            KeyEvent.KEYCODE_ESCAPE -> KeyAction.Escape
            KeyEvent.KEYCODE_DEL -> KeyAction.Backspace
            KeyEvent.KEYCODE_FORWARD_DEL -> KeyAction.DeleteForward
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                isEnterConsumed = true
                KeyAction.Commit(isShift = isShift)
            }
            KeyEvent.KEYCODE_TAB -> KeyAction.Tab(isShift = isShift)
            KeyEvent.KEYCODE_DPAD_LEFT -> KeyAction.MoveLeft(isShift = isShift)
            KeyEvent.KEYCODE_DPAD_RIGHT -> KeyAction.MoveRight(isShift = isShift)
            KeyEvent.KEYCODE_DPAD_UP -> KeyAction.MoveUp(isShift = isShift)
            KeyEvent.KEYCODE_DPAD_DOWN -> KeyAction.MoveDown(isShift = isShift)
            KeyEvent.KEYCODE_SPACE -> {
                if (isSandSEnabled) {
                    isSpacePressed = true
                    return true
                } else {
                    if (isShift) KeyAction.FullWidthSpace else KeyAction.SpaceOrConvert
                }
            }
            else -> null
        }

        if (standardAction != null) {
            return onAction(standardAction)
        }

        // 5. 通常の Unicode 文字入力の変換
        var metaState = event.metaState
        if (isShift) {
            metaState = metaState or KeyEvent.META_SHIFT_ON
        }
        val unicode = event.getUnicodeChar(metaState)
        if (unicode != 0) {
            val charStr = String(Character.toChars(unicode))
            val charAction = KeyAction.InputChar(charStr, isShift = isShift)
            return onAction(charAction)
        }

        return false
    }

    /**
     * キーアップイベントを解釈・処理します。
     * 主に SandS のスペースキー解放判定（Shiftとして使われなかった場合に空白を入力）を担当します。
     *
     * @param event キーイベント
     * @param onAction 生成された [KeyAction] を受け取るコールバック
     * @return イベントが処理・消費された場合は true
     */
    fun onKeyUp(event: KeyEvent, onAction: (KeyAction) -> Boolean): Boolean {
        val keyCode = event.keyCode

        if (keyCode == KeyEvent.KEYCODE_SPACE) {
            val isCtrl = event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_ON) != 0
            if (isCtrl) return false

            if (isSandSEnabled) {
                isSpacePressed = false
                val wasUsedAsShift = isSandSUsed
                isSandSUsed = false

                // Shift 修飾として使われていなければ、スペースキーとして発火
                if (!wasUsedAsShift) {
                    return onAction(KeyAction.SpaceOrConvert)
                }
                return true
            }
        }

        if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (isEnterConsumed) {
                isEnterConsumed = false
                return true
            }
        }

        return false
    }

    /**
     * 状態をリセットします（入力フォーカスが外れた場合など）。
     */
    fun reset() {
        isSpacePressed = false
        isSandSUsed = false
        isEnterConsumed = false
    }
}
