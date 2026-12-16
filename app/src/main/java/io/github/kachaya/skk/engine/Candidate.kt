package io.github.kachaya.skk.engine

/**
 * SKK の変換候補 1 つを表現するデータモデルクラスです。
 *
 * 数値変換（#0〜#5）を含むテンプレートの解決、および
 * SKK 辞書特有のエスケープシーケンスのデコードを担当します。
 */
class Candidate {
    /** 辞書に登録されている未加工の候補文字列。アノテーション等を含みます。 */
    var rawCandidate: String

    /** 実際にユーザーに提示・確定される候補文字列。数値変換等が解決済みです。 */
    var candidate: String

    /** 候補に付随する注釈（アノテーション）。存在しない場合は null です。 */
    var annotation: String? = null

    /** ユーザー辞書由来の候補かどうか。 */
    var isUserDict: Boolean = false

    /** 動的に生成された（日時情報など、学習・削除が不要な）候補かどうか。 */
    var isDynamic: Boolean = false

    /**
     * 動的・AI変換候補オブジェクトを構築します。
     *
     * @param rawCandidate 元の読みまたはキー
     * @param candidate    表示・確定用の表記文字列
     * @param annotation   候補の注釈（例: "Zenz AI"）
     */
    constructor(rawCandidate: String, candidate: String, annotation: String?) {
        this.rawCandidate = rawCandidate
        this.candidate = candidate
        this.annotation = annotation
        this.isUserDict = false
        this.isDynamic = true
    }

    /**
     * 新しい変換候補オブジェクトを構築します。
     *
     * @param rawCandidate 生の辞書データ（アノテーション等を含む）
     * @param template     表示・確定用のテンプレート文字列（未デコード）
     * @param annotation   候補の注釈（未デコード、存在しない場合は null）
     * @param actualNums   見出し語から抽出された数値のリスト
     * @param isUserDict   ユーザー辞書由来かどうか
     */
    constructor(
        rawCandidate: String,
        template: String?,
        annotation: String?,
        actualNums: List<String>?,
        isUserDict: Boolean
    ) {
        this.rawCandidate = rawCandidate
        this.isUserDict = isUserDict

        // エスケープ解除とテンプレート解決
        var decodedTemplate = unescape(template)
        var resolvedAnnotation = annotation
        if (resolvedAnnotation == null && decodedTemplate != null) {
            val sepIdx = findAnnotationSeparator(decodedTemplate)
            if (sepIdx != -1) {
                resolvedAnnotation = decodedTemplate.substring(sepIdx + 1)
                decodedTemplate = decodedTemplate.substring(0, sepIdx)
            }
        }
        this.annotation = resolvedAnnotation?.let { unescape(it) }

        val nonNullTemplate = decodedTemplate ?: ""
        this.candidate = if (!actualNums.isNullOrEmpty()) {
            resolveNumericTemplate(nonNullTemplate, actualNums)
        } else {
            nonNullTemplate
        }
    }

    /**
     * 動的な（学習不要な）候補としてフラグを設定します。
     *
     * @param dynamic 動的候補なら true
     * @return このインスタンス自身
     */
    fun setDynamic(dynamic: Boolean): Candidate = apply {
        isDynamic = dynamic
    }

    /**
     * SKK 辞書形式特有のエスケープ（Lisp の (concat ...) や 8進数文字表現）をデコードします。
     *
     * @param text デコード対象の文字列
     * @return デコード後の文字列
     */
    private fun unescape(text: String?): String? {
        if (text == null || text.length < 12) return text
        if (text[0] != '(' || !text.startsWith("(concat \"") || !text.endsWith("\")")) {
            return text
        }

        // "(concat \"" と "\")" を取り除く
        val inner = text.substring(9, text.length - 2)
        return PAT_ESCAPE_NUM.replace(inner) { match ->
            match.groupValues[1].toIntOrNull(8)?.toChar()?.toString() ?: match.value
        }
    }

    /**
     * テンプレート内の数値置換プレースホルダ (#0〜#9) を実際の数値で置換します。
     *
     * プレースホルダが現れる順に、見出し語から抽出された数値リストの各値が割り当てられます。
     * 数字の後の 1 文字は変換タイプ（0: そのまま, 1: 全角, 2: 漢数字 等）を指定します。
     *
     * @param template 置換対象のテンプレート（例: "#1年#1月#1日"）
     * @param nums     置換に使用する生の数値文字列リスト（例: ["2024", "4", "1"]）
     * @return プレースホルダが解決された後の文字列
     */
    private fun resolveNumericTemplate(template: String, nums: List<String>): String {
        var count = 0
        return PAT_NUM_TEMPLATE.replace(template) { match ->
            if (count < nums.size) {
                val type = match.groupValues[1].toInt()
                convertNum(nums[count++], type)
            } else {
                match.value
            }
        }
    }

