package io.github.kachaya.skk

/**
 * 絵文字データ（文字、説明、グループ名）を保持するデータクラス。
 */
data class EmojiItem(
    val emoji: String,
    val description: String,
    val group: String
)
