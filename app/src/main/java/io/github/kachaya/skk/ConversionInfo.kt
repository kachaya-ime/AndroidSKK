package io.github.kachaya.skk

/**
 * 再変換（確定取り消し）を可能にするための直近の変換情報を保持するデータクラスです。
 */
data class ConversionInfo(
    /** 確定された候補文字列。 */
    val candidate: String,
    /** 確定時に使用していた候補リスト全体。 */
    val list: MutableList<Candidate>,
    /** 選択された項目のインデックス。 */
    val index: Int,
    /** 使用された見出し語（Headword）。 */
    val headword: String,
    /** 使用された送り仮名。 */
    val okurigana: String?,
    /** 使用された送り子音。 */
    val okuriConsonant: String?,
    /** Abbrev モードであったかどうか。 */
    val abbrev: Boolean,
    /** 確定時の入力モード。 */
    val mode: SKKMode
)
