package io.github.kachaya.skk

/**
 * 読みと表記の文節/ブロックごとの対応関係（アライメント）を表すクラスです。
 */
data class AlignmentPair(
    val reading: String,
    val surface: String
) {
    override fun toString(): String = "$reading|$surface"
}
