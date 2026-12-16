package io.github.kachaya.skk

/**
 * SVG 形式のジェスチャ辞書データをパースするための一時エントリ構造体です。
 */
data class StrokeRawEntry(
    val a: Int,
    val n: Int,
    val p: Int,
    val svg: String
)
