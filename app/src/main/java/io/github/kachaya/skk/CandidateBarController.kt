package io.github.kachaya.skk

import android.content.Context
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.View.GONE
import android.view.View.VISIBLE
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.content.ContextCompat
import com.google.android.flexbox.FlexboxLayout
import kotlin.math.max

/**
 * ソフトウェアキーボード上部の変換候補バー（1行水平スクロール）および
 * 展開時の複数行 Flexbox チップ一覧の表示と操作を管理するコントローラー。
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
    private val isFloatingCandidateEnabled: () -> Boolean,
    private val keyboardTypeProvider: () -> String?
) {
    /** 複数行候補一覧が展開されているかどうか。 */
    var isExpanded: Boolean = false
        private set

    /** 現在表示されている候補ボタンのリスト。 */
    var candidateButtons: List<Button> = emptyList()
        private set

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
     * 候補一覧を折りたたみ状態にします。
     */
    fun collapse() {
        isExpanded = false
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
                    val selectedIdx = candidateButtons.indexOfFirst { it.isSelected }.coerceAtLeast(0)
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
     * 候補ボタンおよび Flexbox チップをすべてクリアします。
     */
    fun clearCandidates() {
        candidatesLayout?.removeAllViews()
        candidateExpandedFlexbox?.removeAllViews()
        candidateButtons = emptyList()
    }

    private fun onClickCandidateButton(v: View) {
        if (hapticEnabled) {
            v.isHapticFeedbackEnabled = true
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        val index = v.tag as? Int ?: return
        onCandidatePicked(index)
    }

    private fun createCandidateButton(
        parent: ViewGroup,
        index: Int,
        text: String,
        isUserDict: Boolean
    ): Button = (LayoutInflater.from(context)
        .inflate(R.layout.candidate_inputview_chip_item, parent, false) as Button).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, adjustedCandidateTextSize)
        if (adjustedCandidateHeight > 0) {
            minHeight = adjustedCandidateHeight
        }
        this.text = text
        if (isUserDict) {
            setTextColor(ContextCompat.getColor(context, R.color.candidate_user_dict_fg))
        }
        setOnClickListener(::onClickCandidateButton)
        tag = index
    }

    /**
     * 文字列リストから候補ボタンを構築します。
     */
    fun setCandidates(candidates: List<String>?) {
        clearCandidates()
        val bar = candidatesLayout ?: return
        val flexbox = candidateExpandedFlexbox ?: return
        if (candidates == null) return

        candidateButtons = candidates.mapIndexed { i, text ->
            createCandidateButton(bar, i, text, isUserDict = false).also { bar.addView(it) }
                .also { flexbox.addView(createCandidateButton(flexbox, i, text, isUserDict = false)) }
        }
        selectCandidate(0)
    }

    /**
     * Candidate オブジェクトのリストから候補ボタンを構築します。
     */
    fun setCandidateObjects(candidates: List<Candidate>?) {
        clearCandidates()
        val bar = candidatesLayout ?: return
        val flexbox = candidateExpandedFlexbox ?: return
        if (candidates == null) return

        val seen = mutableSetOf<String>()
        val filtered = candidates.mapNotNull { c ->
            val label = formatCandidateLabel(c)
            if (seen.add(label)) c to label else null
        }

        candidateButtons = filtered.mapIndexed { i, (c, label) ->
            createCandidateButton(bar, i, label, c.isUserDict).also { bar.addView(it) }
                .also { flexbox.addView(createCandidateButton(flexbox, i, label, c.isUserDict)) }
        }
        selectCandidate(0)
    }

    fun formatCandidateLabel(c: Candidate): String =
        if (showAnnotation && !c.annotation.isNullOrEmpty()) "${c.candidate};${c.annotation}" else c.candidate

    /**
     * 指定されたインデックスの候補を選択状態にし、バーや展開エリアを自動スクロールします。
     */
    fun selectCandidate(index: Int) {
        if (index !in candidateButtons.indices) return
        candidatesView?.post {
            if (index !in candidateButtons.indices) return@post
            candidateButtons.forEachIndexed { i, button ->
                button.isSelected = (i == index)
            }
            val selectedButton = candidateButtons[index]
            val scrollToX = selectedButton.left + (selectedButton.width / 2) - (candidatesView.width / 2)
            candidatesView.scrollTo(scrollToX, 0)

            val flexbox = candidateExpandedFlexbox
            val scroll = candidateExpandedScroll
            if (flexbox != null && scroll != null) {
                for (i in 0 until flexbox.childCount) {
                    flexbox.getChildAt(i).isSelected = (i == index)
                }
                flexbox.getChildAt(index)?.let { selectedChip ->
                    val padding = (8 * context.resources.displayMetrics.density).toInt()
                    val chipTop = selectedChip.top + flexbox.top
                    val chipBottom = chipTop + selectedChip.height
                    val viewHeight = scroll.height

                    if (viewHeight > 0) {
                        when {
                            chipTop < scroll.scrollY + padding ->
                                scroll.smoothScrollTo(0, max(0, chipTop - padding))
                            chipBottom > scroll.scrollY + viewHeight - padding ->
                                scroll.smoothScrollTo(0, chipBottom - viewHeight + padding)
                        }
                    }
                }
            }
        }
    }

    /**
     * 候補バーを表示します。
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
        onExpansionChanged()
    }

    /**
     * 候補バーを非表示（または空表示設定時は空のバーを維持）にします。
     */
    fun hideCandidatesView() {
        isExpanded = false
        val keyboardType = keyboardTypeProvider()
        val showBarWhenEmpty = keepCandidateBarVisible &&
            PrefKeys.KEYBOARD_TYPE_NONE != keyboardType &&
            !isFloatingCandidateEnabled()

        val barVisibility = if (showBarWhenEmpty) VISIBLE else GONE
        candidateBarLayout?.visibility = barVisibility
        candidatesView?.visibility = barVisibility
        btnExpandCandidates?.visibility = GONE
        candidateExpandedScroll?.visibility = GONE
    }
}
