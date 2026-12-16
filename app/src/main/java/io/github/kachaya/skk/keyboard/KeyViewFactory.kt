package io.github.kachaya.skk.keyboard

import android.content.Context
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.widget.Button
import androidx.core.content.ContextCompat
import io.github.kachaya.skk.InputService
import io.github.kachaya.skk.R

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
     * @return スタイルが適用された Button インスタンス
     */
    @JvmStatic
    fun createKeyButton(context: Context, config: KeyConfig): Button {
        val themedContext = InputService.getThemedContext(context)
        // 機能キー（コードあり）か文字キーかでスタイルと背景を切り替える
        val isFunctional = config.code != KeyConfig.CODE_NONE
        val style = if (isFunctional) R.style.FunctionalKeyButton else R.style.CharacterButton
        val bgRes = if (isFunctional) R.drawable.bg_function_button_selector else R.drawable.bg_character_button_selector

        // ContextThemeWrapper を使用してスタイルを適用した Button を生成
        val b = Button(ContextThemeWrapper(themedContext, style), null, 0)
        b.tag = config
        b.isAllCaps = false
        b.setPadding(0, 0, 0, 0)

        // 背景を明示的に設定（Borderless スタイルによる背景消失の防止）
        b.setBackgroundResource(bgRes)

        // ラベルテキストとフォントサイズを設定
        updateKeyButton(b, config)

        return b
    }

    /**
     * キーボタンの構成（ラベル、フォントサイズ、機能キー用背景・テキスト色）を最新の KeyConfig に更新します。
     *
     * @param b 対象の Button
     * @param config 設定するキーの構成情報
     */
    @JvmStatic
    fun updateKeyButton(b: Button?, config: KeyConfig?) {
        if (b == null) return
        if (config == null) {
            updateKeyLabel(b, "")
            b.tag = null
            return
        }

        b.tag = config
        updateKeyLabel(b, config.label)

        val isFunctional = config.code != KeyConfig.CODE_NONE
        val bgRes = if (isFunctional) R.drawable.bg_function_button_selector else R.drawable.bg_character_button_selector
        b.setBackgroundResource(bgRes)

        val themedContext = InputService.getThemedContext(b.context)
        val textColorRes = if (isFunctional) R.color.function_button_fg else R.color.character_button_fg
        b.setTextColor(ContextCompat.getColor(themedContext, textColorRes))
    }

    /**
     * キーボタンのラベルテキストを設定し、文字数に応じて適切なフォントサイズ（2文字以上は12sp、1文字以下は22sp）を適用します。
     *
     * @param b 対象の Button
     * @param label 設定するラベル文字列
     */
    @JvmStatic
    fun updateKeyLabel(b: Button?, label: String?) {
        if (b == null) return
        b.text = label
        if (label != null && label.length >= 2) {
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        } else {
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        }
    }
}
