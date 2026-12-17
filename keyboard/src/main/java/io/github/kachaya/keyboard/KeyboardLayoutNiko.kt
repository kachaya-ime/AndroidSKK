package io.github.kachaya.keyboard

import android.content.Context
import android.view.KeyEvent
import android.view.View

/**
 * ニコタッチ入力（12キー・2タッチ入力）のキーレイアウト定義、
 * 文字マッピングテーブル、および [KeyboardLayoutProvider] 実装を提供するオブジェクトです。
 */
object KeyboardLayoutNiko : KeyboardLayoutProvider {

    override val layoutId: String = "niko"
    override val displayName: String = "ニコタッチ (12キー)"
    override val rowCount: Int = 4

    private var activeKeyboardView: NikoKeyboardView? = null

    override fun createContainer(
        context: Context,
        rowHeight: Int,
        onAction: (KeyAction) -> Unit
    ): View {
        return NikoKeyboardView(context).apply {
            this.rowHeight = rowHeight
            this.onAction = onAction
            activeKeyboardView = this
        }
    }

    override fun updateState(state: KeyboardState) {
        activeKeyboardView?.updateState(state)
    }

    // ---------------------------------------------------------------------------------------------
    // Region: Niko Touch Tables & Character Toggling
    // ---------------------------------------------------------------------------------------------

    val NIKO_TOUCH_TABLE: Map<Int, List<String>> = mapOf(
        1 to listOf("あ", "い", "う", "え", "お", ".", "-", "@", "_", "1"),
        2 to listOf("か", "き", "く", "け", "こ", "[", "a", "b", "c", "2"),
        3 to listOf("さ", "し", "す", "せ", "そ", "]", "d", "e", "f", "3"),
        4 to listOf("た", "ち", "つ", "て", "と", "っ", "g", "h", "i", "4"),
        5 to listOf("な", "に", "ぬ", "ね", "の", "(", "j", "k", "l", "5"),
        6 to listOf("は", "ひ", "ふ", "へ", "ほ", ")", "m", "n", "o", "6"),
        7 to listOf("ま", "み", "む", "め", "も", "p", "q", "r", "s", "7"),
        8 to listOf("や", "ゆ", "よ", "ゃ", "ゅ", "ょ", "t", "u", "v", "8"),
        9 to listOf("ら", "り", "る", "れ", "ろ", "w", "x", "y", "z", "9"),
        0 to listOf("わ", "を", "ん", "、", "。", "ー", "・", "！", "？", "0")
    )

    val TOGGLE_MAP: Map<String, String> = mapOf(
        "あ" to "ぁ", "ぁ" to "あ",
        "い" to "ぃ", "ぃ" to "い",
        "う" to "ぅ", "ぅ" to "ゔ", "ゔ" to "う",
        "え" to "ぇ", "ぇ" to "え",
        "お" to "ぉ", "ぉ" to "お",

        "か" to "が", "が" to "か",
        "き" to "ぎ", "ぎ" to "き",
        "く" to "ぐ", "ぐ" to "く",
        "け" to "げ", "げ" to "け",
        "こ" to "ご", "ご" to "こ",

        "さ" to "ざ", "ざ" to "さ",
        "し" to "じ", "じ" to "し",
        "す" to "ず", "ず" to "す",
        "せ" to "ぜ", "ぜ" to "せ",
        "そ" to "ぞ", "ぞ" to "そ",

        "た" to "だ", "だ" to "た",
        "ち" to "ぢ", "ぢ" to "ち",
        "つ" to "っ", "っ" to "づ", "づ" to "つ",
        "て" to "で", "で" to "て",
        "と" to "ど", "ど" to "と",

        "は" to "ば", "ば" to "ぱ", "ぱ" to "は",
        "ひ" to "び", "び" to "ぴ", "ぴ" to "ひ",
        "ふ" to "ぶ", "ぶ" to "ぷ", "ぷ" to "ふ",
        "へ" to "べ", "べ" to "ぺ", "ぺ" to "へ",
        "ほ" to "ぼ", "ぼ" to "ぽ", "ぽ" to "ほ",

        "や" to "ゃ", "ゃ" to "や",
        "ゆ" to "ゅ", "ゅ" to "ゆ",
        "よ" to "ょ", "ょ" to "よ",
        "わ" to "ゎ", "ゎ" to "わ"
    )

    fun getRowGuideChars(rowKey: Int): List<String>? = NIKO_TOUCH_TABLE[rowKey]

