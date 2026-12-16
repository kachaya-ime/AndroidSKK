package io.github.kachaya.skk

/**
 * ストローク辞書に含まれる一つのエントリ（文字コードと特徴量）を表すクラスです。
 */
data class StrokeDictionaryEntry(
    /** 文字コード（UnicodeまたはKey定数） */
    val code: Int,
    /** その文字に対応するジェスチャの特徴量 */
    val fv: FeatureVector
)
