package io.github.kachaya.skk.keyboard

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

/**
 * 1つのキーの定義（ラベルとウェイト）を保持するクラスです。
 * 通常・シフト・記号などの各レイアウトは、このオブジェクトの独立したリストとして構成されます。
 */
class KeyConfig @JvmOverloads constructor(
    @JvmField var label: String,
    @JvmField var weight: Float = 1.0f,
    @JvmField var code: Int = CODE_NONE
) {

    /** 機能キーのコンストラクタ（ウェイト 1.0 / ウェイト指定） */
    @JvmOverloads
    constructor(code: Int, weight: Float = 1.0f) : this(getDefaultLabel(code), weight, code)

    /**
     * このキーが長押しによるリピート入力（連打）に対応しているかどうかを判定します。
     *
     * @return リピート入力対応キーなら true
     */
    fun isRepeatable(): Boolean = when (code) {
        CODE_BACKSPACE,
        CODE_LEFT,
        CODE_RIGHT,
        CODE_UP,
        CODE_DOWN -> true
        else -> false
    }

    override fun toString(): String {
        val obj = JSONObject()
        try {
            obj.put("label", label)
            if (weight != 1.0f) {
                obj.put("weight", weight.toDouble())
            }
            if (code != CODE_NONE) {
                obj.put("code", codeToString(code))
            }
        } catch (_: JSONException) {
        }
        return obj.toString()
    }

    companion object {
        // --- Functional Codes ---
        const val CODE_NONE = 0
        const val CODE_SHIFT = 1
        const val CODE_ENTER = 2
        const val CODE_BACKSPACE = 3
        const val CODE_SPACE = 4
        const val CODE_SYM = 5
        const val CODE_CTRL = 6
        const val CODE_TAB = 7
        const val CODE_LEFT = 8
        const val CODE_RIGHT = 9
        const val CODE_UP = 10
        const val CODE_DOWN = 11
        const val CODE_GAP = 12
        const val CODE_ABC = 13
        const val CODE_SHORTCUT = 14 // Graffitiのショートカット
        const val CODE_CANCEL = 15   // Graffitiのキャンセル、右下→左上
        const val CODE_8_2_8 = 16    // Graffitiでは未定義、左下→右上→左下
        const val CODE_10_4_10 = 17  // Graffitiでは未定義、左上→右下→左上
        const val CODE_ESC = 18

        /** ファイル保存用の識別名に変換します */
        @JvmStatic
        fun codeToString(code: Int): String? = when (code) {
            CODE_SHIFT -> "SHIFT"
            CODE_ENTER -> "ENTER"
            CODE_BACKSPACE -> "BACKSPACE"
            CODE_SPACE -> "SPACE"
            CODE_SYM -> "SYM"
            CODE_CTRL -> "CTRL"
            CODE_TAB -> "TAB"
            CODE_LEFT -> "LEFT"
            CODE_RIGHT -> "RIGHT"
            CODE_UP -> "UP"
            CODE_DOWN -> "DOWN"
            CODE_GAP -> "GAP"
            CODE_ABC -> "ABC"
            CODE_ESC -> "ESC"
            else -> null
        }

        /** 識別名からコードに変換します（大文字小文字を区別しません） */
        @JvmStatic
        fun stringToCode(s: String?): Int {
            if (s.isNullOrEmpty()) {
                return CODE_NONE
            }
            return when (s.uppercase(Locale.ROOT)) {
                "SHIFT" -> CODE_SHIFT
                "ENTER" -> CODE_ENTER
                "BACKSPACE" -> CODE_BACKSPACE
                "SPACE" -> CODE_SPACE
                "SYM" -> CODE_SYM
                "CTRL" -> CODE_CTRL
                "TAB" -> CODE_TAB
                "LEFT" -> CODE_LEFT
                "RIGHT" -> CODE_RIGHT
                "UP" -> CODE_UP
                "DOWN" -> CODE_DOWN
                "GAP" -> CODE_GAP
                "ABC" -> CODE_ABC
                "ESC", "ESCAPE" -> CODE_ESC
                else -> CODE_NONE
            }
        }

        /** 各機能のデフォルトの表示ラベルを返します */
        @JvmStatic
        fun getDefaultLabel(code: Int): String = when (code) {
            CODE_SPACE -> "⌴"
            CODE_ENTER -> "⏎"
            CODE_BACKSPACE -> "⌫"
            CODE_SHIFT -> "⇧"
            CODE_CTRL -> "Ctrl"
            CODE_TAB -> "Tab"
            CODE_ESC -> "Esc"
            CODE_LEFT -> "◂"
            CODE_UP -> "▴"
            CODE_DOWN -> "▾"
            CODE_RIGHT -> "▸"
            CODE_SYM -> "@!?"
            CODE_GAP -> "Gap"
            CODE_ABC -> "abc"
            else -> ""
        }

        /**
         * レイアウト（2次元配列）を JSON 形式の文字列に変換します。
         *
         * 各キーを 1 行に配置する人間が読みやすいインデント付きの形式で出力します。
         *
         * @param layout 変換対象のレイアウト配列
         * @return JSON 文字列
         */
        @JvmStatic
        fun layoutToJsonString(layout: Array<Array<KeyConfig>>): String {
            val sb = StringBuilder()
            sb.append("[\n")
            for (i in layout.indices) {
                sb.append("    [\n")
                for (j in layout[i].indices) {
                    val config = layout[i][j]
                    val escapedLabel = config.label.replace("\\", "\\\\").replace("\"", "\\\"")
                    sb.append("      { \"label\": \"").append(escapedLabel).append("\"")
                    if (config.code != CODE_NONE) {
                        sb.append(", \"code\": \"").append(codeToString(config.code)).append("\"")
                    }
                    if (config.weight != 1.0f) {
                        sb.append(", \"weight\": ").append(config.weight)
                    }
                    sb.append(" }")
                    if (j < layout[i].size - 1) {
                        sb.append(",")
                    }
                    sb.append("\n")
                }
                sb.append("    ]")
                if (i < layout.size - 1) {
                    sb.append(",")
                }
                sb.append("\n")
            }
            sb.append("  ]")
            return sb.toString()
        }

        /**
         * 複数のレイアウト（通常・シフト・記号等）を含むマップを、バックアップ用の JSON 形式文字列に変換します。
         *
         * @param layouts 保存するレイアウトのマップ
         * @return JSON 文字列
         */
        @JvmStatic
        fun backupToJsonString(layouts: Map<String, Array<Array<KeyConfig>>>): String {
            val sb = StringBuilder()
            sb.append("{\n")
            val keys = layouts.keys.toList()
            for (i in keys.indices) {
                val key = keys[i]
                sb.append("  \"").append(key).append("\": ")
                val layout = layouts[key] ?: emptyArray()
                sb.append(layoutToJsonString(layout))
                if (i < keys.size - 1) {
                    sb.append(",")
                }
                sb.append("\n")
            }
            sb.append("}")
            return sb.toString()
        }

        /**
         * JSON 文字列からレイアウト（KeyConfig の 2 次元配列）を復元します。
         *
         * 1次元配列（1行のみ）の JSON にも対応し、内部で 2 次元配列に包み直します。
         *
         * @param s パース対象の JSON 文字列
         * @return 復元された KeyConfig[][] 配列
         */
        @JvmStatic
        fun layoutFromAnyString(s: String?): Array<Array<KeyConfig>> {
            if (s.isNullOrEmpty()) {
                return emptyArray()
            }

            return try {
                var json = JSONArray(s)
                if (json.length() > 0 && json.optJSONObject(0) != null) {
                    // 1次元配列（1行のみ）の場合、2次元配列に包み直す
                    val wrapper = JSONArray()
                    wrapper.put(json)
                    json = wrapper
                }
                val rowCount = json.length()
                Array(rowCount) { i ->
                    val jsonRow = json.optJSONArray(i)
                    if (jsonRow == null) {
                        emptyArray()
                    } else {
                        Array(jsonRow.length()) { j ->
                            val obj = jsonRow.optJSONObject(j)
                            if (obj == null) {
                                KeyConfig("")
                            } else {
                                val label = obj.optString("label", "")
                                val weight = obj.optDouble("weight", 1.0).toFloat()
                                val code = if (obj.has("code")) stringToCode(obj.getString("code")) else CODE_NONE
                                KeyConfig(label, weight, code)
                            }
                        }
                    }
                }
            } catch (_: JSONException) {
                // 解析不能な場合は空のレイアウトを返す
                emptyArray()
            }
        }

        /**
         * JSON 文字列から単一の KeyConfig を生成します。
         *
         * @param s 単一キーの JSON 文字列
         * @return KeyConfig インスタンス
         */
        @JvmStatic
        fun fromString(s: String): KeyConfig {
            return try {
                val obj = JSONObject(s)
                val label = obj.optString("label", "")
                val weight = obj.optDouble("weight", 1.0).toFloat()
                val code = if (obj.has("code")) stringToCode(obj.getString("code")) else CODE_NONE
                KeyConfig(label, weight, code)
            } catch (_: Exception) {
                KeyConfig("", 1.0f)
            }
        }
    }
}
