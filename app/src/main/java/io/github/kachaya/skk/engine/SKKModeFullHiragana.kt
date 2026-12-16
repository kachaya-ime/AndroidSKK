package io.github.kachaya.skk.engine

/**
 * 全角ひらがなモードを管理するオブジェクトです。
 *
 * SKK の標準的な入力モードであり、ローマ字入力を受け取り、全角のひらがなへと変換を行います。
 */
data object SKKModeFullHiragana : SKKMode {

    override val icon: SKKIcon = SKKIcon.FULL_HIRAGANA

    override val text: String = "あ"

    /**
     * キー入力をローマ字かな変換エンジンへ渡します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param code    入力されたキーの Unicode コードポイント
     */
    override fun processKey(context: SKKEngine, code: Int) {
        context.processRomaji(code)
    }

    /**
     * 与えられたテキストを変換せずにそのまま返します。
     *
     * @param text 変換対象の CharSequence
     * @return そのままの CharSequence
     */
    override fun convertText(text: CharSequence): CharSequence = text

    /**
     * ひらがなモードからのトグル先を取得します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return [SKKModeFullKatakana]
     */
    override fun getToggledKanaMode(context: SKKEngine): SKKMode = SKKModeFullKatakana
}