    fun keyCodeToNikoKeyIndex(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_0 -> 0
        KeyEvent.KEYCODE_1 -> 1
        KeyEvent.KEYCODE_2 -> 2
        KeyEvent.KEYCODE_3 -> 3
        KeyEvent.KEYCODE_4 -> 4
        KeyEvent.KEYCODE_5 -> 5
        KeyEvent.KEYCODE_6 -> 6
        KeyEvent.KEYCODE_7 -> 7
        KeyEvent.KEYCODE_8 -> 8
        KeyEvent.KEYCODE_9 -> 9
        else -> null
    }

    fun isDirectCommit(charText: String): Boolean {
        if (charText == " ") return true
        val c = charText.firstOrNull() ?: return false
        return (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') ||
                c == '.' || c == '-' || c == '@' || c == '_' ||
                (c in '!'..'~') ||
                (c in "、。・？！")
    }

    fun toggleChar(input: String): String = TOGGLE_MAP[input] ?: input

    // ---------------------------------------------------------------------------------------------
    // Region: Layout Specifications (1st Stage, 2nd Stage, Numeric, Symbol)
    // ---------------------------------------------------------------------------------------------

    fun getLayoutSpec(hasInput: Boolean = true, isHiragana: Boolean = true): List<List<KeySpec>> {
        val chunkOrEmoji = KeySpec("😊", KeyType.EMOJI, R.drawable.kb_ic_emoji_emotions_24)
        val starKey = if (isHiragana) {
            KeySpec(text = "", type = KeyType.NIKO_TOGGLE, subText = "゛゜", subText2 = "大⇔小")
        } else {
            KeySpec("*", KeyType.NIKO_INPUT_STAR)
        }
        val poundKey = if (isHiragana) {
            KeySpec("@!?", KeyType.NIKO_SYMBOL_PALETTE)
        } else {
            KeySpec("#", KeyType.NIKO_INPUT_POUND)
        }
        return listOf(
            listOf(
                KeySpec("Esc", KeyType.ESC),
                KeySpec("あ", KeyType.NIKO_KEY_1, subText = "1", subText2 = "@"),
                KeySpec("か", KeyType.NIKO_KEY_2, subText = "2", subText2 = "ABC"),
                KeySpec("さ", KeyType.NIKO_KEY_3, subText = "3", subText2 = "DEF"),
                KeySpec("⌫", KeyType.BACKSPACE, repeatable = true)
            ),
            listOf(
                KeySpec("◀", KeyType.DPAD_LEFT, repeatable = true),
                KeySpec("た", KeyType.NIKO_KEY_4, subText = "4", subText2 = "GHI"),
                KeySpec("な", KeyType.NIKO_KEY_5, subText = "5", subText2 = "JKL"),
                KeySpec("は", KeyType.NIKO_KEY_6, subText = "6", subText2 = "MNO"),
                KeySpec("▶", KeyType.DPAD_RIGHT, repeatable = true)
            ),
            listOf(
                chunkOrEmoji,
                KeySpec("ま", KeyType.NIKO_KEY_7, subText = "7", subText2 = "PQRS"),
                KeySpec("や", KeyType.NIKO_KEY_8, subText = "8", subText2 = "TUV"),
                KeySpec("ら", KeyType.NIKO_KEY_9, subText = "9", subText2 = "WXYZ"),
                KeySpec("⌴", KeyType.SPACE)
            ),
            listOf(
                KeySpec("あ1", KeyType.NIKO_LANG),
                starKey,
                KeySpec("わ", KeyType.NIKO_KEY_0, subText = "0", subText2 = "をん"),
                poundKey,
                KeySpec("⏎", KeyType.ENTER)
            )
        )
    }

    fun getSecondStageLayoutSpec(rowKey: Int, isHiragana: Boolean = true): List<List<KeySpec>> {
        val guideChars = getRowGuideChars(rowKey) ?: listOf("", "", "", "", "", "", "", "", "", "")
        val starKey = if (isHiragana) {
            KeySpec(text = "", type = KeyType.NIKO_TOGGLE, subText = "゛゜", subText2 = "大⇔小")
        } else {
            KeySpec("*", KeyType.NIKO_INPUT_STAR)
        }
        val poundKey = if (isHiragana) {
            KeySpec("@!?", KeyType.NIKO_SYMBOL_PALETTE)
        } else {
            KeySpec("#", KeyType.NIKO_INPUT_POUND)
        }
        return listOf(
            listOf(
                KeySpec("戻る", KeyType.NIKO_CANCEL),
                KeySpec(guideChars.getOrElse(0) { "" }, KeyType.NIKO_GUIDE_CHAR),
                KeySpec(guideChars.getOrElse(1) { "" }, KeyType.NIKO_GUIDE_CHAR),
                KeySpec(guideChars.getOrElse(2) { "" }, KeyType.NIKO_GUIDE_CHAR),
                KeySpec("⌫", KeyType.NIKO_BACKSPACE, repeatable = true)
            ),
            listOf(
                KeySpec("◀", KeyType.DPAD_LEFT, repeatable = true),
                KeySpec(guideChars.getOrElse(3) { "" }, KeyType.NIKO_GUIDE_CHAR),
                KeySpec(guideChars.getOrElse(4) { "" }, KeyType.NIKO_GUIDE_CHAR),
                KeySpec(guideChars.getOrElse(5) { "" }, KeyType.NIKO_GUIDE_CHAR),
                KeySpec("▶", KeyType.DPAD_RIGHT, repeatable = true)
            ),
            listOf(
                KeySpec("😊", KeyType.EMOJI, R.drawable.kb_ic_emoji_emotions_24),
                KeySpec(guideChars.getOrElse(6) { "" }, KeyType.NIKO_GUIDE_CHAR),
                KeySpec(guideChars.getOrElse(7) { "" }, KeyType.NIKO_GUIDE_CHAR),
                KeySpec(guideChars.getOrElse(8) { "" }, KeyType.NIKO_GUIDE_CHAR),
                KeySpec("⌴", KeyType.SPACE)
            ),
            listOf(
                KeySpec("あ1", KeyType.NIKO_LANG),
                starKey,
                KeySpec(guideChars.getOrElse(9) { "" }, KeyType.NIKO_GUIDE_CHAR),
                poundKey,
                KeySpec("⏎", KeyType.ENTER)
            )
        )
    }

    fun getNumericLayoutSpec(hasInput: Boolean = true): List<List<KeySpec>> {
        val chunkOrEmoji = KeySpec("😊", KeyType.EMOJI, R.drawable.kb_ic_emoji_emotions_24)
        return listOf(
            listOf(
                KeySpec("Esc", KeyType.ESC),
                KeySpec("1", KeyType.NIKO_KEY_1),
                KeySpec("2", KeyType.NIKO_KEY_2),
                KeySpec("3", KeyType.NIKO_KEY_3),
                KeySpec("⌫", KeyType.BACKSPACE, repeatable = true)
            ),
            listOf(
                KeySpec("◀", KeyType.DPAD_LEFT, repeatable = true),
                KeySpec("4", KeyType.NIKO_KEY_4),
                KeySpec("5", KeyType.NIKO_KEY_5),
                KeySpec("6", KeyType.NIKO_KEY_6),
                KeySpec("▶", KeyType.DPAD_RIGHT, repeatable = true)
            ),
            listOf(
                chunkOrEmoji,
                KeySpec("7", KeyType.NIKO_KEY_7),
                KeySpec("8", KeyType.NIKO_KEY_8),
                KeySpec("9", KeyType.NIKO_KEY_9),
                KeySpec("⌴", KeyType.SPACE)
            ),
            listOf(
                KeySpec("あ1", KeyType.NIKO_LANG),
                KeySpec("*", KeyType.NIKO_INPUT_STAR),
                KeySpec("0", KeyType.NIKO_KEY_0),
                KeySpec("#", KeyType.NIKO_INPUT_POUND),
                KeySpec("⏎", KeyType.ENTER)
            )
        )
    }

    fun getSymbolLayoutSpec(hasInput: Boolean = true): List<List<KeySpec>> {
        return listOf(
            listOf(
                KeySpec("Esc", KeyType.ESC),
                KeySpec("!"),
                KeySpec("\""),
                KeySpec("#"),
                KeySpec("$"),
                KeySpec("%"),
                KeySpec("&"),
                KeySpec("'"),
                KeySpec("("),
                KeySpec("⌫", KeyType.BACKSPACE, repeatable = true)
            ),
            listOf(
                KeySpec("◀", KeyType.DPAD_LEFT, repeatable = true),
                KeySpec(")"),
                KeySpec("*"),
                KeySpec("+"),
                KeySpec(","),
                KeySpec("-"),
                KeySpec("."),
                KeySpec("/"),
                KeySpec(":"),
                KeySpec("▶", KeyType.DPAD_RIGHT, repeatable = true)
            ),
            listOf(
                KeySpec("▲", KeyType.DPAD_UP, repeatable = true),
                KeySpec(";"),
                KeySpec("<"),
                KeySpec("="),
                KeySpec(">"),
                KeySpec("?"),
                KeySpec("@"),
                KeySpec("["),
                KeySpec("\\"),
                KeySpec("⌴", KeyType.SPACE)
            ),
            listOf(
                KeySpec("あ1", KeyType.NIKO_LANG),
                KeySpec("]"),
                KeySpec("^"),
                KeySpec("_"),
                KeySpec("`"),
                KeySpec("{"),
                KeySpec("|"),
                KeySpec("}"),
                KeySpec("~"),
                KeySpec("⏎", KeyType.ENTER)
            )
        )
    }
}
