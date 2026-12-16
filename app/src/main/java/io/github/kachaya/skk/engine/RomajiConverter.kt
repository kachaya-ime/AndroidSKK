package io.github.kachaya.skk.engine

import android.content.Context
import io.github.kachaya.skk.AssetLoader
import org.json.JSONArray
import java.util.regex.Pattern

/**
 * ローマ字からかなへの変換、および文字種変換（全角/半角、ひらがな/カタカナ）を担当するクラスです。
 *
 * SKK のローマ字入力ルールに基づき, [RomajiMap] (Trie構造) を用いた最長前方一致検索を行います。
 * 逐次的なキー入力をバッファリングし、変換が確定したタイミングで [SKKEngine] へテキストを通知します。
 */
class RomajiConverter(
    /** 変換確定時のテキストコミットや状態通知を行う engine への参照。 */
    private val mEngine: SKKEngine
) {
    /** 現在入力中の未確定ローマ字バッファ。変換ルールが成立するまで蓄積されます。 */
    private val mComposing = StringBuilder()

    /**
     * 大文字入力（Shift押下）により、送り仮名の「入力待ち」状態にあるかどうか。
     * 例: 'K' 入力後の "k" 状態で、次の入力が送り仮名として扱われるべきであることを示します。
     */
    private var mShiftSent = false

    init {
        mEngine.context?.let { load(it) }
    }

    /**
     * 現在バッファに蓄積されている未確定のローマ字を取得します。
     *
     * @return 未確定ローマ字列
     */
    fun getComposing(): CharSequence = mComposing

    /**
     * 未確定のローマ字バッファに文字が残っているか判定します。
     *
     * @return バッファが空でなければ true
     */
    fun hasComposing(): Boolean = mComposing.isNotEmpty()

    /**
     * キー入力を処理し、ローマ字かな変換を試みます。
     *
     * 入力された文字をバッファに追加し、[RomajiMap] を用いて検索を行います。
     * 検索結果に応じて以下の処理を行います：
     * - **完全一致 (Leaf):** 変換値をエンジンにコミットし、バッファをクリア（または次の文字を継承）します。
     * - **中間一致:** さらなる入力を待機します。大文字入力の場合は送り仮名フラグを更新します。
     * - **部分一致:** 一致した部分のみを確定させ、残りをバッファに保持して再検索します。
     * - **不一致:** 入力された文字列をそのまま（変換不能として）確定させます。
     *
     * @param code 入力されたキーの Unicode コードポイント
     */
    fun processKey(code: Int) {
        if (code == ' '.code) {
            if (hasComposing()) {
                flush()
            }
            mEngine.commitRomajiText(" ", ' ', false)
            return
        }

        var currentCode = code
        var isUpper = currentCode in 'A'.code..'Z'.code
        if (isUpper) {
            currentCode = Character.toLowerCase(currentCode)
        }

        if (Character.isDigit(currentCode)) {
            if (hasComposing()) {
                flush()
            }
            mEngine.commitRomajiText(currentCode.toChar().toString(), currentCode.toChar(), isUpper)
            return
        }

        mComposing.append(currentCode.toChar())

        val map = romajiMap ?: return
        while (mComposing.isNotEmpty()) {
            val current = mComposing.toString()
            val initialChar = current[0]
            val node = map.prefixSearch(current)

            if (node == null) {
                // ローマ字表にないシーケンスの場合、拡張コマンド（/やq、l等）として処理できるか試みる
                val singleChar = current.substring(0, 1)
                if (mEngine.processRomajiExtension(singleChar, isUpper)) {
                    mComposing.delete(0, 1)
                    isUpper = false
                    mShiftSent = false
                    continue
                }
                // 大文字（Shift押下による見出し語入力トリガー等）の場合は、自動確定して放出する
                if (isUpper) {
                    mEngine.commitRomajiText(singleChar, initialChar, true)
                    mComposing.delete(0, 1)
                    isUpper = false
                    mShiftSent = false
                    continue
                }
                // 拡張コマンドでもなく大文字でもなくローマ字表にもない場合は、自動確定せずそのままバッファに残す
                break
            }

            if (node.key.length == current.length) {
                if (node.isLeaf) {
                    // 完全一致する変換ルールが見つかった場合
                    if (mShiftSent) {
                        isUpper = false
                        mShiftSent = false
                    }
                    mEngine.commitRomajiText(node.value, initialChar, isUpper)
                    mComposing.setLength(0)
                    // 「っ」の処理などのため、次に引き継ぐ文字列があればバッファに戻す
                    if (node.next != null) {
                        mComposing.append(node.next)
                        isUpper = false
                        continue
                    } else {
                        mEngine.onFinishRomaji()
                    }
                } else {
                    // 中間一致（さらに後続の文字でルールが完結する可能性がある）の場合
                    if (mShiftSent) {
                        isUpper = false
                    } else if (isUpper) {
                        mShiftSent = true
                    }
                    mEngine.commitRomajiText(null, '\u0000', isUpper)
                }
                break
            } else {
                if (node.value != null) {
                    // 部分一致（入力の先頭部分だけがルールに適合）した場合
                    mEngine.commitRomajiText(node.value, initialChar, false)
                    mShiftSent = false
                    mComposing.delete(0, node.key.length)
                    if (node.next != null) {
                        mComposing.insert(0, node.next)
                    }
                    isUpper = false
                    continue
                } else {
                    // 中間一致のルールから外れた場合（例: "kx" で "k" は中間一致だが "kx" は不適合）
                    // ひらがなにならない部分を自動的に確定するのをやめてそのまま残す
                    break
                }
            }
        }
    }

    /**
     * バッファに残っている未確定ローマ字を、可能な限り変換してすべて強制的に放出します。
     *
     * モード切り替え時や、現在の入力を強制的に確定させたい場合（Enter押下時など）に呼び出されます。
     *
     * @return 1 文字以上放出された場合は true
     */
    fun flush(): Boolean {
        if (mComposing.isEmpty()) {
            reset()
            return false
        }
        val map = romajiMap
        while (map != null) {
            val initialChar = if (mComposing.isNotEmpty()) mComposing[0] else '\u0000'
            val node = map.prefixSearch(mComposing.toString()) ?: break
            if (node.value != null) {
                // 確定できる部分があれば放出
                mEngine.commitRomajiText(node.value, initialChar, false)
                mComposing.delete(0, node.key.length)
                if (node.next != null) {
                    mComposing.append(node.next)
                }
            } else {
                // 変換できないキー部分を放出
                mEngine.commitRomajiText(node.key, initialChar, false)
                mComposing.delete(0, node.key.length)
            }
        }
        if (mComposing.isNotEmpty()) {
            // それでも残った文字をそのまま放出
            mEngine.commitRomajiText(mComposing.toString(), mComposing[0], false)
        }
        reset()
        return true
    }

    /**
     * 未確定状態を完全にリセットします。
     * バッファをクリアし、送り仮名待ち（Shift）フラグも解除します。
     *
     * @return リセット前, バッファが空でなかった場合は true
     */
    fun reset(): Boolean {
        mShiftSent = false
        if (mComposing.isEmpty()) {
            return false
        }
        mComposing.setLength(0)
        return true
    }

    /**
     * 未確定バッファの末尾から 1 文字削除します。
     * バッファが空になった場合、送り仮名待ち状態も解除されます。
     *
     * @return 削除が行われた場合は true
     */
    fun handleBackspace(): Boolean {
        if (mComposing.isNotEmpty()) {
            mComposing.deleteCharAt(mComposing.length - 1)
            if (mComposing.isEmpty()) {
                mShiftSent = false
            }
            return true
        }
        return false
    }

    companion object {
        private var romajiMap: RomajiMap? = null
        private var halfWidthKatakanaMap: Map<Char, String>? = null

        @JvmStatic
        @Synchronized
        fun load(context: Context?) {
            if (context == null) return
            val existingRomaji = romajiMap
            val existingKana = halfWidthKatakanaMap
            if (existingRomaji != null && !existingRomaji.isEmpty() && !existingKana.isNullOrEmpty()) {
                return
            }

            val map = RomajiMap()
            val jsonStr = AssetLoader.loadAssetString(context, "romaji_table.json")
            if (jsonStr != null) {
                try {
                    val romajiArray = JSONArray(jsonStr)
                    for (i in 0 until romajiArray.length()) {
                        val obj = romajiArray.optJSONObject(i)
                        if (obj != null) {
                            val key = obj.optString("key")
                            val value = obj.optString("value")
                            val next = if (obj.has("next")) obj.optString("next") else null
                            if (key.isNotEmpty()) {
                                map.put(key, value, next)
                            }
                        }
                    }
                } catch (_: Exception) {
                }

                if (map.isEmpty()) {
                    val pattern = Pattern.compile(
                        "\\{\\s*\"key\"\\s*:\\s*\"([^\"]+)\"\\s*,\\s*\"value\"\\s*:\\s*\"([^\"]*)\"(?:\\s*,\\s*\"next\"\\s*:\\s*\"([^\"]+)\")?\\s*\\}"
                    )
                    val matcher = pattern.matcher(jsonStr)
                    while (matcher.find()) {
                        val key = matcher.group(1)!!
                        val value = matcher.group(2)
                        val next = matcher.group(3)
                        map.put(key, value, next)
                    }
                }
            }
            romajiMap = map
            map.put(".", "。")
            map.put(",", "、")

            val kanaMap = HashMap<Char, String>()
            val kanaObj = AssetLoader.loadJsonObject(context, "kana_map.json")
            if (kanaObj != null) {
                val keys = kanaObj.keys()
                while (keys.hasNext()) {
                    val full = keys.next()
                    val half = kanaObj.optString(full)
                    if (full.isNotEmpty()) {
                        kanaMap[full[0]] = half
                    }
                }
            }
            halfWidthKatakanaMap = kanaMap
        }

        @JvmStatic
        @Synchronized
        fun setSeparator(key: String, value: String) {
            romajiMap?.put(key, value)
        }

        /**
         * 与えられた文字がアルファベット (A-Z, a-z) かどうかを判定します。
         *
         * @param code Unicode コードポイント
         * @return アルファベットなら true
         */
        @JvmStatic
        fun isAlphabet(code: Int): Boolean {
            return (code in 'A'.code..'Z'.code) || (code in 'a'.code..'z'.code)
        }

        /**
         * 半角文字（ASCII）を対応する全角文字に変換します。
         *
         * スペース(U+0020 → U+3000)、円記号、チルダ(U+007E → U+FF5E) などの特殊変換を含みます。
         *
         * @param code 半角文字のコードポイント
         * @return 対応する全角文字のコードポイント
         */
        @JvmStatic
        fun toWideLatin(code: Int): Int {
            if (code == 0x20) { // スペース -> 全角スペース (U+3000)
                return 0x3000
            }
            if (code == '\u00A5'.code) { // 円記号 (U+00A5) -> 全角円記号 (U+FFE5)
                return 0xFFE5
            }
            if (code in 0x21..0x7E) {
                // ASCII 記号・英数字を対応する全角（U+FF01〜U+FF5E）に一括変換
                // 0x7E (~) は 0xFF5E (～: 全角チルダ) になる
                return code - 0x20 + 0xFF00
            }
            return code
        }

        /**
         * 文字列内のすべての半角 ASCII 文字を全角に変換します。
         *
         * @param str 変換対象の文字列
         * @return 全角変換後の文字列。入力が null なら null。
         */
        @JvmStatic
        fun toWideLatin(str: CharSequence?): CharSequence? {
            if (str == null) {
                return null
            }

            val len = str.length
            val buf = StringBuilder(len)
            for (i in 0 until len) {
                buf.append(toWideLatin(str[i].code).toChar())
            }
            return buf
        }

        /**
         * ひらがなを対応する全角カタカナに変換します。
         *
         * @param ch 変換対象のひらがな
         * @return 対応するカタカナ。範囲外なら元の文字。
         */
        @JvmStatic
        fun toWideKatakana(ch: Char): Char {
            if (ch in 'ぁ'..'ゖ') {
                return (ch.code - 'ぁ'.code + 'ァ'.code).toChar()
            }
            return ch
        }

        /**
         * 文字列内のすべてのひらがなをカタカナに変換します。
         *
         * @param cs 変換対象の文字列
         * @return カタカナ変換後の文字列
         */
        @JvmStatic
        fun toWideKatakana(cs: CharSequence): String {
            val sb = StringBuilder()
            for (i in 0 until cs.length) {
                sb.append(toWideKatakana(cs[i]))
            }
            return sb.toString()
        }

        /**
         * 文字列内のすべての全角ひらがな・カタカナを半角カタカナに変換します。
         * 濁点・半濁点は 2 文字（例: 「ガ」→「ｶﾞ」）に分解されます。
         *
         * @param cs 変換対象の文字列
         * @return 半角カタカナ変換後の文字列
         */
        @JvmStatic
        fun toHalfKatakana(cs: CharSequence): String {
            val sb = StringBuilder()
            val katakana = toWideKatakana(cs)
            val map = halfWidthKatakanaMap
            for (i in katakana.indices) {
                val c = katakana[i]
                sb.append(map?.get(c) ?: c.toString())
            }
            return sb.toString()
        }
    }
}
