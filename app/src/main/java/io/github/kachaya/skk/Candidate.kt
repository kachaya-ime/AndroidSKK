package io.github.kachaya.skk

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * 変換候補 1 つを表現するデータモデルクラスです。
 *
 * 数値変換（#0〜#5）を含むテンプレートの解決、および
 * 辞書特有のエスケープシーケンスのデコードを担当します。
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
     * @param annotation   候補の注釈（例: "Nagamochi AI"）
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
     * 辞書形式特有のエスケープ（Lisp の (concat ...) や 8進数文字表現）をデコードします。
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

        /** 辞書内のエスケープシーケンス（\073 などの8進数表現）を抽出するための正規表現。 */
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
                    when (c) {
                        '(' -> nest++
                        ')' -> if (nest > 0) nest--
                        ';' if nest == 0 -> return i
                    }
                }
            }
            return -1
        }
    }
}

/**
 * 変換候補（Candidate）および補完候補（Suggestion）のリストとインデックス選択状態を管理するクラス。
 */
class CandidateManager {

    private val _candidateList = mutableListOf<Candidate>()

    /** 現在保持している変換候補リスト（不変ビュー）。 */
    val candidateList: List<Candidate>
        get() = _candidateList

    /** 変更可能な変換候補リストへの内部参照。 */
    val mutableCandidateList: MutableList<Candidate>
        get() = _candidateList

    /** 現在選択中の変換候補のインデックス。 */
    var currentCandidateIndex: Int = 0

    /** 入力補完候補リスト。 */
    var suggestionList: List<String> = emptyList()

    /** 現在選択中の補完候補のインデックス。 */
    var currentSuggestionIndex: Int = 0

    /**
     * 現在選択されている変換候補の文字列。
     */
    val currentCandidate: String
        get() {
            if (_candidateList.isEmpty()) return ""
            val index = currentCandidateIndex
            return if (index in _candidateList.indices) {
                _candidateList[index].candidate
            } else {
                _candidateList[0].candidate
            }
        }

    /**
     * 現在選択されている入力補完の候補文字列。
     */
    val currentSuggestion: String?
        get() {
            val index = currentSuggestionIndex
            return if (index in suggestionList.indices) suggestionList[index] else null
        }

    /**
     * 候補リストを新しいリストで置き換えます。
     *
     * @param list 新しい候補リスト
     * @param initialIndex 初期選択インデックス
     */
    fun setCandidates(list: List<Candidate>, initialIndex: Int = 0) {
        // 表記が同じ候補は、注釈ありを残して注釈なしを除外する（先に出現した位置を維持）
        val filtered = LinkedHashMap<String, Candidate>()
        for (c in list) {
            val existing = filtered[c.candidate]
            if (existing == null || (existing.annotation.isNullOrEmpty() && !c.annotation.isNullOrEmpty())) {
                filtered[c.candidate] = c
            }
        }
        _candidateList.clear()
        _candidateList.addAll(filtered.values)
        currentCandidateIndex = if (_candidateList.isNotEmpty()) {
            initialIndex.coerceIn(0, _candidateList.size - 1)
        } else {
            0
        }
    }

    /**
     * 候補リスト末尾に新しい候補を追加します（重複チェックあり）。
     *
     * @param candidate 追加する候補
     * @param showAnnotation アノテーションを含めて重複判定するかどうか
     * @return 追加された場合は true
     */
    @Synchronized
    fun addCandidateIfAbsent(candidate: Candidate, showAnnotation: Boolean, atFront: Boolean = false): Boolean {
        val existingIndex = _candidateList.indexOfFirst { it.candidate == candidate.candidate }
        if (existingIndex >= 0) {
            val existing = _candidateList[existingIndex]
            val existingHasAnno = !existing.annotation.isNullOrEmpty()
            val newHasAnno = !candidate.annotation.isNullOrEmpty()

            if (!existingHasAnno && newHasAnno) {
                _candidateList[existingIndex] = candidate
                if (atFront && existingIndex > 0) {
                    _candidateList.removeAt(existingIndex)
                    _candidateList.add(0, candidate)
                }
                return true
            }
            if (atFront && existingIndex > 0) {
                _candidateList.removeAt(existingIndex)
                _candidateList.add(0, candidate)
                return true
            }
            return false
        }
        if (atFront) {
            _candidateList.add(0, candidate)
        } else {
            _candidateList.add(candidate)
        }
        return true
    }

