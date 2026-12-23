package io.github.kachaya.skk

import io.github.kachaya.keyboard.ShortcutAction

/**
 * 画面キーボードおよび物理キーボードからの操作を表す抽象キーアクション。
 *
 * IME 内部（InputService / SKK Engine）での実行単位となるドメインモデルです。
 */
sealed interface KeyAction {

    // 文字入力アクション
    data class InputChar(val text: String, val isShift: Boolean = false) : KeyAction
    data class KanaInput(val char: String) : KeyAction

    // 削除・クリアアクション
    data object Backspace : KeyAction
    data object DeleteForward : KeyAction
    data object DeleteSelectedCandidate : KeyAction

    // 移動・入力補助アクション
    data object SpaceOrConvert : KeyAction
    data object FullWidthSpace : KeyAction
    data class Commit(val isShift: Boolean = false) : KeyAction
    data object Escape : KeyAction
    data class Tab(val isShift: Boolean = false) : KeyAction

    // かな・カナ・英数変換決定アクション
    data object CommitHiragana : KeyAction
    data object CommitKatakana : KeyAction
    data object CommitHankakuKatakana : KeyAction
    data object CommitZenkakuAlphanumeric : KeyAction
    data object CommitHankakuAlphanumeric : KeyAction

    // モード切替・トグルアクション
    data object ToggleLanguageMode : KeyAction
    data object KanaMode : KeyAction
    data object EisuMode : KeyAction
    data object KatakanaHiraganaToggle : KeyAction
    data object ToggleEmojiPalette : KeyAction
    data object ToggleSymbolPalette : KeyAction
    data object ToggleCandidateExpand : KeyAction
    data object Reconvert : KeyAction
    data object NikoToggle : KeyAction
    data object NikoToggleLanguageMode : KeyAction

    // クリップボード・テキスト選択アクション
    data object SelectAll : KeyAction
    data object Undo : KeyAction
    data object Cut : KeyAction
    data object Copy : KeyAction
    data object Paste : KeyAction

    // カーソル移動アクション
    data class MoveLeft(val isShift: Boolean = false) : KeyAction
    data class MoveRight(val isShift: Boolean = false) : KeyAction
    data class MoveUp(val isShift: Boolean = false) : KeyAction
    data class MoveDown(val isShift: Boolean = false) : KeyAction
    data object MoveHome : KeyAction
    data object MoveEnd : KeyAction
    data object PageUp : KeyAction
    data object PageDown : KeyAction

    // Ctrl ショートカットアクション
    data class CtrlShortcut(val keyCode: Int) : KeyAction

    // 定義済みショートカット直接実行
    data class Shortcut(val action: ShortcutAction) : KeyAction

    // 直接コミットアクション
    data class DirectCommit(val text: String) : KeyAction

    // UI / コマンドアクション
    data object LaunchSettings : KeyAction
    data object ShowStrokeHelp : KeyAction
}
