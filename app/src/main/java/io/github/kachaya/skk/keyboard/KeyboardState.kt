package io.github.kachaya.skk.keyboard

/**
 * キーボードの修飾キー（Shift, Ctrl, Sym 等）の状態を保持するクラスです。
 *
 * @property shifted Shift キーが一時的に押されている（または 1 文字分有効な）状態
 * @property shiftLocked Shift キーがロックされている（常時大文字入力）状態
 * @property control Control キーが有効な状態
 * @property symbol 記号入力レイアウトが有効な状態
 * @property symbolLocked 記号入力レイアウトがロックされている状態
 * @property modeText 現在の SKK 入力モードを示すテキスト（「あ」「ア」等）
 * @property modeIconResId 現在の SKK 入力モードを示すアイコンのリソース ID
 */
data class KeyboardState(
    val shifted: Boolean = false,
    val shiftLocked: Boolean = false,
    val control: Boolean = false,
    val symbol: Boolean = false,
    val symbolLocked: Boolean = false,
    val modeText: String? = null,
    val modeIconResId: Int = 0
)
