package io.github.kachaya.skk.engine

import android.view.KeyEvent

/**
 * SKK の「入力モード」の振る舞いを定義するインターフェースです。
 *
 * 入力モード（ひらがな、カタカナ、英数、全角英数）に応じた文字変換のロジック、
 * モード固有のアイコン表示、およびツールチップテキストの提供を Strategy パターンで管理します。
 */
sealed interface SKKMode {
    /** このモードが有効な時に表示するアイコンの種類。 */
    val icon: SKKIcon

    /** モード切替時にツールチップ（カーソル付近の表示）として出す代表文字。 */
    val text: String?

    /**
     * 指定されたキーコードを現在のモードの規則に従って処理します。
     *
     * @param context SKK エンジンのコンテキスト
     * @param code 入力されたキーの Unicode コードポイント
     */
    fun processKey(context: SKKEngine, code: Int)

    /**
     * ショートカットキーアクション（CtrlやShift等）を、現在のモードに従って処理します。
     *
     * @param context SKK エンジンのコンテキスト
     * @param action  割り当てられている ShortcutAction
     * @return イベントを消費した場合は true
     */
    fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean = when (action) {
        ShortcutAction.KANA_KEY -> {
            context.handleKanaKey()
            true
        }
        ShortcutAction.TOGGLE_EN_JP -> {
            context.toggleEnglishJapanese()
            true
        }
        ShortcutAction.LAUNCH_SETTINGS -> {
            context.launchSettings()
            true
        }
        ShortcutAction.OPEN_EMOJI -> {
            context.openEmojiPicker()
            true
        }
        ShortcutAction.INSERT_NEWLINE -> {
            if (context.isComposing) {
                context.handleEnter()
            }
            context.sendShiftEnter()
            true
        }
        ShortcutAction.CURSOR_UP -> {
            context.sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP)
            true
        }
        ShortcutAction.CURSOR_DOWN -> {
            context.sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN)
            true
        }
        ShortcutAction.CURSOR_LEFT -> {
            context.sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
            true
        }
        ShortcutAction.CURSOR_RIGHT -> {
            context.sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT)
            true
        }
        ShortcutAction.FORWARD_DELETE -> {
            context.sendDownUpKeyEvents(KeyEvent.KEYCODE_FORWARD_DEL)
            true
        }
        ShortcutAction.DELETE_CHAR -> {
            if (!context.handleBackspace()) {
                context.sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            }
            true
        }
        ShortcutAction.LINE_START -> {
            context.sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_HOME)
            true
        }
        ShortcutAction.LINE_END -> {
            context.sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_END)
            true
        }
        ShortcutAction.KILL_LINE -> context.handleKillLine()
        ShortcutAction.KILL_LINE_BACKWARD -> context.handleKillLineBackward()
        ShortcutAction.KILL_WORD_BACKWARD -> context.handleKillWordBackward()
        else -> false
    }

    /**
     * 与えられたテキストを、現在のモードの性質に合わせて最終変換（半角化、全角化等）します。
     *
     * @param text 変換対象の文字列
     * @return 変換後の文字列
     */
    fun convertText(text: CharSequence): CharSequence

    /**
     * かなモード（ひらがなとカタカナ）を交互に切り替える際の、遷移先となるモードを取得します。
     *
     * @param context SKK エンジンのコンテキスト
     * @return 遷移先の SKKMode インスタンス
     */
    fun getToggledKanaMode(context: SKKEngine): SKKMode?
}
