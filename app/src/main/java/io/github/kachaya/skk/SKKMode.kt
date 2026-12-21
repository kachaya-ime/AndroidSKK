package io.github.kachaya.skk

import android.view.KeyEvent
import io.github.kachaya.keyboard.ShortcutAction

/**
 * SKK の現在の入力モードや状態を示すアイコンの種類を定義する列挙型です。
 *
 * エンジン層が Android のリソース ID (R.drawable) に直接依存するのを防ぐ抽象レイヤーとして機能します。
 */
enum class SKKIcon {
    /** アイコンを表示しない（無効状態）。 */
    NONE,

    /** 全角ひらがなモード（あ）。 */
    FULL_HIRAGANA,

    /** 全角カタカナモード（ア）。 */
    FULL_KATAKANA,

    /** 全角英数モード（Ａ）。 */
    FULL_LATIN,

    /** 半角カタカナモード（ｱ）。 */
    HALF_KATAKANA,

    /** Abbrev モード（Aｱ）。 */
    ABBREV
}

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

    /**
     * 全角ひらがなモードを管理するオブジェクトです。
     *
     * SKK の標準的な入力モードであり、ローマ字入力を受け取り、全角のひらがなへと変換を行います。
     */
    data object FullHiragana : SKKMode {
        override val icon: SKKIcon = SKKIcon.FULL_HIRAGANA
        override val text: String = "あ"

        override fun processKey(context: SKKEngine, code: Int) {
            context.processRomaji(code)
        }

        override fun convertText(text: CharSequence): CharSequence = text

        override fun getToggledKanaMode(context: SKKEngine): SKKMode = FullKatakana
    }

    /**
     * 全角カタカナモードを管理するオブジェクトです。
     *
     * ローマ字入力を受け取り、全角のカタカナへと変換を行います。
     * 確定済みのテキストや辞書からの候補を全角カタカナへ変換する振る舞いを持ちます。
     */
    data object FullKatakana : SKKMode {
        override val icon: SKKIcon = SKKIcon.FULL_KATAKANA
        override val text: String = "ア"

        override fun processKey(context: SKKEngine, code: Int) {
            context.processRomaji(code)
        }

        override fun convertText(text: CharSequence): CharSequence =
            RomajiConverter.toWideKatakana(text)

        override fun getToggledKanaMode(context: SKKEngine): SKKMode =
            if (context.useJisx0201Kana()) HalfKatakana else FullHiragana
    }

    /**
     * 半角カタカナモード（JISX0201）を管理するオブジェクトです。
     *
     * ローマ字入力を受け取り、半角のカタカナへと変換を行います。
     * 確定済みのテキストや辞書からの候補を半角カタカナへ変換する振る舞いを持ちます。
     */
    data object HalfKatakana : SKKMode {
        override val icon: SKKIcon = SKKIcon.HALF_KATAKANA
        override val text: String = "ｶﾅ"

        override fun processKey(context: SKKEngine, code: Int) {
            context.processRomaji(code)
        }

        override fun convertText(text: CharSequence): CharSequence =
            RomajiConverter.toHalfKatakana(text)

        override fun getToggledKanaMode(context: SKKEngine): SKKMode = FullHiragana
    }

    /**
     * 半角英数モード（ASCII）を管理するオブジェクトです。
     *
     * キー入力を受け取り、半角のアルファベットや記号として直接入力（確定）を行います。
     * SKKMode インターフェースにおける標準的な直接入力の振る舞いを実装しています。
     */
    data object HalfLatin : SKKMode {
        override val icon: SKKIcon = SKKIcon.NONE
        override val text: String = "ab"

        override fun processKey(context: SKKEngine, code: Int) {
            val text = String(Character.toChars(code))
            context.commitTextSKK(convertText(text), 1)
        }

        override fun convertText(text: CharSequence): CharSequence = text

        override fun getToggledKanaMode(context: SKKEngine): SKKMode? = null
    }

    /**
     * 全角英数モード（JISX0208 Latin）を管理するオブジェクトです。
     *
     * キー入力を受け取り、全角のアルファベットや記号として直接入力（確定）を行います。
     */
    data object FullLatin : SKKMode {
        override val icon: SKKIcon = SKKIcon.FULL_LATIN
        override val text: String = "Ａ"

        override fun processKey(context: SKKEngine, code: Int) {
            val text = String(Character.toChars(code))
            context.commitTextSKK(convertText(text), 1)
        }

        override fun convertText(text: CharSequence): CharSequence =
            RomajiConverter.toWideLatin(text) ?: ""

        override fun getToggledKanaMode(context: SKKEngine): SKKMode? = null
    }
}
