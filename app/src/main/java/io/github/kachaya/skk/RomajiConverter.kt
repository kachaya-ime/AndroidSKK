package io.github.kachaya.skk

import android.content.Context
import io.github.kachaya.keyboard.AssetLoader
import org.json.JSONArray
import java.util.regex.Pattern

/**
 * ローマ字からかなへの変換、および文字種変換（全角/半角、ひらがな/カタカナ）を担当するクラスです。
 *
 * ローマ字入力ルールに基づき、[RomajiMap] (Trie構造) を用いた最長前方一致検索を行います。
 * 逐次的なキー入力をバッファリングし、変換が確定したタイミングで [SKKEngine] へテキストを通知します。
 */
class RomajiConverter(
    /** 変換確定時のテキストコミットや状態通知を行う engine への参照。 */
    private val engine: SKKEngine
) {
    /** 現在入力中の未確定ローマ字バッファ。変換ルールが成立するまで蓄積されます。 */
    private val composingBuffer = StringBuilder()

    /**
     * 大文字入力（Shift押下）により、送り仮名の「入力待ち」状態にあるかどうか。
     * 例: 'K' 入力後の "k" 状態で、次の入力が送り仮名として扱われるべきであることを示します。
     */
    private var shiftSent = false

    init {
        engine.context?.let { load(it) }
    }

    /**
     * 現在バッファに蓄積されている未確定のローマ字列。
     */
    val composing: CharSequence
        get() = composingBuffer

    /**
     * 未確定のローマ字バッファに文字が残っているか判定します。
     *
     * @return バッファが空でなければ true
     */
    fun hasComposing(): Boolean = composingBuffer.isNotEmpty()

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
            engine.commitRomajiText(" ", ' ', false)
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
            val ch = currentCode.toChar()
            engine.commitRomajiText(ch.toString(), ch, isUpper)
            return
        }

        composingBuffer.append(currentCode.toChar())

        val map = romajiMap ?: return
        while (composingBuffer.isNotEmpty()) {
            val current = composingBuffer.toString()
            val initialChar = current[0]
            val node = map.prefixSearch(current)

            if (node == null) {
                // ローマ字表にないシーケンスの場合、拡張コマンド（/やq、l等）として処理できるか試みる
                val singleChar = current.substring(0, 1)
                if (engine.processRomajiExtension(singleChar, isUpper)) {
                    composingBuffer.delete(0, 1)
                    isUpper = false
                    shiftSent = false
                    continue
                }
                // 大文字（Shift押下による見出し語入力トリガー等）の場合は、自動確定して放出する
                if (isUpper) {
                    engine.commitRomajiText(singleChar, initialChar, true)
                    composingBuffer.delete(0, 1)
                    isUpper = false
                    shiftSent = false
                    continue
                }
                // 拡張コマンドでもなく大文字でもなくローマ字表にもない場合は、自動確定せずそのままバッファに残す
                break
            }

            if (node.key.length == current.length) {
                if (node.isLeaf) {
                    // 完全一致する変換ルールが見つかった場合
                    if (shiftSent) {
                        isUpper = false
                        shiftSent = false
                    }
                    engine.commitRomajiText(node.value, initialChar, isUpper)
                    composingBuffer.setLength(0)
                    // 「っ」の処理などのため、次に引き継ぐ文字列があればバッファに戻す
                    if (node.next != null) {
                        composingBuffer.append(node.next)
                        isUpper = false
                        continue
                    } else {
                        engine.onFinishRomaji()
                    }
                } else {
                    // 中間一致（さらに後続の文字でルールが完結する可能性がある）の場合
                    if (shiftSent) {
                        isUpper = false
                    } else if (isUpper) {
                        shiftSent = true
                    }
                    engine.commitRomajiText(null, '\u0000', isUpper)
                }
                break
            } else {
                if (node.value != null) {
                    // 部分一致（入力の先頭部分だけがルールに適合）した場合
                    engine.commitRomajiText(node.value, initialChar, false)
                    shiftSent = false
                    composingBuffer.delete(0, node.key.length)
                    if (node.next != null) {
                        composingBuffer.insert(0, node.next)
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
        if (composingBuffer.isEmpty()) {
            reset()
            return false
        }
        val map = romajiMap
        while (map != null) {
            val initialChar = if (composingBuffer.isNotEmpty()) composingBuffer[0] else '\u0000'
            val node = map.prefixSearch(composingBuffer.toString()) ?: break
            if (node.value != null) {
                // 確定できる部分があれば放出
                engine.commitRomajiText(node.value, initialChar, false)
                composingBuffer.delete(0, node.key.length)
                if (node.next != null) {
                    composingBuffer.append(node.next)
                }
            } else {
                // 変換できないキー部分を放出
                engine.commitRomajiText(node.key, initialChar, false)
                composingBuffer.delete(0, node.key.length)
            }
        }
        if (composingBuffer.isNotEmpty()) {
            // それでも残った文字をそのまま放出
            engine.commitRomajiText(composingBuffer.toString(), composingBuffer[0], false)
        }
        reset()
        return true
    }

    /**
     * 未確定状態を完全にリセットします。
     * バッファをクリアし、送り仮名待ち（Shift）フラグも解除します。
     *
     * @return リセット前、バッファが空でなかった場合は true
     */
    fun reset(): Boolean {
        shiftSent = false
        if (composingBuffer.isEmpty()) {
            return false
        }
        composingBuffer.setLength(0)
        return true
    }

    /**
     * 未確定バッファの末尾から 1 文字削除します。
     * バッファが空になった場合、送り仮名待ち状態も解除されます。
     *
     * @return 削除が行われた場合は true
     */
    fun handleBackspace(): Boolean {
        if (composingBuffer.isNotEmpty()) {
            composingBuffer.deleteCharAt(composingBuffer.length - 1)
            if (composingBuffer.isEmpty()) {
                shiftSent = false
            }
            return true
        }
        return false
    }

    companion object {
        private var romajiMap: RomajiMap? = null
        private var halfWidthKatakanaMap: Map<Char, String>? = null

        @Synchronized
        fun load(context: Context?) {
            if (context == null) return
            val existingRomaji = romajiMap
            val existingKana = halfWidthKatakanaMap
            if (existingRomaji != null && !existingRomaji.isEmpty && !existingKana.isNullOrEmpty()) {
                return
            }

            val map = RomajiMap()
            val jsonStr = AssetLoader.loadAssetString(context, "romaji_table.json")
            if (jsonStr != null) {
                try {
                    val romajiArray = JSONArray(jsonStr)
                    for (i in 0 until romajiArray.length()) {
                        val obj = romajiArray.optJSONObject(i) ?: continue
                        val key = obj.optString("key")
                        val value = obj.optString("value")
                        val next = if (obj.has("next")) obj.optString("next") else null
                        if (key.isNotEmpty()) {
                            map.put(key, value, next)
                        }
                    }
                } catch (_: Exception) {
                }

                if (map.isEmpty) {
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

            val kanaMap = buildMap {
                val kanaObj = AssetLoader.loadJsonObject(context, "kana_map.json")
                if (kanaObj != null) {
                    val keys = kanaObj.keys()
                    while (keys.hasNext()) {
                        val full = keys.next()
                        val half = kanaObj.optString(full)
                        if (full.isNotEmpty()) {
                            put(full[0], half)
                        }
                    }
                }
            }
            halfWidthKatakanaMap = kanaMap
        }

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
        fun isAlphabet(code: Int): Boolean =
            code in 'A'.code..'Z'.code || code in 'a'.code..'z'.code

        /**
         * 半角文字（ASCII）を対応する全角文字に変換します。
         *
         * スペース(U+0020 → U+3000)、円記号、チルダ(U+007E → U+FF5E) などの特殊変換を含みます。
         *
         * @param code 半角文字のコードポイント
         * @return 対応する全角文字のコードポイント
         */
        fun toWideLatin(code: Int): Int = when (code) {
            0x20 -> 0x3000 // スペース -> 全角スペース (U+3000)
            '\u00A5'.code -> 0xFFE5 // 円記号 (U+00A5) -> 全角円記号 (U+FFE5)
            in 0x21..0x7E -> code - 0x20 + 0xFF00 // ASCII 記号・英数字を対応する全角（U+FF01〜U+FF5E）に一括変換
            else -> code
        }

        /**
         * 文字列内のすべての半角 ASCII 文字を全角に変換します。
         *
         * @param str 変換対象の文字列
         * @return 全角変換後の文字列。入力が null なら null。
         */
        fun toWideLatin(str: CharSequence?): CharSequence? {
            if (str == null) return null
            val buf = StringBuilder(str.length)
            for (ch in str) {
                buf.append(toWideLatin(ch.code).toChar())
            }
            return buf
        }

        /**
         * ひらがなを対応する全角カタカナに変換します。
         *
         * @param ch 変換対象のひらがな
         * @return 対応するカタカナ。範囲外なら元の文字。
         */
        fun toWideKatakana(ch: Char): Char =
            if (ch in 'ぁ'..'ゖ') (ch.code - 'ぁ'.code + 'ァ'.code).toChar() else ch

        /**
         * 文字列内のすべてのひらがなをカタカナに変換します。
         *
         * @param cs 変換対象の文字列
         * @return カタカナ変換後の文字列
         */
        fun toWideKatakana(cs: CharSequence): String = buildString(cs.length) {
            for (ch in cs) {
                append(toWideKatakana(ch))
            }
        }

        /**
         * 文字列内のすべての全角ひらがな・カタカナを半角カタカナに変換します。
         * 濁点・半濁点は 2 文字（例: 「ガ」→「ｶﾞ」）に分解されます。
         *
         * @param cs 変換対象の文字列
         * @return 半角カタカナ変換後の文字列
         */
        fun toHalfKatakana(cs: CharSequence): String {
            val katakana = toWideKatakana(cs)
            val map = halfWidthKatakanaMap
            return buildString(katakana.length) {
                for (c in katakana) {
                    append(map?.get(c) ?: c.toString())
                }
            }
        }
    }
}

/**
 * ローマ字かな変換テーブルを管理する Trie (トライ) 構造のマップクラスです。
 *
 * [HashMap] をベースに、登録されたキーの各プレフィックスを中間ノードとして保持することで、
 * 入力文字列に対する最長前方一致検索（Longest Prefix Match）を高速に行います。
 */
internal class RomajiMap {

    /**
     * ローマ字かな変換の 1 つのノード（確定したルールまたは中間状態）を保持する不変クラスです。
     */
    data class RomajiNode(
        val key: String,
        val value: String?,
        val next: String?,
        val isLeaf: Boolean
    )

    /**
     * ローマ字（キー）とそれに対応する変換情報ノードのマップ。
     * ルールとして登録された完全なキーのほか、その経路となる中間文字列もノードとして格納されます。
     */
    private val map: MutableMap<String, RomajiNode> = HashMap()

    val isEmpty: Boolean
        get() = map.isEmpty()

    /**
     * 引き継ぎ文字列を含む変換ルールをマップに追加します。
     *
     * 指定されたキーの各プレフィックスが未登録の場合、自動的に中間ノードとして登録されます。
     * すでにノードが存在する場合は、その `leaf` 状態を維持したまま、値を更新します。
     * これにより、"n" (ん) のように、「それ自体が変換値を持ちながら、さらなる入力も待機する」ノードを正しく管理できます。
     *
     * @param key   変換元のローマ字
     * @param value 変換後のかな
     * @param next  確定後にバッファに戻すべき文字
     */
    fun put(key: String, value: String?, next: String? = null) {
        val oldRomajiNode = map[key]
        if (oldRomajiNode == null) {
            map[key] = RomajiNode(key, value, next, isLeaf = true)
            // Trie のパスを形成するため、親プレフィックスを再帰的に生成して登録
            for (i in key.length - 1 downTo 1) {
                val prefix = key.substring(0, i)
                if (map.containsKey(prefix)) break
                map[prefix] = RomajiNode(prefix, null, null, isLeaf = false)
            }
        } else {
            // 既存ノードの値を更新。leaf 状態は継承する。
            map[key] = RomajiNode(key, value, next, isLeaf = oldRomajiNode.isLeaf)
        }
    }

    /**
     * 入力文字列に対して、保持しているテーブルの中から最長前方一致するノードを検索します。
     *
     * @param key 検索対象の文字列
     * @return 一致した最長の [RomajiNode]。全く一致しない場合は null。
     */
    fun prefixSearch(key: String): RomajiNode? {
        for (i in key.length downTo 1) {
            map[key.substring(0, i)]?.let { return it }
        }
        return null
    }
}

