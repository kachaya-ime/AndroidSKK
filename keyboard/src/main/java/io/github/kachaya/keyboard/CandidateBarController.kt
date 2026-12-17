package io.github.kachaya.keyboard

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.View.GONE
import android.view.View.VISIBLE
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.google.android.flexbox.FlexboxLayout
import kotlin.math.max

/**
 * ソフトウェアキーボード上部の変換候補バー（1行水平スクロール）および
 * 展開時の複数行 Flexbox チップ一覧の表示と操作を管理するコントローラー。
 *
 * 描画およびスタイリングには [CandidateRenderer] を使用します。
 */
class CandidateBarController(
    private val context: Context,
    val candidatesLayout: LinearLayout?,
    val candidateBarLayout: View?,
    val candidatesView: HorizontalScrollView?,
    val candidateExpandedScroll: ScrollView?,
    val candidateExpandedFlexbox: FlexboxLayout?,
    val btnExpandCandidates: Button?,
    private val onCandidatePicked: (Int) -> Unit,
    private val onExpansionChanged: () -> Unit,
    private val isFloatingCandidateEnabled: () -> Boolean = { false },
    private val keyboardTypeProvider: () -> String? = { null }
) {
    /** 複数行候補一覧が展開されているかどうか。 */
    var isExpanded: Boolean = false
        private set

    var currentCandidates: List<CandidateItem> = emptyList()
        private set

    /** 現在表示されている候補数。 */
    val candidateCount: Int
        get() = currentCandidates.size

    val hasCandidates: Boolean
        get() = currentCandidates.isNotEmpty()

    /** 互換性のための View リスト。 */
    val candidateButtons: List<View>
        get() = (0 until (candidatesLayout?.childCount ?: 0)).mapNotNull { candidatesLayout?.getChildAt(it) }

    private var selectedIndex: Int = -1

    var hapticEnabled: Boolean = false
    var showAnnotation: Boolean = true
    var keepCandidateBarVisible: Boolean = false

    var adjustedCandidateHeight: Int = 0
    var adjustedCandidateTextSize: Float = 0f

    init {
        btnExpandCandidates?.setOnClickListener {
            toggleExpanded()
        }
    }

    /**
     * 候補一覧の展開／折りたたみをトグルします。
     */
    fun toggleExpanded() {
        isExpanded = !isExpanded
        onExpansionChanged()
    }

    /**
     * 展開状態に応じて ScrollView の高さや表示切り替えを行います。
     */
    fun updateExpansionUi(expectedKeyboardHeight: Int) {
        if (isExpanded) {
            candidateExpandedScroll?.let { scroll ->
                scroll.layoutParams = scroll.layoutParams.apply { height = expectedKeyboardHeight }
                scroll.visibility = VISIBLE

                scroll.post {
                    val flexbox = candidateExpandedFlexbox ?: return@post
                    val selectedIdx = selectedIndex.coerceAtLeast(0)
                    flexbox.getChildAt(selectedIdx)?.let { selectedChip ->
                        val chipTop = selectedChip.top + flexbox.top
                        val density = context.resources.displayMetrics.density
                        scroll.scrollTo(0, max(0, chipTop - (8 * density).toInt()))
                    }
                }
            }
            btnExpandCandidates?.text = "▲"
        } else {
            candidateExpandedScroll?.visibility = GONE
            btnExpandCandidates?.text = "▼"
        }
    }

    /**
     * 現在の候補一覧をクリアします。
     */
    fun clearCandidates() {
        candidatesLayout?.removeAllViews()
        candidateExpandedFlexbox?.removeAllViews()
        currentCandidates = emptyList()
        selectedIndex = -1
    }

    private fun onCandidateClicked(index: Int) {
        if (hapticEnabled) {
            candidatesLayout?.isHapticFeedbackEnabled = true
            candidatesLayout?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        onCandidatePicked(index)
    }

    private fun dpToPx(dp: Float): Int {
        return (dp * context.resources.displayMetrics.density).toInt()
    }

    /**
     * 現在の候補リストを水平バーと展開領域の両方にレンダリングします。
     */
    private fun renderCurrentCandidates() {
        val bar = candidatesLayout ?: return
        val flexbox = candidateExpandedFlexbox ?: return
        val colors = CandidateColors.from(context)

        // 1. 水平スクロール候補バー
        CandidateRenderer.render(
            container = bar,
            candidates = currentCandidates,
            selectedIndex = selectedIndex,
            colors = colors,
            isSingleRowBar = true,
            dpToPx = ::dpToPx,
            showAnnotation = showAnnotation,
            onItemClick = { idx, _ -> onCandidateClicked(idx) }
        )

        // 2. 展開時 Flexbox 領域
        CandidateRenderer.render(
            container = flexbox,
            candidates = currentCandidates,
            selectedIndex = selectedIndex,
            colors = colors,
            isSingleRowBar = false,
            dpToPx = ::dpToPx,
            showAnnotation = showAnnotation,
            onItemClick = { idx, _ -> onCandidateClicked(idx) }
        )
    }

    /**
     * 文字列リストから候補ボタンを構築します。
     */
    fun setCandidates(candidates: List<String>?) {
        if (candidates == null) {
            clearCandidates()
            return
        }
        currentCandidates = candidates.map { CandidateItem(it) }
        selectedIndex = -1
        renderCurrentCandidates()
    }

    /**
     * [CandidateItem] リストから候補ボタンを構築します。
     */
    fun setCandidateItems(candidates: List<CandidateItem>?) {
        if (candidates == null) {
            clearCandidates()
            return
        }
        currentCandidates = candidates
        selectedIndex = -1
        renderCurrentCandidates()
    }

    /**
     * 指定されたインデックスの候補を選択（ハイライト表示）します。
     */
    fun selectCandidate(index: Int) {
        if (index !in currentCandidates.indices) return
        selectedIndex = index
        renderCurrentCandidates()

        // 選択された候補ボタンが表示領域内に入るよう自動スクロール
        val bar = candidatesLayout ?: return
        val hsv = candidatesView ?: return
        bar.getChildAt(index)?.let { child ->
            val childLeft = child.left
            val childRight = child.right
            val scrollX = hsv.scrollX
            val width = hsv.width

            if (childLeft < scrollX) {
                hsv.smoothScrollTo(childLeft, 0)
            } else if (childRight > scrollX + width) {
                hsv.smoothScrollTo(childRight - width, 0)
            }
        }

        if (isExpanded) {
            val flexbox = candidateExpandedFlexbox
            val scroll = candidateExpandedScroll
            if (flexbox != null && scroll != null) {
                flexbox.getChildAt(index)?.let { selectedChip ->
                    val chipTop = selectedChip.top + flexbox.top
                    val density = context.resources.displayMetrics.density
                    scroll.smoothScrollTo(0, max(0, chipTop - (8 * density).toInt()))
                }
            }
        }
    }

    /**
     * 候補バーを表示します（フローティング候補が有効な場合は非表示に制御）。
     */
    fun showCandidatesView() {
        if (isFloatingCandidateEnabled()) {
            candidateBarLayout?.visibility = GONE
            candidatesView?.visibility = GONE
            btnExpandCandidates?.visibility = GONE
            candidateExpandedScroll?.visibility = GONE
            return
        }
        candidateBarLayout?.visibility = VISIBLE
        candidatesView?.visibility = VISIBLE
        btnExpandCandidates?.visibility = VISIBLE
    }

    /**
     * 候補バーを非表示（または空状態表示）にします。
     */
    fun hideCandidatesView() {
        val type = keyboardTypeProvider()
        val showBarWhenEmpty = keepCandidateBarVisible &&
                type != "none" &&
                !isFloatingCandidateEnabled()

        val barVisibility = if (showBarWhenEmpty) VISIBLE else GONE
        candidateBarLayout?.visibility = barVisibility
        candidatesView?.visibility = barVisibility
        btnExpandCandidates?.visibility = GONE
        candidateExpandedScroll?.visibility = GONE
    }
}
