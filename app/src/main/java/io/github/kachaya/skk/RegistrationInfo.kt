package io.github.kachaya.skk

/**
 * 単語登録の際に必要な一時情報を保持する構造体クラスです。
 */
class RegistrationInfo(
    /** 登録対象の見出し語（辞書キー）。 */
    var key: String,
    /** 登録対象の送り仮名。 */
    var okurigana: String?,
    /** 登録対象の送り子音（辞書検索用）。 */
    var okuriConsonant: String?,
    /** 登録中の画面に表示されるプロンプト用の見出し語（例: "かな*s"）。 */
    var displayKey: String,
    /** Abbrev 変換からの登録かどうか。 */
    var abbrev: Boolean,
    /** 登録開始時点での入力モード（セッション終了時に復元するため）。 */
    var mode: SKKMode
) {
    /** ユーザーが入力した登録単語本体（バリュー）。 */
    var entry: StringBuilder = StringBuilder()
}
