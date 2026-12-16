package io.github.kachaya.skk

/**
 * SKKの見出し語（Headword）バッファとカーソル位置、文字単位・単語単位の編集操作を管理するクラス。
 *
 * @param onBufferChanged バッファ内容やカーソル位置が変更された際に呼び出されるコールバック（UI更新用）
 */
class HeadwordBuffer(
    private val onBufferChanged: () -> Unit = {}
) {
    /** 見出し語の文字列バッファ。 */
    val text: StringBuilder = StringBuilder()

    /** 見出し語バッファ内での内部カーソル位置。 */
    var cursorPos: Int = 0
        private set

    /** カーソルが手動で移動されたかどうか。 */
    var isCursorMoved: Boolean = false
        private set

    /** 後続の見出し語（カーソル分割時に退避される文字列）。 */
    var remainingHeadword: String? = null

    /**
     * 見出し語のカーソル位置（0 ～ text.length）。
     */
    var cursor: Int
        get() = if (!isCursorMoved) text.length else cursorPos.coerceIn(0, text.length)
        set(value) {
            cursorPos = value.coerceIn(0, text.length)
            isCursorMoved = true
            onBufferChanged()
        }

    val length: Int
        get() = text.length

    fun isEmpty(): Boolean = text.isEmpty()

    fun isNotEmpty(): Boolean = text.isNotEmpty()

    fun clear() {
        text.setLength(0)
        resetCursor()
        remainingHeadword = null
    }

    fun set(newText: String) {
        text.setLength(0)
        text.append(newText)
        resetCursor()
        onBufferChanged()
    }

    fun append(str: String) {
        text.append(str)
        if (!isCursorMoved) {
            cursorPos = text.length
        }
        onBufferChanged()
    }

    fun moveCursor(delta: Int) {
        cursor += delta
    }

    fun insert(inserted: String?) {
        if (inserted.isNullOrEmpty()) return
        if (!isCursorMoved) {
            text.append(inserted)
            cursorPos = text.length
        } else {
            val pos = cursor
            text.insert(pos, inserted)
            cursorPos = pos + inserted.length
        }
        onBufferChanged()
    }

    fun deleteCharBeforeCursor(): Boolean {
        val pos = cursor
        if (pos > 0) {
            text.delete(pos - 1, pos)
            cursorPos = pos - 1
            onBufferChanged()
            return true
        }
        return false
    }

    fun deleteCharAfterCursor(): Boolean {
        val pos = cursor
        if (pos < text.length) {
            text.delete(pos, pos + 1)
            onBufferChanged()
            return true
        }
        return false
    }

    fun killToLineEnd(): Boolean {
        val pos = cursor
        if (pos < text.length) {
            text.delete(pos, text.length)
            onBufferChanged()
            return true
        }
        return false
    }

    fun killToLineStart(): Boolean {
        val pos = cursor
        if (pos > 0) {
            text.delete(0, pos)
            cursorPos = 0
            onBufferChanged()
            return true
        }
        return false
    }

    fun killWordBackward(): Boolean {
        val pos = cursor
        if (pos <= 0) return false

        val s = text.substring(0, pos)
        var i = s.length - 1
        while (i >= 0 && s[i].isWhitespace()) {
            i--
        }
        if (i < 0) {
            text.delete(0, pos)
            cursorPos = 0
            onBufferChanged()
            return true
        }
        val charType = getCharType(s[i])
        while (i >= 0 && !s[i].isWhitespace() && getCharType(s[i]) == charType) {
            i--
        }
        val start = i + 1
        text.delete(start, pos)
        cursorPos = start
        onBufferChanged()
        return true
    }

    fun resetCursor() {
        cursorPos = text.length
        isCursorMoved = false
    }

    fun restoreRemaining() {
        val remaining = remainingHeadword ?: return
        val currentLen = text.length
        text.append(remaining)
        remainingHeadword = null
        cursorPos = currentLen
        isCursorMoved = true
        onBufferChanged()
    }

    override fun toString(): String = text.toString()

    companion object {
        fun getCharType(c: Char): Int = when {
            c.isWhitespace() -> 0
            c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' -> 1
            c in '\u3040'..'\u309F' -> 2
            c in '\u30A0'..'\u30FF' -> 3
            c in '\u4E00'..'\u9FAF' -> 4
            else -> 5
        }
    }
}
