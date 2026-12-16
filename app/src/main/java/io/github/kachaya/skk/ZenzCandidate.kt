package io.github.kachaya.skk

/**
 * Zenz かな漢字変換エンジンが出力する変換候補データモデルです。
 */
class ZenzCandidate(
    val reading: String,
    val surface: String,
    alignments: List<AlignmentPair>?
) {
    /**
     * 読みと表記の文節/ブロックごとの対応関係（アライメント）を表すクラスです。
     */
    data class AlignmentPair(
        val reading: String,
        val surface: String
    ) {
        override fun toString(): String = "$reading|$surface"
    }

    /**
     * 各ブロックの読みと表記のアライメントリスト
     */
    val alignments: List<AlignmentPair> =
        if (!alignments.isNullOrEmpty()) {
            alignments.toList()
        } else {
            listOf(AlignmentPair(reading, surface))
        }


    /**
     * 新しい変換候補インスタンスを構築します（自動アライメント解析付き）。
     *
     * @param reading 読み文字列（ひらがな）
     * @param surface 変換後の表記文字列
     */
    constructor(reading: String, surface: String) : this(
        reading,
        surface,
        alignReadingAndSurface(reading, surface)
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ZenzCandidate) return false
        return reading == other.reading &&
                surface == other.surface &&
                alignments == other.alignments
    }

    override fun hashCode(): Int {
        var result = reading.hashCode()
        result = 31 * result + surface.hashCode()
        result = 31 * result + alignments.hashCode()
        return result
    }

    override fun toString(): String =
        "ZenzCandidate{reading='$reading', surface='$surface', alignments=$alignments}"

    companion object {
        /**
         * 新しい変換候補インスタンスを自動アライメント解析を行って構築します。
         *
         * @param reading 読み文字列（ひらがな）
         * @param surface 変換後の表記文字列
         * @return 自動アライメントが解析・設定された ZenzCandidate オブジェクト
         */
        fun create(reading: String, surface: String): ZenzCandidate =
            ZenzCandidate(reading, surface)

        // --- 内部アライメント自動抽出ロジック ---

        /**
         * 入力された読みと表記から自動アライメントを解析・抽出します。
         */
        fun alignReadingAndSurface(reading: String?, surface: String?): List<AlignmentPair> {
            if (reading.isNullOrEmpty() || surface.isNullOrEmpty()) {
                return emptyList()
            }

            val alignments = mutableListOf<AlignmentPair>()
            val normReading = toWideKatakana(reading)
            val segments = segmentSurface(surface)

            var readingIdx = 0
            val nReading = normReading.length

            for ((i, seg) in segments.withIndex()) {
                if (!isKanjiBlock(seg)) {
                    val normSeg = toWideKatakana(seg)
                    val matchPos = normReading.indexOf(normSeg, readingIdx)

                    when {
                        matchPos == readingIdx -> {
                            val origReading = reading.substring(readingIdx, minOf(reading.length, readingIdx + seg.length))
                            alignments.add(AlignmentPair(origReading, seg))
                            readingIdx += normSeg.length
                        }

                        matchPos != -1 && matchPos - readingIdx < 8 -> {
                            val matchedReading = reading.substring(readingIdx, minOf(reading.length, matchPos))
                            alignments.add(AlignmentPair(matchedReading, seg))
                            readingIdx = matchPos + normSeg.length
                        }

                        else -> {
                            alignments.add(AlignmentPair(seg, seg))
                        }
                    }
                } else {
                    val nextAnchor = segments.getOrNull(i + 1)?.let(::toWideKatakana)
                    val endIdx = if (!nextAnchor.isNullOrEmpty()) {
                        normReading.indexOf(nextAnchor, readingIdx + 1).takeIf { it != -1 } ?: nReading
                    } else {
                        nReading
                    }

                    if (readingIdx < endIdx) {
                        val matchedReading = reading.substring(readingIdx, minOf(reading.length, endIdx))
                        alignments.add(AlignmentPair(matchedReading, seg))
                        readingIdx = endIdx
                    } else {
                        alignments.add(AlignmentPair("", seg))
                    }
                }
            }

            if (readingIdx < reading.length && alignments.isNotEmpty()) {
                val (lastReading, lastSurface) = alignments.last()
                val extraReading = reading.substring(readingIdx)
                alignments[alignments.lastIndex] = AlignmentPair(lastReading + extraReading, lastSurface)
            }

            return alignments
        }

        private fun isKanjiBlock(str: String?): Boolean {
            if (str.isNullOrEmpty()) return false
            val codePoint = str.codePointAt(0)
            return Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN ||
                    codePoint in 0x4E00..0x9FFF ||
                    codePoint in 0x3400..0x4DBF ||
                    codePoint == 0x3005 // 々
        }

        private fun segmentSurface(surface: String?): List<String> {
            if (surface.isNullOrEmpty()) return emptyList()

            val segments = mutableListOf<String>()
            val sb = StringBuilder()
            var currentIsKanji = isKanjiBlock(surface[0].toString())

            for (c in surface) {
                val isK = isKanjiBlock(c.toString())
                if (isK == currentIsKanji) {
                    sb.append(c)
                } else {
                    if (sb.isNotEmpty()) {
                        segments.add(sb.toString())
                        sb.clear()
                    }
                    sb.append(c)
                    currentIsKanji = isK
                }
            }
            if (sb.isNotEmpty()) {
                segments.add(sb.toString())
            }
            return segments
        }

        private fun toWideKatakana(input: String): String = buildString(input.length) {
            for (c in input) {
                append(if (c in 'ぁ'..'ゖ') (c.code + 0x60).toChar() else c)
            }
        }
    }
}
