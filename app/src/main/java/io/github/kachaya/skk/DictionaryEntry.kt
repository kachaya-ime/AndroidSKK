package io.github.kachaya.skk

/**
 * ユーザー辞書の 1 つのエントリを構造化したデータモデルです。
 */
class DictionaryEntry(
    val candidates: MutableList<String>,
    val okuriBlocks: MutableList<MutableList<String>>
)
