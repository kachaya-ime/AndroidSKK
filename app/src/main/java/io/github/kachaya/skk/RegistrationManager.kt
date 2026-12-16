package io.github.kachaya.skk

import java.util.ArrayDeque
import java.util.Deque

/**
 * SKKの単語登録セッション（再帰的な登録スタック管理）を担当するクラス。
 */
class RegistrationManager {
    /** 単語登録セッションのスタック。 */
    val stack: Deque<RegistrationInfo> = ArrayDeque()

    /** 単語登録スタックが空かどうか。 */
    val isEmpty: Boolean
        get() = stack.isEmpty()

    /**
     * 新しい単語登録セッションをスタックに追加します。
     */
    fun push(info: RegistrationInfo) {
        stack.addFirst(info)
    }

    /**
     * 現在の単語登録セッションを取り出して終了します。
     */
    fun pop(): RegistrationInfo? = stack.pollFirst()

    /**
     * 現在アクティブな単語登録セッションを参照します（取り出しません）。
     */
    fun peek(): RegistrationInfo? = stack.peekFirst()

    /**
     * スタックをクリアします。
     */
    fun clear() {
        stack.clear()
    }
}
