package io.github.kachaya.skk.keyboard

/**
 * キーボードの修飾キー（Shift, Ctrl, Sym 等）の状態を保持するクラスです。
 *
 * @param shifted Shift キーが一時的に押されている（または 1 文字分有効な）状態
 * @param shiftLocked Shift キーがロックされている（常時大文字入力）状態
 * @param control Control キーが有効な状態
 * @param symbol 記号入力レイアウトが有効な状態
 * @param symbolLocked 記号入力レイアウトがロックされている状態
 * @param modeText 現在の SKK 入力モードを示すテキスト（「あ」「ア」等）
 * @param modeIconResId 現在の SKK 入力モードを示すアイコンのリソース ID
 */
class KeyboardState(
    /** Shift キーが一時的に押されている（または 1 文字分有効な）状態。 */
    @JvmField val shifted: Boolean,
    /** Shift キーがロックされている（常時大文字入力）状態。 */
    @JvmField val shiftLocked: Boolean,
    /** Control キーが有効な状態。 */
    @JvmField val control: Boolean,
    /** 記号入力レイアウトが有効な状態。 */
    @JvmField val symbol: Boolean,
    /** 記号入力レイアウトがロックされている状態。 */
    @JvmField val symbolLocked: Boolean,
    /** 現在の SKK 入力モードを示すテキスト（「あ」「ア」等）。 */
    @JvmField val modeText: String?,
    /** 現在の SKK 入力モードを示すアイコンのリソース ID。 */
    @JvmField val modeIconResId: Int
)
