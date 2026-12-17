package io.github.kachaya.keyboard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets

/**
 * アセットフォルダからのデータ読み込みを担当するユーティリティクラスです。
 *
 * 文字列の読み込みに加え、JSON オブジェクトや JSON 配列としてのパース機能を提供します。
 */
object AssetLoader {
    /**
     * 指定されたアセットファイルを UTF-8 文字列として読み込みます。
     *
     * @param context コンテキスト
     * @param fileName アセット内のファイル名（パス）
     * @return ファイルの内容。エラーが発生した場合は null。
     */
    fun loadAssetString(context: Context?, fileName: String): String? {
        val inputStream = openAssetStream(context, fileName) ?: return null
        return runCatching {
            inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                buildString {
                    reader.forEachLine { line ->
                        append(line).append('\n')
                    }
                }
            }
        }.getOrNull()
    }

    private fun openAssetStream(context: Context?, fileName: String): InputStream? {
        context?.let {
            runCatching { it.assets.open(fileName) }.getOrNull()?.let { stream -> return stream }
        }
        AssetLoader::class.java.classLoader?.let { classLoader ->
            classLoader.getResourceAsStream("assets/$fileName")?.let { return it }
            classLoader.getResourceAsStream(fileName)?.let { return it }
        }
        val file = File("src/main/assets/$fileName").takeIf { it.exists() }
            ?: File("app/src/main/assets/$fileName").takeIf { it.exists() }
        return file?.let { runCatching { FileInputStream(it) }.getOrNull() }
    }

    /**
     * 指定されたアセットファイルを読み込み、JSONArray としてパースします。
     *
     * @param context コンテキスト
     * @param fileName アセット内のファイル名
     * @return パースされた JSONArray。エラーまたはファイル不在時は null。
     */
    fun loadJsonArray(context: Context?, fileName: String): JSONArray? =
        loadAssetString(context, fileName)?.let { runCatching { JSONArray(it) }.getOrNull() }

    /**
     * 指定されたアセットファイルを読み込み、JSONObject としてパースします。
     *
     * @param context コンテキスト
     * @param fileName アセット内のファイル名
     * @return パースされた JSONObject。エラーまたはファイル不在時は null。
     */
    fun loadJsonObject(context: Context?, fileName: String): JSONObject? =
        loadAssetString(context, fileName)?.let { runCatching { JSONObject(it) }.getOrNull() }
}
