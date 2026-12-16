package io.github.kachaya.skk

/**
 * リストビューに表示するショートカット設定の 1 項目を表すデータクラスです。
 */
data class ShortcutItem(
    val keyCode: Int,
    val title: String,
    val isReserved: Boolean,
    val isSkkStandard: Boolean,
    val summary: String
)
