package io.github.kachaya.skk.engine

import android.view.KeyEvent

/**
 * 半角英数モード（ASCII）を管理するクラスです。
 *
 * キー入力を受け取り、半角のアルファベットや記号として直接入力（確定）を行います。
 * SKKMode インターフェースにおける標準的な直接入力の振る舞いを実装しています。
 */
enum class SKKModeHalfLatin : SKKMode {
    /** シングルトンインスタンス。 */
    INSTANCE;

    /**
     * キー入力を直接コミットします。
     *
     * @param context SKKエンジンのコンテキスト
     * @param code    入力されたキーの Unicode コードポイント
     */
    override fun processKey(context: SKKEngine, code: Int) {
        val text = String(Character.toChars(code))
        context.commitTextSKK(convertText(text), 1)
    }

    /**
     * Ctrlキー入力を処理します。割り当てられた CtrlAction に応じて各種アクションを実行します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param action  割り当てられている CtrlAction
     * @return イベントを消費した場合は true
     */
    override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean {
        // 半角英数モードでは常にカーソル移動を処理する。
        // （バッファがある場合にこれを阻止するかどうかは、State 側の責務とする）
        return when (action) {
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
                if (context.hasComposing()) {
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
    }

    /**
     * 与えられたテキストを変換せずにそのまま返します（半角英数）。
     *
     * @param text 変換対象の CharSequence
     * @return そのままの CharSequence
     */
    override fun convertText(text: CharSequence): CharSequence = text

    /**
     * 半角英数モードはトグル対象のかなモードを持ちません。
     *
     * @param context SKKエンジンのコンテキスト
     * @return null
     */
    override fun getToggledKanaMode(context: SKKEngine): SKKMode? = null

    /**
     * 半角英数モード有効時に表示するアイコンの種類を取得します。
     *
     * @return [SKKIcon.NONE]
     */
    override fun getIcon(): SKKIcon = SKKIcon.NONE

    /**
     * モード切替時に表示するツールチップ文字列を取得します。
     *
     * @return "■"
     */
    override fun getText(): String = "ab"
}
