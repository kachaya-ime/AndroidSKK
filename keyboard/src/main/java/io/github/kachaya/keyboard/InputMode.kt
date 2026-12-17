package io.github.kachaya.keyboard

/**
 * ソフトウェアキーボードの入力文字種別モード。
 */
enum class InputMode {
    HIRAGANA,      // かな (日本語かな)
    ALPHANUMERIC,  // 英数 (半角英数)
    NUMERIC,       // 数字専用
    SYMBOL         // 記号
}
