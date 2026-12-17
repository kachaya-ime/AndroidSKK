package io.github.kachaya.keyboard

import android.widget.PopupWindow

/**
 * [InputView] とホストとなる IME サービス（InputMethodService 等）との間で
 * イベントや状態連携を行うためのコールバックリスナーインターフェース。
 */
interface InputViewListener {

    /** 候補バーまたは展開候補がタップされたときの通知 */
    fun onCandidatePicked(index: Int)

    /** 画面キーボードからのキーアクション操作通知 */
    fun onKeyAction(action: KeyAction)

    /** 物理キーボードが接続されているかどうか */
    fun hasHardwareKeyboardConnected(): Boolean = false

    /** フローティング候補表示が有効かどうか */
    fun isFloatingCandidateEnabled(): Boolean = false

    /** UI再同期や再描画のリクエスト通知 */
    fun requestUIUpdate() {}

    /** カーソル位置のY座標上端（フローティングポップアップ用、任意） */
    val cursorTop: Float get() = 0f

    /** カーソル位置のY座標下端（フローティングポップアップ用、任意） */
    val cursorBottom: Float get() = 0f

    /** カーソルが非表示状態かどうか（任意） */
    val isCursorInvisible: Boolean get() = false

    /** 現在選択中の候補インデックス（任意） */
    var candidateIndex: Int
        get() = 0
        set(value) {}
}

/**
 * カーソル追従またはポップアップ候補表示を外部から差し込むためのインターフェース。
 */
interface CandidatePopupHandler {
    val candidatePopup: PopupWindow?
    fun hideFloatingCandidates() {}
    fun hideFullWidthCandidatePopup() {}
    fun updateCandidatePopupPosition() {}
    fun navigateCandidateFlexbox2D(dRow: Int, dCol: Int) {}
    fun showCandidateFlexboxPopup(header: String?, items: List<String>?, selectedIdx: Int) {}
}
