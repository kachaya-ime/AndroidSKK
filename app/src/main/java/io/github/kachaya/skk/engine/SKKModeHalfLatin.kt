package io.github.kachaya.skk.engine

/**
 * 半角英数モード（ASCII）を管理するオブジェクトです。
 *
 * キー入力を受け取り、半角のアルファベットや記号として直接入力（確定）を行います。
 * SKKMode インターフェースにおける標準的な直接入力の振る舞いを実装しています。
 */
data object SKKModeHalfLatin : SKKMode {

    override val icon: SKKIcon = SKKIcon.NONE

    override val text: String = "ab"

    /**
     * キー入力を直接コミットします。
     *
     * @param context SKKエンジンのコンテキスト
     * @param code    入力されたキーの Unicode コードポイント
     */
    override fun processKey(context: SKKEngine, code: Int) {
        val text = String(Character.toChars(code))
        context.commitTextSKK(convertText(text), 1)
    }

    /**
     * 与えられたテキストを変換せずにそのまま返します（半角英数）。
     *
     * @param text 変換対象の CharSequence
     * @return そのままの CharSequence
     */
    override fun convertText(text: CharSequence): CharSequence = text

    /**
     * 半角英数モードはトグル対象のかなモードを持ちません。
     *
     * @param context SKKエンジンのコンテキスト
     * @return null
     */
    override fun getToggledKanaMode(context: SKKEngine): SKKMode? = null
}
