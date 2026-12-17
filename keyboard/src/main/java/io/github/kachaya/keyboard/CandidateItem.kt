package io.github.kachaya.keyboard

/**
 * 候補表示（CandidateRenderer 等）に渡す変換候補アイテムの共通モデル。
 */
data class CandidateItem(
    val text: String,
    val annotation: String? = null,
    val isUserDict: Boolean = false
)
