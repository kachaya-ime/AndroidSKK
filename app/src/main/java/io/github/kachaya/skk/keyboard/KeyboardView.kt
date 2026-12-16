package io.github.kachaya.skk.keyboard

import android.content.Context
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import androidx.preference.PreferenceManager

/**
 * すべてのソフトウェアキーボードビューの基底抽象クラスです。
 *
 * 共通のリスナー管理、触覚フィードバック（バイブレーション）、および修飾キー状態の更新インターフェースを提供します。
 */
abstract class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    /** キーアクションの通知先リスナー。 */
    @JvmField
    var mListener: OnKeyActionListener? = null

    /** 触覚フィードバックが有効かどうか。 */
    protected var mHapticEnabled: Boolean = false

    /**
     * キーアクションリスナーを設定します。
     *
     * @param listener リスナー
     */
    fun setOnKeyActionListener(listener: OnKeyActionListener?) {
        mListener = listener
    }

    /**
     * キーボードの行の高さを設定します。
     *
     * サブクラスでレイアウトの再構築が必要な場合にオーバーライドします。
     *
     * @param height 行の高さ（ピクセル）
     */
    open fun setRowHeight(height: Int) {
        // サブクラスで必要に応じて実装
    }

    /**
     * 共有設定から最新の設定（触覚フィードバックの有無等）を読み込みます。
     * サブクラスでオーバーライドする場合は super.readPrefs() を呼び出す必要があります。
     */
    open fun readPrefs() {
        mHapticEnabled = PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean("haptic_feedback", true)
    }

    /**
     * キーボードの修飾キー状態（Shift, Ctrl 等）を反映させます。
     *
     * @param state 新しい状態
     */
    abstract fun updateState(state: KeyboardState)

    /**
     * 設定で有効な場合のみ、指定されたビューに対して触覚フィードバック（キー押下バイブ）を実行します。
     *
     * @param v 対象のビュー
     */
    protected open fun performHapticFeedback(v: View) {
        if (mHapticEnabled) {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }
}