    /**
     * 補完候補リストを設定します。
     */
    fun setSuggestions(list: List<String>) {
        suggestionList = list
        currentSuggestionIndex = 0
    }

    /**
     * 変換候補リストをクリアします。
     */
    fun clearCandidates() {
        _candidateList.clear()
        currentCandidateIndex = 0
    }

    /**
     * 補完候補リストをクリアします。
     */
    fun clearSuggestions() {
        suggestionList = emptyList()
        currentSuggestionIndex = 0
    }

    /**
     * すべての候補と補完をクリアします。
     */
    fun clearAll() {
        clearCandidates()
        clearSuggestions()
    }

    /**
     * 前または次の変換候補へインデックスを移動します。
     *
     * @param forward 次の候補へ進める場合は true、前へ戻す場合は false
     * @return 移動後のインデックス。移動不可（末尾で循環しない場合など）は -1
     */
    fun chooseAdjacentCandidate(forward: Boolean, registerOnLastCandidate: Boolean): Int {
        if (_candidateList.isEmpty()) return -1

        if (forward) {
            if (currentCandidateIndex < _candidateList.size - 1) {
                currentCandidateIndex++
                return currentCandidateIndex
            } else if (!registerOnLastCandidate) {
                // 末尾到達時、登録モードへ移行しない設定なら先頭へループ
                currentCandidateIndex = 0
                return currentCandidateIndex
            } else {
                // 登録モードへ移行すべき状態
                return -2
            }
        } else {
            if (currentCandidateIndex > 0) {
                currentCandidateIndex--
                return currentCandidateIndex
            } else {
                currentCandidateIndex = _candidateList.size - 1
                return currentCandidateIndex
            }
        }
    }

    /**
     * 前または次の補完候補へインデックスを移動します。
     *
     * @param forward 次の候補へ進める場合は true、前へ戻す場合は false
     * @return 移動後のインデックス。補完候補がない場合は -1
     */
    fun chooseAdjacentSuggestion(forward: Boolean): Int {
        if (suggestionList.isEmpty()) return -1
        currentSuggestionIndex = if (forward) {
            (currentSuggestionIndex + 1) % suggestionList.size
        } else {
            (currentSuggestionIndex - 1 + suggestionList.size) % suggestionList.size
        }
        return currentSuggestionIndex
    }

    /**
     * 候補の表示・重複判定用キーを生成します。
     */
    fun getCandidateDisplayKey(c: Candidate, showAnnotation: Boolean): String {
        val annotation = c.annotation
        return if (showAnnotation && !annotation.isNullOrEmpty()) {
            "${c.candidate};$annotation"
        } else {
            c.candidate
        }
    }

    /**
     * 重複を除外した表示用候補文字列のリストを取得します。
     */
    fun getAllCandidateItems(list: List<Candidate> = _candidateList, showAnnotation: Boolean): List<String> =
        list.map { getCandidateDisplayKey(it, showAnnotation) }.distinct()

    /**
     * 表示用補完候補リストを取得します。
     */
    fun getAllSuggestionItems(list: List<String> = suggestionList): List<String> = list.toList()
}

/**
 * 日付、時刻、英語大文字小文字など、文脈や入力に応じて動的に候補を生成するクラス。
 */
class DynamicCandidateGenerator {

    /**
     * Abbrev モードでの大文字・小文字のスタイルタイプ。
     */
    enum class Capitalization {
        LOWER,
        TITLE,
        UPPER
    }

    /**
     * 動的に生成される候補オブジェクトを作成します。
     *
     * @param text 候補テキスト
     * @return 生成された Candidate インスタンス
     */
    fun createDynamicCand(text: String): Candidate {
        return Candidate(text, text, null, null, false).apply { isDynamic = true }
    }

