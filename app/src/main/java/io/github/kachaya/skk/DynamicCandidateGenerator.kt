package io.github.kachaya.skk

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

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
