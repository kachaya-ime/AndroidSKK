package io.github.kachaya.skk.keyboard

import android.content.Context
import android.graphics.Paint
import android.util.Log
import io.github.kachaya.skk.AssetLoader
import java.io.BufferedReader
import java.io.StringReader

/**
 * tool 側で生成された emoji.txt を読み込み、グループごとに分類した絵文字アイテムを返すパーサークラスです。
 */
object EmojiParser {
    private const val TAG = "EmojiParser"

    class EmojiItem(
        @JvmField var emoji: String,
        @JvmField var description: String,
        @JvmField var group: String
    )

    /**
     * emoji.txt を読み込み、グループごとに分類したマップを返します。
     * デバイスのフォントが対応していない（描画不能な）絵文字は自動的にフィルタリングします。
     *
     * @param context コンテキスト
     * @return グループ名をキーとする EmojiItem リストのマップ
     */
    @JvmStatic
    fun parse(context: Context): Map<String, List<EmojiItem>> {
        val groupMap = LinkedHashMap<String, MutableList<EmojiItem>>()

        val text = AssetLoader.loadAssetString(context, "emoji.txt")
            ?: return getFallbackEmojis()

        val paint = Paint()

        try {
            BufferedReader(StringReader(text)).use { reader ->
                var currentGroup = "Smileys & Emotion"
                var currentItems: MutableList<EmojiItem>? = null
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val trimmed = line!!.trim()
                    if (trimmed.isEmpty()) continue
                    if (trimmed.startsWith("# ")) {
                        currentGroup = trimmed.substring(2).trim()
                        currentItems = ArrayList()
                        groupMap[currentGroup] = currentItems
                        continue
                    }
                    if (currentItems == null) {
                        currentItems = ArrayList()
                        groupMap[currentGroup] = currentItems
                    }
                    // デバイスのフォントで描画可能な絵文字のみ追加
                    if (paint.hasGlyph(trimmed)) {
                        currentItems.add(EmojiItem(trimmed, "", currentGroup))
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse emoji.txt", e)
        }

        // 絵文字が1つもない空のグループを除去
        groupMap.entries.removeIf { it.value.isEmpty() }

        if (groupMap.isEmpty()) {
            return getFallbackEmojis()
        }

        return groupMap
    }

    private fun getFallbackEmojis(): Map<String, List<EmojiItem>> {
        val map = LinkedHashMap<String, List<EmojiItem>>()
        val smileys = listOf(
            EmojiItem("😀", "grinning face", "Smileys & Emotion"),
            EmojiItem("😂", "face with tears of joy", "Smileys & Emotion"),
            EmojiItem("😍", "smiling face with heart-eyes", "Smileys & Emotion"),
            EmojiItem("👍", "thumbs up", "People & Body"),
            EmojiItem("❤️", "red heart", "Smileys & Emotion")
        )
        map["Smileys & Emotion"] = smileys
        return map
    }
}
