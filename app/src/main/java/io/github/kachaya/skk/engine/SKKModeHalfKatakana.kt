package io.github.kachaya.skk.engine

/**
 * 半角カタカナモード（JISX0201）を管理するオブジェクトです。
 *
 * ローマ字入力を受け取り、半角のカタカナへと変換を行います。
 * 確定済みのテキストや辞書からの候補を半角カタカナへ変換する振る舞いを持ちます。
 */
data object SKKModeHalfKatakana : SKKMode {

    override val icon: SKKIcon = SKKIcon.HALF_KATAKANA

    override val text: String = "ｶﾅ"

    /**
     * キー入力をローマ字かな変換エンジンへ渡し、半角カタカナ変換プロセスを継続します。
     *
     * @param context SKKエンジンのコンテキスト
     * @param code    入力されたキーの Unicode コードポイント
     */
    override fun processKey(context: SKKEngine, code: Int) {
        context.processRomaji(code)
    }

    /**
     * 与えられたテキストを半角カタカナへ変換します。
     * 濁点や半濁点は 2 文字（例: 「ガ」→「ｶﾞ」）に分解されます。
     *
     * @param text 変換対象のテキスト
     * @return 半角カタカナへ変換された CharSequence
     */
    override fun convertText(text: CharSequence): CharSequence =
        RomajiConverter.toHalfKatakana(text)

    /**
     * 半角カタカナモードからのトグル先を取得します。
     *
     * @param context SKKエンジンのコンテキスト
     * @return [SKKModeFullHiragana]
     */
    override fun getToggledKanaMode(context: SKKEngine): SKKMode = SKKModeFullHiragana
}
