package io.github.kachaya.ime.zenz

/**
 * Zenz かな漢字変換エンジンが出力する変換候補データモデルです。
 */
class ZenzCandidate(
    val reading: String,
    val surface: String,
    alignments: List<AlignmentPair>?
) {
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
     * 読みと表記の文節/ブロックごとの対応関係（アライメント）を表すクラスです。
     */
    data class AlignmentPair(
        val reading: String,
        val surface: String
    ) {
        override fun toString(): String = "$reading|$surface"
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
        if (other == null || javaClass != other.javaClass) return false
        other as ZenzCandidate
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

    override fun toString(): String {
        return "ZenzCandidate{reading='$reading', surface='$surface', alignments=$alignments}"
    }

    companion object {
        /**
         * 新しい変換候補インスタンスを自動アライメント解析を行って構築します。
         *
         * @param reading 読み文字列（ひらがな）
         * @param surface 変換後の表記文字列
         * @return 自動アライメントが解析・設定された ZenzCandidate オブジェクト
         */
        @JvmStatic
        fun create(reading: String, surface: String): ZenzCandidate {
            return ZenzCandidate(reading, surface)
        }

        // --- 内部アライメント自動抽出ロジック ---

        /**
         * 入力された読みと表記から自動アライメントを解析・抽出します。
         */
        @JvmStatic
        fun alignReadingAndSurface(reading: String?, surface: String?): List<AlignmentPair> {
            val alignments = ArrayList<AlignmentPair>()
            if (reading.isNullOrEmpty() || surface.isNullOrEmpty()) {
                return alignments
            }

            val normReading = toWideKatakana(reading)
            val segments = segmentSurface(surface)

            var readingIdx = 0
            val nReading = normReading.length

            for (i in segments.indices) {
                val seg = segments[i]
                val isKanji = isKanjiBlock(seg)

                if (!isKanji) {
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
                    val nextAnchor = if (i + 1 < segments.size) {
                        toWideKatakana(segments[i + 1])
                    } else {
                        null
                    }

                    var endIdx = nReading
                    if (!nextAnchor.isNullOrEmpty()) {
                        val anchorPos = normReading.indexOf(nextAnchor, readingIdx + 1)
                        if (anchorPos != -1) {
                            endIdx = anchorPos
                        }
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
                val last = alignments[alignments.size - 1]
                val extraReading = reading.substring(readingIdx)
                alignments[alignments.size - 1] = AlignmentPair(last.reading + extraReading, last.surface)
            }

            return alignments
        }

        private fun isKanjiBlock(str: String?): Boolean {
            if (str.isNullOrEmpty()) {
                return false
            }
            val codePoint = str.codePointAt(0)
            return Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN ||
                codePoint in 0x4E00..0x9FFF ||
                codePoint in 0x3400..0x4DBF ||
                codePoint == 0x3005 // 々
        }

        private fun segmentSurface(surface: String?): List<String> {
            val segments = ArrayList<String>()
            if (surface.isNullOrEmpty()) {
                return segments
            }

            val sb = StringBuilder()
            var currentIsKanji = isKanjiBlock(surface[0].toString())

            for (c in surface) {
                val isK = isKanjiBlock(c.toString())
                if (isK == currentIsKanji) {
                    sb.append(c)
                } else {
                    if (sb.isNotEmpty()) {
                        segments.add(sb.toString())
                        sb.setLength(0)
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

        private fun toWideKatakana(input: String): String {
            val sb = StringBuilder(input.length)
            for (c in input) {
                if (c in 'ぁ'..'ゖ') {
                    sb.append((c.code + 0x60).toChar())
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }
    }
}