    /**
     * 日付の動的候補リストを生成します。
     */
    fun generateDateCandidates(cal: Calendar): List<Candidate> = buildList {
        val date = cal.time
        val formats = listOf(
            "yyyy年M月d日",
            "yyyy年M月d日(E)",
            "yyyy/MM/dd",
            "yyyy-MM-dd",
            "yyyy.M.d",
            "M月d日"
        )
        formats.forEach { add(createDynamicCand(SimpleDateFormat(it, Locale.JAPANESE).format(date))) }

        try {
            val jaJpLocale = Locale("ja", "JP", "JP")
            listOf("Gy年M月d日", "Gy年M月d日(E)", "GGGGGy.M.d").forEach {
                add(createDynamicCand(SimpleDateFormat(it, jaJpLocale).format(date)))
            }
        } catch (_: Exception) {
        }
    }

    /**
     * 時刻の動的候補リストを生成します。
     */
    fun generateTimeCandidates(cal: Calendar): List<Candidate> {
        val date = cal.time
        return listOf(
            "H:mm",
            "HH:mm:ss",
            "H時m分",
            "H時m分s秒",
            "a h時m分",
            "a h:mm",
            "yyyy/MM/dd HH:mm"
        ).map { createDynamicCand(SimpleDateFormat(it, Locale.JAPANESE).format(date)) }
    }

    /**
     * キーワード（"today", "date", "now", "time" 等）に対応する動的候補を取得します。
     *
     * @param key キーワード
     * @return 動的候補のリスト（該当なしの場合は空リスト）
     */
    fun getDynamicCandidates(key: String?): List<Candidate> {
        if (key == null) return emptyList()

        val now = Calendar.getInstance()
        return when (key.lowercase(Locale.ENGLISH)) {
            "today", "date" -> generateDateCandidates(now)
            "tomorrow", "tdate" -> {
                val cal = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 1) }
                generateDateCandidates(cal)
            }

            "yesterday", "ydate" -> {
                val cal = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -1) }
                generateDateCandidates(cal)
            }

            "now", "time" -> generateTimeCandidates(now)
            "year" -> buildList {
                val date = now.time
                add(createDynamicCand(SimpleDateFormat("yyyy年", Locale.JAPANESE).format(date)))
                add(createDynamicCand(SimpleDateFormat("yyyy", Locale.JAPANESE).format(date)))
                try {
                    val jaJpLocale = Locale("ja", "JP", "JP")
                    add(createDynamicCand(SimpleDateFormat("Gy年", jaJpLocale).format(date)))
                } catch (_: Exception) {
                }
            }

            "month" -> {
                val date = now.time
                listOf("M月", "MM月").map {
                    createDynamicCand(SimpleDateFormat(it, Locale.JAPANESE).format(date))
                }
            }

            "day" -> {
                val date = now.time
                listOf("d日", "dd日").map {
                    createDynamicCand(SimpleDateFormat(it, Locale.JAPANESE).format(date))
                }
            }

            else -> emptyList()
        }
    }

    companion object {
        /**
         * 見出し語（Headword）の大文字・小文字スタイルを判定します。
         *
         * @param headword 入力された見出し語
         * @return [Capitalization] の値
         */
        fun getCapitalization(headword: String?): Capitalization {
            if (headword.isNullOrEmpty()) return Capitalization.LOWER
            val hasUpper = headword.any { it.isUpperCase() }
            val hasLower = headword.any { it.isLowerCase() }
            return when {
                hasUpper && !hasLower -> Capitalization.UPPER
                headword[0].isUpperCase() -> Capitalization.TITLE
                else -> Capitalization.LOWER
            }
        }

        /**
         * 指定されたスタイルに従って候補文字列の大文字・小文字を自動変換します。
         *
         * @param text 変換対象の文字列
         * @param cap 大文字スタイル
         * @return 変換後の文字列
         */
        fun applyCapitalization(text: String?, cap: Capitalization): String? {
            if (text.isNullOrEmpty()) return text
            return when (cap) {
                Capitalization.LOWER -> text
                Capitalization.UPPER -> text.uppercase(Locale.ENGLISH)
                Capitalization.TITLE -> if (text[0].isLowerCase()) text[0].uppercaseChar() + text.substring(1) else text
            }
        }
    }
}