    /**
     * 指定されたタイプ（#0〜#5）に基づいて数値文字列を変換します。
     *
     * @param numStr 変換元の数値文字列
     * @param type   変換タイプ（0: そのまま, 1: 全角, 2: 漢数字, 3: 位取りあり, 4: 旧字体, 5: 混合）
     * @return 変換後の文字列
     */
    private fun convertNum(numStr: String, type: Int): String = when (type) {
        1 -> RomajiConverter.toWideLatin(numStr).toString() // 全角
        2 -> convertToKanji(numStr) // 漢数字 (一二三)
        3, // 位取りあり漢数字 (百二十三)
        4, // 位取りあり漢数字・旧字体 (百弐拾参)
        5 -> convertWithUnits(numStr, type) // 混合 (1億2345万6789)
        0 -> numStr // そのまま
        else -> numStr
    }

    /**
     * 数値文字列を単純な漢数字（一二三）に変換します。
     *
     * @param numStr 変換元の数値文字列
     * @return 変換後の文字列
     */
    private fun convertToKanji(numStr: String): String = buildString(numStr.length) {
        for (c in numStr) {
            if (c.isDigit()) {
                append(KANJI_NUMBERS[c - '0'])
            } else {
                append(c)
            }
        }
    }

    /**
     * 位取りありの変換（タイプ 3, 4, 5）を一括で処理します。
     *
     * @param numStr 変換元の数値文字列
     * @param type   変換タイプ
     * @return 変換後の文字列
     */
    private fun convertWithUnits(numStr: String, type: Int): String {
        var value = numStr.toLongOrNull() ?: return numStr
        if (value == 0L) {
            return when (type) {
                4 -> "零"
                5 -> "0"
                else -> "〇"
            }
        }

        val old = type == 4
        val res = StringBuilder()
        var bigUnitIdx = 0

        while (value > 0) {
            var part = (value % 10000).toInt()
            if (part > 0) {
                val partSb = StringBuilder()
                if (type == 5) {
                    partSb.append(part)
                } else {
                    for (i in 0 until 4) {
                        val d = part % 10
                        if (d > 0) {
                            val unit = if (old) UNITS_OLD[i] else UNITS[i]
                            val digit = if (d == 1 && i > 0) {
                                ""
                            } else {
                                if (old) KANJI_NUMBERS_OLD[d] else KANJI_NUMBERS[d]
                            }
                            partSb.insert(0, digit + unit)
                        }
                        part /= 10
                    }
                }
                res.insert(0, partSb.toString() + BIG_UNITS[bigUnitIdx])
            }
            value /= 10000
            bigUnitIdx++
        }
        return res.toString()
    }

    companion object {
        /** 漢数字（#2, #3 用）。 */
        private val KANJI_NUMBERS = arrayOf("〇", "一", "二", "三", "四", "五", "六", "七", "八", "九")

        /** 漢数字・旧字体（#4 用）。 */
        private val KANJI_NUMBERS_OLD = arrayOf("零", "壱", "弐", "参", "肆", "伍", "陸", "漆", "捌", "玖")

        /** 十、百、千の単位（#3 用）。 */
        private val UNITS = arrayOf("", "十", "百", "千")

        /** 十、百、千の単位・旧字体（#4 用）。 */
        private val UNITS_OLD = arrayOf("", "拾", "百", "阡")

        /** 万以上の大きな位の単位。 */
        private val BIG_UNITS = arrayOf("", "万", "億", "兆", "京")

        /** 数値テンプレート（#0〜#9）にマッチする正規表現。 */
        private val PAT_NUM_TEMPLATE = Regex("#([0-9])")

        /** SKK 辞書内のエスケープシーケンス（\073 などの8進数表現）を抽出するための正規表現。 */
        private val PAT_ESCAPE_NUM = Regex("""\\([0-9]+)""")

        /**
         * 文字列から候補本体と注釈を区切る ';' のインデックスを検索します。
         */
        fun findAnnotationSeparator(s: String?): Int {
            if (s.isNullOrEmpty()) return -1
            var inQuote = false
            var nest = 0
            for (i in s.indices) {
                val c = s[i]
                if (c == '"') {
                    inQuote = !inQuote
                } else if (!inQuote) {
                    when {
                        c == '(' -> nest++
                        c == ')' -> if (nest > 0) nest--
                        c == ';' && nest == 0 -> return i
                    }
                }
            }
            return -1
        }
    }
}
