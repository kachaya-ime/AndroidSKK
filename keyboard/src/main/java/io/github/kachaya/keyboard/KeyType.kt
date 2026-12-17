package io.github.kachaya.keyboard

/**
 * キーボードボタンの種別を定義する列挙型 (文字キーかそれ以外の機能キーか)
 */
enum class KeyType {
    CHARACTER,     // 通常の文字入力
    BACKSPACE,     // バックスペース (カーソル左削除)
    DELETE,        // デリート (カーソル右削除)
    SPACE,         // スペース
    ENTER,         // Enter
    SHIFT,         // シフト面切り替え
    SYMBOL,        // 記号面へ移動
    NORMAL,        // NORMAL面へ移動
    LANG,          // 日英トグル (A / あ)
    EMOJI,         // 絵文字パレット
    DPAD_LEFT,     // カーソル左
    DPAD_RIGHT,    // カーソル右
    DPAD_UP,       // カーソル上
    DPAD_DOWN,     // カーソル下
    CTRL,          // Ctrlキー
    ESC,           // Escapeキー
    TAB,           // Tabキー
    KATAKANA,      // カタカナキー
    GAP,           // 行の隙間・余白スペーサー
    NIKO_LANG,     // ニコ用3段階トグル (あ1)
    NIKO_KEY_0,    // ニコタッチ 0キー (0わ)
    NIKO_KEY_1,    // ニコタッチ 1キー
    NIKO_KEY_2,    // ニコタッチ 2キー
    NIKO_KEY_3,    // ニコタッチ 3キー
    NIKO_KEY_4,    // ニコタッチ 4キー
    NIKO_KEY_5,    // ニコタッチ 5キー
    NIKO_KEY_6,    // ニコタッチ 6キー
    NIKO_KEY_7,    // ニコタッチ 7キー
    NIKO_KEY_8,    // ニコタッチ 8キー
    NIKO_KEY_9,    // ニコタッチ 9キー
    KEY_STAR,      // * (STAR) キー (濁・小)
    KEY_POUND,     // # (POUND) キー (確定)
    NIKO_GUIDE_CHAR, // ニコタッチ2打目ガイド文字キー
    NIKO_CANCEL,     // ニコタッチ1打目画面に戻るキー
    NIKO_BACKSPACE,  // ニコタッチ2打目バックスペースキー
    NIKO_TOGGLE,     // ニコタッチ濁音/小文字トグルキー (*)
    NIKO_INPUT_STAR, // ニコタッチ *入力キー
    NIKO_INPUT_POUND,// ニコタッチ #入力キー
    NIKO_SYMBOL_PALETTE; // ニコタッチ記号パレット呼び出しキー (#)

    val isNikoKey: Boolean
        get() = this in NIKO_KEY_0..NIKO_KEY_9

    val nikoKeyIndex: Int?
        get() = when (this) {
            NIKO_KEY_0 -> 0
            NIKO_KEY_1 -> 1
            NIKO_KEY_2 -> 2
            NIKO_KEY_3 -> 3
            NIKO_KEY_4 -> 4
            NIKO_KEY_5 -> 5
            NIKO_KEY_6 -> 6
            NIKO_KEY_7 -> 7
            NIKO_KEY_8 -> 8
            NIKO_KEY_9 -> 9
            else -> null
        }
}
