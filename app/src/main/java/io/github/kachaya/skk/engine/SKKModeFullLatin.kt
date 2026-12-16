package io.github.kachaya.skk.engine

/**
 * 全角英数モード（JISX0208 Latin）を管理するオブジェクトです。
 *
 * キー入力を受け取り、全角のアルファベットや記号として直接入力（確定）を行います。
 */
data object SKKModeFullLatin : SKKMode {

    override val icon: SKKIcon = SKKIcon.FULL_LATIN

    override val text: String = "Ａ"

    /**
     * キー入力を全角に変換して直接コミットします。
     *
     * @param context SKKエンジンのコンテキスト
     * @param code    入力されたキーの Unicode コードポイント
     */
    override fun processKey(context: SKKEngine, code: Int) {
        val text = String(Character.toChars(code))
        context.commitTextSKK(convertText(text), 1)
    }

    /**
     * 与えられたテキストを全角英数へ変換します。
     *
     * @param text 変換対象のテキスト
     * @return 全角英数へ変換された CharSequence
     */
    override fun convertText(text: CharSequence): CharSequence =
        RomajiConverter.toWideLatin(text) ?: ""

    /**
     * 全角英数モードはトグル対象のかなモードを持ちません。
     *
     * @param context SKKエンジンのコンテキスト
     * @return null
     */
    override fun getToggledKanaMode(context: SKKEngine): SKKMode? = null
}
