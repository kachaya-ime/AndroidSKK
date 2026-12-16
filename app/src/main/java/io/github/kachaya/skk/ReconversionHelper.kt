package io.github.kachaya.skk

import android.view.inputmethod.InputConnection

/**
 * 確定取り消し（再変換）および後から変換（Ctrl-L / Ctrl-R）の状態管理とテキスト抽出を行うヘルパークラス。
 */
class ReconversionHelper {

    /** 直近の正常な確定情報（再変換用）。 */
    var lastConversion: ConversionInfo? = null

    /** 後から変換（Ctrl-L / Ctrl-R）で抽出され、エディタから削除された元の文字列。 */
    var postConversionOriginalText: String? = null
        private set

    /** 後から変換がカーソル後であったかどうか（trueの場合はカーソル後、falseの場合はカーソル前）。 */
    var postConversionIsAfterCursor: Boolean = false
        private set

    /**
     * 後から変換の対象テキストを記録します。
     */
    fun recordPostConversion(text: String, isAfterCursor: Boolean) {
        postConversionOriginalText = text
        postConversionIsAfterCursor = isAfterCursor
    }

    /**
     * 後から変換の対象テキスト情報をクリアします。
     */
    fun clearPostConversion() {
        postConversionOriginalText = null
        postConversionIsAfterCursor = false
    }

    /**
     * 後から変換がキャンセルされた際に、エディタから削除された元の文字列を復元します。
     */
    fun restorePostConversion(ic: InputConnection?) {
        val originalText = postConversionOriginalText ?: return
        ic?.commitText(
            originalText,
            if (postConversionIsAfterCursor) 0 else 1
        )
        clearPostConversion()
    }

    companion object {
        /**
         * カーソル直前の文字列から、末尾に連続するひらがなを抽出します。
         */
        fun extractHiraganaBeforeCursor(textBefore: CharSequence?): String {
            if (textBefore.isNullOrEmpty()) return ""
            return textBefore.takeLastWhile { it in '\u3041'..'\u309F' }.toString()
        }

        /**
         * カーソル直後の文字列から、先頭に連続するひらがなを抽出します。
         */
        fun extractHiraganaAfterCursor(textAfter: CharSequence?): String {
            if (textAfter.isNullOrEmpty()) return ""
            return textAfter.takeWhile { it in '\u3041'..'\u309F' }.toString()
        }

        /**
         * ひらがな文字列から、辞書に登録されている最長一致する末尾部分文字列（カーソル前用）を検索します。
         */
        fun findBestHeadwordBefore(fullHiragana: String, dictionary: Dictionary?): String {
            if (fullHiragana.isEmpty()) return ""
            return fullHiragana.indices
                .asSequence()
                .map { fullHiragana.substring(it) }
                .firstOrNull { !dictionary?.findCandidates(it, null).isNullOrEmpty() }
                ?: fullHiragana
        }

        /**
         * ひらがな文字列から、辞書に登録されている最長一致する先頭部分文字列（カーソル後用）を検索します。
         */
        fun findBestHeadwordAfter(fullHiragana: String, dictionary: Dictionary?): String {
            if (fullHiragana.isEmpty()) return ""
            return (fullHiragana.length downTo 1)
                .asSequence()
                .map { fullHiragana.substring(0, it) }
                .firstOrNull { !dictionary?.findCandidates(it, null).isNullOrEmpty() }
                ?: fullHiragana
        }
    }
}
