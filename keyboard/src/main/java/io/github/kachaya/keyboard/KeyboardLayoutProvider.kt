package io.github.kachaya.keyboard

import android.content.Context
import android.view.View

/**
 * すべての画面キーボードレイアウト（QWERTY, Tablet, Stroke, Emoji 等）の抽象化インターフェース。
 *
 * 単一のキーボードコンテナ（View）に対して、選択されたレイアウトの View 構築および
 * 状態更新（言語モード、修飾キー状態）をプラグイン方式で委任します。
 */
interface KeyboardLayoutProvider {
    /** レイアウト識別名 ("qwerty", "tablet", "stroke", "emoji", "symbol", "niko" 等) */
    val layoutId: String

    /** 設定画面等でユーザーに表示される表示ラベル名 (例: "QWERTY", "Tablet", "ニコタッチ (12キー)") */
    val displayName: String
        get() = layoutId

    /** 高さ計算等に使用するキーボード行数 (例: Standard=5, Stroke=4) */
    val rowCount: Int
        get() = 5

    /** 指定された Context から動的にキーボード行数を取得します */
    fun getRowCount(context: Context): Int = rowCount

    /** キーボード View を構築します */
    fun createContainer(
        context: Context,
        rowHeight: Int,
        onAction: (KeyAction) -> Unit
    ): View

    /** 修飾キー状態（Shift, Ctrl, Sym 等）の変更を通知します */
    fun updateState(state: KeyboardState) {}
}
