package io.github.kachaya.skk

import java.util.ArrayDeque
import java.util.Deque

/**
 * SKKの単語登録セッション（再帰的な登録スタック管理）を担当するクラス。
 */
class RegistrationManager {

    /**
     * 単語登録の際に必要な一時情報を保持する構造体クラスです。
     */
    class Info(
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

    /** 単語登録セッションのスタック。 */
    val stack: Deque<Info> = ArrayDeque()

    /** 単語登録スタックが空かどうか。 */
    val isEmpty: Boolean
        get() = stack.isEmpty()

    /**
     * 新しい単語登録セッションをスタックに追加します。
     */
    fun push(info: Info) {
        stack.addFirst(info)
    }

    /**
     * 現在の単語登録セッションを取り出して終了します。
     */
    fun pop(): Info? = stack.pollFirst()

    /**
     * 現在アクティブな単語登録セッションを参照します（取り出しません）。
     */
    fun peek(): Info? = stack.peekFirst()

    /**
     * スタックをクリアします。
     */
    fun clear() {
        stack.clear()
    }
}
