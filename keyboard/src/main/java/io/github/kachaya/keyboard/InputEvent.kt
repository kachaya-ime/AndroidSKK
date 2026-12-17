package io.github.kachaya.keyboard



/**
 * 物理キーボードおよび画面キーボードからの入力を統一的に扱うイベントの基底型です。
 *
 * 入力元（ハードウェア打鍵、ソフトウェアタップ、ストローク、マクロ等）に関わらず、
 * エンジンおよびディスパッチャはこの [InputEvent] を通して処理を行います。
 */
sealed interface InputEvent {

    /**
     * 文字または Unicode コードポイントの直接入力イベント。
     *
     * @property code 入力された Unicode コードポイント (例: 'a'.code)
     */
    data class Character(val code: Int) : InputEvent {
        constructor(char: Char) : this(char.code)
    }

    /**
     * 機能キー（Backspace, Enter, Tab, 方向キー, Escape 等）の入力イベント。
     *
     * @property keyCode [android.view.KeyEvent] のキーコード (例: KEYCODE_DEL, KEYCODE_ENTER)
     * @property isShifted Shift キー（または SandS）が押下されているかどうか
     */
    data class FunctionalKey(
        val keyCode: Int,
        val isShifted: Boolean = false,
    ) : InputEvent

    /**
     * Ctrl キーと組み合わせたショートカットキー入力イベント。
     *
     * @property keyCode [android.view.KeyEvent] のキーコード (例: KEYCODE_J, KEYCODE_G)
     */
    data class ControlKey(val keyCode: Int) : InputEvent

    /**
     * 定義済みのショートカットアクションを直接指定するイベント。
     *
     * @property action 実行する [ShortcutAction]
     */
    data class Shortcut(val action: ShortcutAction) : InputEvent

    /**
     * 絵文字や定型文などの文字列をエディタへ直接コミットするイベント。
     *
     * @property text コミットする文字列
     */
    data class Text(val text: String) : InputEvent

    /**
     * IME または UI 制御用の独自コマンドイベント。
     *
     * @property command 実行する [CommandType]
     */
    data class Command(val command: CommandType) : InputEvent

    /**
     * 独自コマンドの種類。
     */
    enum class CommandType {
        TOGGLE_EN_JP,
        TO_ASCII_MODE,
        TO_HIRAGANA_MODE,
        TOGGLE_EMOJI_PICKER,
        LAUNCH_SETTINGS,
        SHOW_STROKE_HELP
    }
}
