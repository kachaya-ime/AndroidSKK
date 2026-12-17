package io.github.kachaya.keyboard

import android.view.inputmethod.EditorInfo

/**
 * キーコードやキー種別、エディタのアクション状態に応じたキートップ用アイコン（DrawableRes）を解決するオブジェクト。
 */
object KeyIconResolver {

    /**
     * キーコードまたは KeyType に応じたアイコンリソースIDを返します。
     * アイコンが存在しない場合は 0 を返します。
     */
    fun getDrawableResId(
        code: Int,
        editorInfo: EditorInfo? = null,
        defaultResId: Int = 0
    ): Int {
        if (defaultResId != 0 && code != KeyConfig.CODE_ENTER) {
            return defaultResId
        }
        return when (code) {
            KeyConfig.CODE_BACKSPACE -> R.drawable.kb_ic_backspace_24
            KeyConfig.CODE_SPACE -> R.drawable.kb_ic_space_bar_24
            KeyConfig.CODE_ENTER -> getEnterKeyDrawableResId(editorInfo)
            else -> defaultResId
        }
    }

    /**
     * KeyType に応じたアイコンリソースIDを返します。
     */
    fun getDrawableResId(
        type: KeyType,
        editorInfo: EditorInfo? = null,
        defaultResId: Int = 0
    ): Int {
        if (defaultResId != 0 && type != KeyType.ENTER) {
            return defaultResId
        }
        return when (type) {
            KeyType.BACKSPACE, KeyType.NIKO_BACKSPACE -> R.drawable.kb_ic_backspace_24
            KeyType.SPACE -> R.drawable.kb_ic_space_bar_24
            KeyType.ENTER -> getEnterKeyDrawableResId(editorInfo)
            KeyType.EMOJI -> R.drawable.kb_ic_emoji_emotions_24
            else -> defaultResId
        }
    }

    /**
     * エディタの imeOptions に適した Enter キーアイコンを返します（検索、送信、改行など）。
     */
    fun getEnterKeyDrawableResId(editorInfo: EditorInfo?): Int {
        if (editorInfo == null) return R.drawable.kb_ic_keyboard_return_24

        val inputType = editorInfo.inputType
        val isMultiline = (inputType and EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) != 0

        if (isMultiline) {
            return R.drawable.kb_ic_keyboard_return_24
        }

        return when (editorInfo.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> R.drawable.kb_ic_search_24
            EditorInfo.IME_ACTION_SEND -> R.drawable.kb_ic_send_24
            EditorInfo.IME_ACTION_GO -> R.drawable.kb_ic_arrow_circle_right_24
            EditorInfo.IME_ACTION_NEXT -> R.drawable.kb_ic_navigate_next_24
            EditorInfo.IME_ACTION_DONE -> R.drawable.kb_ic_done_24
            else -> R.drawable.kb_ic_keyboard_return_24
        }
    }
}
