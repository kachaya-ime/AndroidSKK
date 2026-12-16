package io.github.kachaya.skk.keyboard

import android.content.Context
import android.graphics.Paint
import android.util.Log
import io.github.kachaya.skk.AssetLoader

/**
 * tool 側で生成された emoji.txt を読み込み、グループごとに分類した絵文字アイテムを返すパーサークラスです。
 */
object EmojiParser {
    private const val TAG = "EmojiParser"

    data class EmojiItem(
        val emoji: String,
        val description: String,
        val group: String
    )

    /**
     * emoji.txt を読み込み、グループごとに分類したマップを返します。
     * デバイスのフォントが対応していない（描画不能な）絵文字は自動的にフィルタリングします。
     *
     * @param context コンテキスト
     * @return グループ名をキーとする EmojiItem リストのマップ
     */
    fun parse(context: Context): Map<String, List<EmojiItem>> {
        val text = AssetLoader.loadAssetString(context, "emoji.txt")
            ?: return getFallbackEmojis()

        val groupMap = linkedMapOf<String, MutableList<EmojiItem>>()
        val paint = Paint()

        try {
            var currentGroup = "Smileys & Emotion"
            var currentItems: MutableList<EmojiItem>? = null
            for (rawLine in text.lineSequence()) {
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty()) continue
                if (trimmed.startsWith("# ")) {
                    currentGroup = trimmed.substring(2).trim()
                    currentItems = mutableListOf()
                    groupMap[currentGroup] = currentItems
                    continue
                }
                val items = currentItems ?: mutableListOf<EmojiItem>().also {
                    currentItems = it
                    groupMap[currentGroup] = it
                }
                // デバイスのフォントで描画可能な絵文字のみ追加
                if (paint.hasGlyph(trimmed)) {
                    items.add(EmojiItem(trimmed, "", currentGroup))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse emoji.txt", e)
        }

        // 絵文字が1つもない空のグループを除去
        groupMap.entries.removeAll { it.value.isEmpty() }

        return groupMap.ifEmpty { getFallbackEmojis() }
    }

    private fun getFallbackEmojis(): Map<String, List<EmojiItem>> = linkedMapOf(
        "Smileys & Emotion" to listOf(
            EmojiItem("😀", "grinning face", "Smileys & Emotion"),
            EmojiItem("😂", "face with tears of joy", "Smileys & Emotion"),
            EmojiItem("😍", "smiling face with heart-eyes", "Smileys & Emotion"),
            EmojiItem("👍", "thumbs up", "People & Body"),
            EmojiItem("❤️", "red heart", "Smileys & Emotion")
        )
    )
}
