package io.github.kachaya.keyboard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// assets/layouts/*.json または保存された JSON 文字列から画面キーボード定義をパース・シリアライズするユーティリティクラス。
// KeySpec の 2次元配列（行×キー）と JSON との相互変換を提供します。
object KeyboardLayoutParser {

    private val cache = mutableMapOf<String, List<List<KeySpec>>>()

    fun parseFromAsset(context: Context, assetPath: String): List<List<KeySpec>> {
        cache[assetPath]?.let { return it }

        val jsonString = try {
            context.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            return emptyList()
        }

        val parsed = parse(context, jsonString)
        if (parsed.isNotEmpty()) {
            cache[assetPath] = parsed
        }
        return parsed
    }

    fun parse(context: Context, jsonString: String): List<List<KeySpec>> {
        val root = try {
            JSONObject(jsonString)
        } catch (_: Exception) {
            return emptyList()
        }

        val rowsArray = root.optJSONArray("rows") ?: return emptyList()
        val result = mutableListOf<List<KeySpec>>()

        for (i in 0 until rowsArray.length()) {
            val rowArray = rowsArray.optJSONArray(i) ?: continue
            val rowSpecs = mutableListOf<KeySpec>()

            for (j in 0 until rowArray.length()) {
                val keyObj = rowArray.optJSONObject(j) ?: continue

                val normalText = keyObj.optString("normal", "")
                val shiftText = keyObj.optString(
                    "shift",
                    if (normalText.length == 1 && normalText[0].isLowerCase()) normalText.uppercase() else normalText
                )
                val symbolText = keyObj.optString("symbol", normalText)
                val ctrlText = keyObj.optString("ctrl", normalText)

                val normalTypeName = keyObj.optString("normalType", keyObj.optString("action", "CHARACTER"))
                val normalType = parseKeyType(normalTypeName)

                val shiftTypeName = keyObj.optString("shiftType", normalTypeName)
                val shiftType = parseKeyType(shiftTypeName)

                val symbolTypeName = keyObj.optString("symbolType", normalTypeName)
                val symbolType = parseKeyType(symbolTypeName)

                val ctrlTypeName = keyObj.optString("ctrlType", normalTypeName)
                val ctrlType = parseKeyType(ctrlTypeName)

                val weight = keyObj.optDouble("weight", 1.0).toFloat()
                val repeatable = keyObj.optBoolean("repeatable", false)
                val textSize = keyObj.optDouble("textSize", 22.0).toFloat()

                val iconName = keyObj.optString("icon", "")
                val drawableResId = if (iconName.isNotEmpty()) {
                    context.resources.getIdentifier(iconName, "drawable", context.packageName)
                } else {
                    0
                }

                val keySpec = KeySpec(
                    normalText = normalText,
                    shiftText = shiftText,
                    symbolText = symbolText,
                    ctrlText = ctrlText,
                    normalType = normalType,
                    shiftType = shiftType,
                    symbolType = symbolType,
                    ctrlType = ctrlType,
                    weight = weight,
                    textSize = textSize,
                    repeatable = repeatable,
                    drawableResId = drawableResId
                )
                rowSpecs.add(keySpec)
            }
            result.add(rowSpecs)
        }
        return result
    }

    /**
     * 2次元の KeySpec リストを JSON 文字列にシリアライズします（カスタマイズ保存用）。
     */
    fun toJson(name: String, layout: List<List<KeySpec>>): String {
        val root = JSONObject()
        root.put("name", name)
        val rowsArray = JSONArray()

        for (row in layout) {
            val rowArray = JSONArray()
            for (spec in row) {
                val obj = JSONObject()
                if (spec.normalText.isNotEmpty()) obj.put("normal", spec.normalText)
                if (spec.shiftText.isNotEmpty() && spec.shiftText != spec.normalText) obj.put("shift", spec.shiftText)
                if (spec.symbolText.isNotEmpty() && spec.symbolText != spec.normalText) obj.put("symbol", spec.symbolText)
                if (spec.ctrlText.isNotEmpty() && spec.ctrlText != spec.normalText) obj.put("ctrl", spec.ctrlText)

                if (spec.normalType != KeyType.CHARACTER) obj.put("normalType", spec.normalType.name)
                if (spec.shiftType != spec.normalType) obj.put("shiftType", spec.shiftType.name)
                if (spec.symbolType != spec.normalType) obj.put("symbolType", spec.symbolType.name)
                if (spec.ctrlType != spec.normalType) obj.put("ctrlType", spec.ctrlType.name)

                if (spec.weight != 1.0f) obj.put("weight", spec.weight.toDouble())
                if (spec.repeatable) obj.put("repeatable", true)
                if (spec.textSize != 22.0f) obj.put("textSize", spec.textSize.toDouble())

                rowArray.put(obj)
            }
            rowsArray.put(rowArray)
        }
        root.put("rows", rowsArray)
        return root.toString(2)
    }

    private fun parseKeyType(typeName: String): KeyType {
        return try {
            KeyType.valueOf(typeName.uppercase())
        } catch (e: Exception) {
            KeyType.CHARACTER
        }
    }
}
