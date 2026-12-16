package io.github.kachaya.skk.engine

import android.view.KeyEvent

/**
 * 全角カタカナモードを管理するクラスです。
 *
 * ローマ字入力を受け取り、全角のカタカナへと変換を行います。
 * 確定済みのテキストや辞書からの候補を全角カタカナへ変換する振る舞いを持ちます。
 */
enum class SKKModeFullKatakana : SKKMode {
    /** シングルトンインスタンス。 */
    INSTANCE;

    /**
     * キー入力をローマ字かな変換エンジンへ渡します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param code    入力されたキーの Unicode コードポイント
     */
    override fun processKey(context: SKKEngine, code: Int) {
        context.processRomaji(code)
    }

    /**
     * Ctrlキー入力を処理します。割り当てられた CtrlAction に応じて各種アクションを実行します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param action  割り当てられている CtrlAction
     * @return イベントを消費した場合は true
     */
    override fun processShortcutAction(context: SKKEngine, action: ShortcutAction): Boolean {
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
     * 与えられたテキストを全角カタカナへ変換します。
     *
     * @param text 変換対象のテキスト
     * @return 全角カタカナへ変換された CharSequence
     */
    override fun convertText(text: CharSequence): CharSequence {
        return RomajiConverter.toWideKatakana(text)
    }

    /**
     * カタカナモードからのトグル先を取得します。
     * 半角カタカナの使用設定が有効な場合は半角カタカナへ、無効な場合はひらがなへ遷移します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 遷移先の [SKKMode]
     */
    override fun getToggledKanaMode(context: SKKEngine): SKKMode {
        return if (context.useJisx0201Kana()) {
            SKKModeHalfKatakana.INSTANCE
        } else {
            SKKModeFullHiragana.INSTANCE
        }
    }

    /**
     * カタカナモード有効時に表示するアイコンの種類を取得します。
     *
     * @return [SKKIcon.FULL_KATAKANA]
     */
    override fun getIcon(): SKKIcon = SKKIcon.FULL_KATAKANA

    /**
     * モード切替時に表示するツールチップ文字列を取得します。
     *
     * @return "ア"
     */
    override fun getText(): String = "ア"
}
