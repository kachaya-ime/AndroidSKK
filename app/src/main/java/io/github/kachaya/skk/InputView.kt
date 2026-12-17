package io.github.kachaya.skk

import android.annotation.SuppressLint
import android.content.Context
import io.github.kachaya.keyboard.CandidateItem
import io.github.kachaya.keyboard.CandidatePopupHandler
import io.github.kachaya.keyboard.InputView as BaseInputView
import io.github.kachaya.keyboard.InputViewListener
import io.github.kachaya.keyboard.KeyAction

/**
 * AndroidSKK 向けの [InputView] 実装。
 *
 * 基底の UI ロジックは `:keyboard` モジュールの [BaseInputView] に委譲し、
 * [InputService] とのイベント送受信および SKK 固有の [CandidatePopupController] とのバインディングを行います。
 */
@SuppressLint("ViewConstructor")
class InputView(
    private val inputService: InputService?,
    themedContext: Context
) : BaseInputView(themedContext) {

    val candidatePopupController: CandidatePopupController = CandidatePopupController(
        context = context,
        anchorProvider = { this },
        inputServiceProvider = { inputService }
    )

    constructor(context: Context) : this(
        context as? InputService,
        InputService.getThemedContext(context)
    )

    init {
        listener = object : InputViewListener {
            override fun onCandidatePicked(index: Int) {
                inputService?.pickCandidateViewManually(index)
            }

            override fun onKeyAction(action: KeyAction) {
                inputService?.executeKeyAction(action)
            }

            override fun hasHardwareKeyboardConnected(): Boolean {
                return inputService?.hasHardwareKeyboardConnected() == true
            }

            override fun isFloatingCandidateEnabled(): Boolean {
                return inputService?.isFloatingCandidateEnabled == true
            }

            override fun requestUIUpdate() {
                inputService?.requestUIUpdate()
            }
        }

        layoutProviderResolver = { layoutId ->
            KeyboardLayoutRegistry.getProvider(layoutId)
        }

        val popupController = candidatePopupController
        candidatePopupHandler = object : CandidatePopupHandler {
            override val candidatePopup get() = popupController.candidatePopup
            override fun hideFloatingCandidates() = popupController.hideFloatingCandidates()
            override fun hideFullWidthCandidatePopup() = popupController.hideFullWidthCandidatePopup()
            override fun updateCandidatePopupPosition() = popupController.updateCandidatePopupPosition()
            override fun navigateCandidateFlexbox2D(dRow: Int, dCol: Int) = popupController.navigateCandidateFlexbox2D(dRow, dCol)
            override fun showCandidateFlexboxPopup(header: String?, items: List<String>?, selectedIdx: Int) =
                popupController.showCandidateFlexboxPopup(header, items, selectedIdx)
        }
    }

    /**
     * [Candidate] リストを [CandidateItem] に変換して候補バーに設定します。
     */
    fun setCandidateObjects(candidates: List<Candidate>?) {
        if (candidates == null) {
            setCandidateItems(null)
            return
        }
        val seen = mutableSetOf<String>()
        val filtered = mutableListOf<CandidateItem>()
        for (c in candidates) {
            val key = "${c.candidate};${c.annotation ?: ""}"
            if (seen.add(key)) {
                filtered.add(CandidateItem(c.candidate, c.annotation, c.isUserDict))
            }
        }
        setCandidateItems(filtered)
    }
}
