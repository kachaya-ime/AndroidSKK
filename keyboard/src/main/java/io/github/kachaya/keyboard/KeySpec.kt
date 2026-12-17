package io.github.kachaya.keyboard

enum class QwertyMode {
    NORMAL,
    SHIFT,
    SYMBOL,
    CTRL
}

/**
 * 1つのキーの仕様を表すデータクラス (テーブル駆動レイアウト用)
 */
data class KeySpec(
    val normalText: String = "",
    val shiftText: String = normalText.uppercase(),
    val symbolText: String = normalText,
    val ctrlText: String = normalText,
    val subText: String = "",
    val subText2: String = "",
    val normalType: KeyType = KeyType.CHARACTER,
    val shiftType: KeyType = normalType,
    val symbolType: KeyType = normalType,
    val ctrlType: KeyType = normalType,
    val weight: Float = 1f,
    val textSize: Float = 22f,
    val repeatable: Boolean = false,
    val drawableResId: Int = 0
) {
    constructor(
        text: String,
        type: KeyType,
        drawableResId: Int,
        weight: Float = 1f,
        textSize: Float = 22f,
        repeatable: Boolean = false
    ) : this(
        normalText = text,
        shiftText = text,
        symbolText = text,
        ctrlText = text,
        normalType = type,
        shiftType = type,
        symbolType = type,
        ctrlType = type,
        weight = weight,
        textSize = textSize,
        repeatable = repeatable,
        drawableResId = drawableResId
    )

    constructor(
        text: String,
        subText: String = "",
        subText2: String = "",
        shiftText: String = text.uppercase(),
        weight: Float = 1f,
        textSize: Float = 22f
    ) : this(
        normalText = text,
        shiftText = shiftText,
        symbolText = text,
        ctrlText = text,
        subText = subText,
        subText2 = subText2,
        normalType = KeyType.CHARACTER,
        shiftType = KeyType.CHARACTER,
        symbolType = KeyType.CHARACTER,
        ctrlType = KeyType.CHARACTER,
        weight = weight,
        textSize = textSize
    )

    constructor(
        text: String,
        type: KeyType,
        subText: String = "",
        subText2: String = "",
        weight: Float = 1f,
        textSize: Float = 22f,
        repeatable: Boolean = false
    ) : this(
        normalText = text,
        shiftText = text,
        symbolText = text,
        ctrlText = text,
        subText = subText,
        subText2 = subText2,
        normalType = type,
        shiftType = type,
        symbolType = type,
        ctrlType = type,
        weight = weight,
        textSize = textSize,
        repeatable = repeatable
    )

    companion object {
        fun gap(weight: Float = 1f): KeySpec = KeySpec(
            normalType = KeyType.GAP,
            shiftType = KeyType.GAP,
            symbolType = KeyType.GAP,
            ctrlType = KeyType.GAP,
            weight = weight
        )
    }

    fun getType(mode: QwertyMode): KeyType = when (mode) {
        QwertyMode.NORMAL -> normalType
        QwertyMode.SHIFT -> shiftType
        QwertyMode.SYMBOL -> symbolType
        QwertyMode.CTRL -> ctrlType
    }

    fun getText(mode: QwertyMode): String = when (mode) {
        QwertyMode.NORMAL -> normalText
        QwertyMode.SHIFT -> {
            if (shiftType != KeyType.CHARACTER || normalType != KeyType.CHARACTER) {
                if (shiftText == normalText.uppercase()) normalText else shiftText
            } else {
                shiftText
            }
        }

        QwertyMode.SYMBOL -> symbolText
        QwertyMode.CTRL -> ctrlText
    }

    /**
     * 指定されたモードに応じたテキストとタイプを更新した新しい KeySpec を生成します。
     */
    fun withModeValue(mode: QwertyMode, text: String, type: KeyType = KeyType.CHARACTER): KeySpec = when (mode) {
        QwertyMode.NORMAL -> copy(normalText = text, normalType = type)
        QwertyMode.SHIFT -> copy(shiftText = text, shiftType = type)
        QwertyMode.SYMBOL -> copy(symbolText = text, symbolType = type)
        QwertyMode.CTRL -> copy(ctrlText = text, ctrlType = type)
    }
}
