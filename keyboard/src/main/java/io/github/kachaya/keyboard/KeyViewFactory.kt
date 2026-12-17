package io.github.kachaya.keyboard

import android.content.Context
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.inputmethod.EditorInfo
import android.widget.Button
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat

/**
 * キーボードの各キー（Button）を生成し、共通のスタイルを適用するためのファクトリクラスです。
 *
 * 実際の入力ビュー（InputView）とカスタマイズ画面（KeyboardCustomizerActivity）の両方で
 * 一貫した見た目を維持するために使用されます。
 */
object KeyViewFactory {

    /**
     * 指定された KeyConfig に基づいて、スタイル適用済みの Button を生成します。
     *
     * @param context コンテキスト
     * @param config キーの構成情報
     * @param editorInfo エディタ情報（Enter キーアイコン解決用）
     * @return スタイルが適用された Button インスタンス
     */
    fun createKeyButton(context: Context, config: KeyConfig, editorInfo: EditorInfo? = null): Button {
        val themedContext = KeyboardThemeManager.getThemedContext(context)
        // 機能キー（コードあり）か文字キーかでスタイルと背景を切り替える
        val isFunctional = config.code != KeyConfig.CODE_NONE
        val style = if (isFunctional) R.style.KbFunctionalKeyButton else R.style.KbCharacterButton
        val bgRes = if (isFunctional) R.drawable.kb_bg_function_button_selector else R.drawable.kb_bg_character_button_selector

        // ContextThemeWrapper を使用してスタイルを適用した Button を生成
        return Button(ContextThemeWrapper(themedContext, style), null, 0).apply {
            tag = config
            isAllCaps = false
            setPadding(0, 0, 0, 0)
            // 背景を明示的に設定（Borderless スタイルによる背景消失の防止）
            setBackgroundResource(bgRes)
            // ラベルテキスト／アイコンとフォントサイズを設定
            updateKeyButton(this, config, editorInfo)
        }
    }

    /**
     * キーボタンの構成（ラベル、アイコン、フォントサイズ、機能キー用背景・テキスト色）を最新の KeyConfig に更新します。
     *
     * @param b 対象の Button
     * @param config 設定するキーの構成情報
     * @param editorInfo エディタ情報（Enter キーアイコン解決用）
     */
    fun updateKeyButton(b: Button?, config: KeyConfig?, editorInfo: EditorInfo? = null) {
        if (b == null) return
        if (config == null) {
            updateKeyLabel(b, "")
            b.setCompoundDrawables(null, null, null, null)
            b.tag = null
            return
        }

        b.tag = config

        val isFunctional = config.code != KeyConfig.CODE_NONE
        val bgRes = if (isFunctional) R.drawable.kb_bg_function_button_selector else R.drawable.kb_bg_character_button_selector
        b.setBackgroundResource(bgRes)

        val themedContext = KeyboardThemeManager.getThemedContext(b.context)
        val textColorRes = if (isFunctional) R.color.kb_function_button_fg else R.color.kb_character_button_fg
        val textColor = ContextCompat.getColor(themedContext, textColorRes)
        b.setTextColor(textColor)

        // キートップアイコンの解決
        val iconRes = KeyIconResolver.getDrawableResId(config.code, editorInfo)
        if (iconRes != 0) {
            val drawable = ContextCompat.getDrawable(themedContext, iconRes)?.mutate()
            if (drawable != null) {
                DrawableCompat.setTint(drawable, textColor)
                val iconSize = (20f * b.resources.displayMetrics.density).toInt()
                drawable.setBounds(0, 0, iconSize, iconSize)
                b.setCompoundDrawables(drawable, null, null, null)
                b.text = "" // アイコン描画時はテキストを空にする
                return
            }
        }

        // アイコンがない場合はテキストラベルを描画
        b.setCompoundDrawables(null, null, null, null)
        updateKeyLabel(b, config.label)
    }

    /**
     * キーボタンのラベルテキストを設定し、文字数に応じて適切なフォントサイズ（2文字以上は12sp、1文字以下は22sp）を適用します。
     *
     * @param b 対象の Button
     * @param label 設定するラベル文字列
     */
    fun updateKeyLabel(b: Button?, label: String?) {
        if (b == null) return
        b.text = label
        val textSizeSp = if (label != null && label.length >= 2) 12f else 22f
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
    }
}
