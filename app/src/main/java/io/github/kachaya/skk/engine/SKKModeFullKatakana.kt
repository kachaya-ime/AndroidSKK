package io.github.kachaya.skk.engine

/**
 * 全角カタカナモードを管理するオブジェクトです。
 *
 * ローマ字入力を受け取り、全角のカタカナへと変換を行います。
 * 確定済みのテキストや辞書からの候補を全角カタカナへ変換する振る舞いを持ちます。
 */
data object SKKModeFullKatakana : SKKMode {

    override val icon: SKKIcon = SKKIcon.FULL_KATAKANA

    override val text: String = "ア"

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
     * 与えられたテキストを全角カタカナへ変換します。
     *
     * @param text 変換対象のテキスト
     * @return 全角カタカナへ変換された CharSequence
     */
    override fun convertText(text: CharSequence): CharSequence =
        RomajiConverter.toWideKatakana(text)

    /**
     * カタカナモードからのトグル先を取得します。
     * 半角カタカナの使用設定が有効な場合は半角カタカナへ、無効な場合はひらがなへ遷移します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return 遷移先の [SKKMode]
     */
    override fun getToggledKanaMode(context: SKKEngine): SKKMode =
        if (context.useJisx0201Kana()) SKKModeHalfKatakana else SKKModeFullHiragana
}
