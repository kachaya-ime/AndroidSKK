package io.github.kachaya.skk

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.View.GONE
import android.view.View.MeasureSpec
import android.view.View.VISIBLE
import android.view.ViewGroup.LayoutParams
import android.view.ViewGroup.MarginLayoutParams
import android.view.ViewTreeObserver
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.flexbox.FlexboxLayout
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 画面上のフローティング候補ポップアップ（Flexbox チップ表示）と2Dナビゲーションを管理するコントローラー。
 */
class CandidatePopupController(
    private val context: Context,
    private val anchorProvider: () -> View,
    private val inputServiceProvider: () -> InputService?
) {
    /** 候補表示用フローティングポップアップウィンドウ。 */
    var candidatePopup: PopupWindow? = null
        private set

    /** ポップアップが表示中かどうか。 */
    val isShowing: Boolean
        get() = candidatePopup?.isShowing == true

    /**
     * フローティング候補表示を非表示にします。
     */
    fun hideFloatingCandidates() {
        hideFullWidthCandidatePopup()
    }

    /**
     * 候補ポップアップウィンドウを閉じます。
     */
    fun hideFullWidthCandidatePopup() {
        candidatePopup?.takeIf { it.isShowing }?.let { popup ->
            runCatching { popup.dismiss() }
        }
    }

    /**
     * カーソル位置や画面サイズの変化に合わせて、フローティング候補ポップアップの表示位置を更新します。
     */
    fun updateCandidatePopupPosition() {
        val popup = candidatePopup?.takeIf { it.isShowing } ?: return
        val inputService = inputServiceProvider()
        if (inputService?.isCursorInvisible == true) {
            runCatching { popup.dismiss() }
            return
        }

        val (x, y, height) = calculateCandidatePopupScreenCoordinates(popup.contentView)
        showPopupAtScreenLocationWithSize(popup, x, y, context.resources.displayMetrics.widthPixels, height)
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun getStatusBarHeight(): Int {
        val anchor = anchorProvider()
        ViewCompat.getRootWindowInsets(anchor)
            ?.getInsets(WindowInsetsCompat.Type.statusBars())
            ?.top
            ?.takeIf { it > 0 }
            ?.let { return it }

        val resourceId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resourceId > 0) context.resources.getDimensionPixelSize(resourceId) else 0
    }

    private fun calculateTopMaxHeight(contentView: View): Int {
        val density = context.resources.displayMetrics.density
        val header = contentView.findViewById<View>(R.id.candidate_header)
        val headerHeight = if (header?.visibility == VISIBLE) header.measuredHeight else 0

        val flexbox = contentView.findViewById<FlexboxLayout>(R.id.candidate_flexbox)
        val rowHeight = if (flexbox != null && flexbox.childCount > 0) {
            val maxChildHeight = (0 until flexbox.childCount)
                .maxOfOrNull { flexbox.getChildAt(it).measuredHeight }
                ?.takeIf { it > 0 }
                ?: (40 * density).toInt()
            val verticalMargin = (flexbox.getChildAt(0)?.layoutParams as? MarginLayoutParams)
                ?.let { it.topMargin + it.bottomMargin }
                ?: (6 * density).toInt()
            maxChildHeight + verticalMargin
        } else {
            (44 * density).toInt()
        }

        // 4 rows of chips + header + padding
        return headerHeight + (4 * rowHeight) + (16 * density).toInt()
    }

    private fun calculateCandidatePopupScreenCoordinates(contentView: View): Triple<Int, Int, Int> {
        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels
        val density = context.resources.displayMetrics.density
        val margin = (2 * density).toInt()

        val anchor = anchorProvider()
        var keyboardTop = screenHeight
        if (anchor.isShown) {
            val loc = IntArray(2)
            anchor.getLocationOnScreen(loc)
            if (loc[1] > 0) keyboardTop = loc[1]
        }

        val inputService = inputServiceProvider()
        val cursorTop = inputService?.cursorTop ?: 0f
        val cursorBottom = inputService?.cursorBottom ?: 0f

        if ((cursorTop == 0f && cursorBottom == 0f) || cursorTop.isNaN() || cursorBottom.isNaN()) {
            contentView.measure(
                MeasureSpec.makeMeasureSpec(screenWidth, MeasureSpec.EXACTLY),
                MeasureSpec.UNSPECIFIED
            )
            val statusBarHeight = getStatusBarHeight()
            val maxAllowedHeight = max((40 * density).toInt(), keyboardTop - statusBarHeight - margin)
            val finalPopupHeight = min(contentView.measuredHeight, maxAllowedHeight)
            val targetY = max(statusBarHeight, keyboardTop - finalPopupHeight - margin)
            return Triple(0, targetY, finalPopupHeight)
        }

        val caretTop = min(cursorTop, cursorBottom)
        val caretBottom = max(cursorTop, cursorBottom)

        val statusBarHeight = getStatusBarHeight()
        val spaceTop = max(0, caretTop.toInt() - statusBarHeight - margin)
        val spaceBottom = max(0, keyboardTop - caretBottom.toInt() - margin)

        val useTop = spaceTop >= spaceBottom
        val chosenSpace = if (useTop) spaceTop else spaceBottom

        contentView.measure(
            MeasureSpec.makeMeasureSpec(screenWidth, MeasureSpec.EXACTLY),
            MeasureSpec.UNSPECIFIED
        )

        val allowedMaxHeight = if (useTop) {
            min(chosenSpace, calculateTopMaxHeight(contentView))
        } else {
            max((40 * density).toInt(), chosenSpace)
        }

        val finalPopupHeight = min(contentView.measuredHeight, allowedMaxHeight)
        val rawTargetY = if (useTop) {
            caretTop.toInt() - finalPopupHeight - margin
        } else {
            caretBottom.toInt() + margin
        }
        val targetY = rawTargetY.coerceIn(statusBarHeight, max(statusBarHeight, keyboardTop - finalPopupHeight))

        return Triple(0, targetY, finalPopupHeight)
    }

    private fun showPopupAtScreenLocationWithSize(
        popup: PopupWindow?,
        screenX: Int,
        screenY: Int,
        width: Int,
        height: Int
    ) {
        val anchor = anchorProvider().rootView ?: anchorProvider()
        if (anchor.windowToken == null || !anchor.isAttachedToWindow) {
            popup?.takeIf { it.isShowing }?.let { runCatching { it.dismiss() } }
            return
        }
        if (popup == null) return

        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val x = screenX - loc[0]
        val y = screenY - loc[1]

        runCatching {
            if (popup.isShowing) {
                popup.update(x, y, width, height)
            } else {
                popup.isClippingEnabled = false
                popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
                popup.update(x, y, width, height)
            }
        }
    }

    /**
     * 2次元（上下左右）方向へ候補選択インデックスを移動します。
     *
     * @param dRow 行移動 (-1 = 上, +1 = 下)
     * @param dCol 列移動 (-1 = 左, +1 = 右)
     */
    fun navigateCandidateFlexbox2D(dRow: Int, dCol: Int) {
        val popup = candidatePopup?.takeIf { it.isShowing } ?: return
        val flexbox = popup.contentView?.findViewById<FlexboxLayout>(R.id.candidate_flexbox)
        if (flexbox == null || flexbox.childCount == 0) return

        val count = flexbox.childCount
        val inputService = inputServiceProvider()
        val currentIdx = inputService?.candidateIndex ?: 0

        if (dCol != 0) {
            val nextIdx = currentIdx + if (dCol > 0) 1 else -1
            if (nextIdx in 0 until count) {
                inputService?.candidateIndex = nextIdx
            }
            return
        }

        if (dRow != 0) {
            val currentChip = flexbox.getChildAt(currentIdx) ?: return
            val currX = currentChip.left + currentChip.width / 2
            val currY = currentChip.top + currentChip.height / 2
            val chipHeight = currentChip.height

            val bestIndex = (0 until count)
                .asSequence()
                .filter { it != currentIdx }
                .mapNotNull { i ->
                    val targetChip = flexbox.getChildAt(i) ?: return@mapNotNull null
                    val targetX = targetChip.left + targetChip.width / 2
                    val targetY = targetChip.top + targetChip.height / 2
                    val inDirection = if (dRow > 0) {
                        targetY >= currY + chipHeight * 0.4f
                    } else {
                        targetY <= currY - chipHeight * 0.4f
                    }
                    if (!inDirection) return@mapNotNull null
                    val dy = abs(targetY - currY)
                    val dx = abs(targetX - currX)
                    i to ((dy * dy) + (dx * dx * 2.5))
                }
                .minByOrNull { it.second }
                ?.first

            when {
                bestIndex != null -> inputService?.candidateIndex = bestIndex
                dRow > 0 && currentIdx < count - 1 -> inputService?.candidateIndex = count - 1
                dRow < 0 && currentIdx > 0 -> inputService?.candidateIndex = 0
            }
        }
    }

    /**
     * 候補一覧を全幅のフローティングポップアップとして表示します。
     *
     * @param header ヘッダー文字列（省略可）
     * @param items 候補アイテムリスト
     * @param selectedIdx 現在選択されているインデックス
     */
    fun showCandidateFlexboxPopup(header: String?, items: List<String>?, selectedIdx: Int) {
        val screenWidth = context.resources.displayMetrics.widthPixels

        val popupView = candidatePopup
            ?.takeIf { it.isShowing }
            ?.contentView
            ?.takeIf { it.findViewById<View>(R.id.candidate_flexbox) != null }
            ?: LayoutInflater.from(context).inflate(R.layout.candidate_floating, null).also { inflated ->
                val existing = candidatePopup
                if (existing != null && existing.isShowing) {
                    existing.contentView = inflated
                } else {
                    candidatePopup = PopupWindow(inflated, screenWidth, LayoutParams.WRAP_CONTENT).apply {
                        isFocusable = false
                        animationStyle = 0
                    }
                }
            }

        popupView.findViewById<TextView>(R.id.candidate_header)?.apply {
            if (!header.isNullOrEmpty()) {
                visibility = VISIBLE
                text = header
            } else {
                visibility = GONE
            }
        }

        val flexbox = popupView.findViewById<FlexboxLayout>(R.id.candidate_flexbox)
        val inputService = inputServiceProvider()
        if (flexbox != null && items != null) {
            if (flexbox.childCount == items.size) {
                items.forEachIndexed { i, item ->
                    (flexbox.getChildAt(i) as? TextView)?.apply {
                        text = item
                        isSelected = (i == selectedIdx)
                    }
                }
                scrollToSelectedChip(popupView, flexbox, selectedIdx)
            } else {
                flexbox.removeAllViews()
                val inflater = LayoutInflater.from(context)
                items.forEachIndexed { index, item ->
                    val chip = (inflater.inflate(R.layout.candidate_floating_chip_item, flexbox, false) as TextView).apply {
                        text = item
                        isSelected = (index == selectedIdx)
                        setOnClickListener { inputService?.pickCandidateViewManually(index) }
                    }
                    flexbox.addView(chip)
                }

                flexbox.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        flexbox.viewTreeObserver.removeOnGlobalLayoutListener(this)
                        scrollToSelectedChip(popupView, flexbox, selectedIdx)
                    }
                })
            }
        }

        val (x, y, height) = calculateCandidatePopupScreenCoordinates(popupView)
        showPopupAtScreenLocationWithSize(candidatePopup, x, y, screenWidth, height)
    }

    private fun scrollToSelectedChip(popupView: View, flexbox: FlexboxLayout, selectedIdx: Int) {
        if (selectedIdx !in 0 until flexbox.childCount) return
        val scroll = popupView.findViewById<ScrollView>(R.id.candidate_scroll) ?: return
        val selectedChip = flexbox.getChildAt(selectedIdx) ?: return

        val viewHeight = scroll.height
        if (viewHeight <= 0) {
            scroll.post { scrollToSelectedChip(popupView, flexbox, selectedIdx) }
            return
        }

        val padding = (8 * context.resources.displayMetrics.density).toInt()
        val chipTop = selectedChip.top + flexbox.top
        val chipBottom = chipTop + selectedChip.height

        when {
            chipTop - padding < scroll.scrollY ->
                scroll.smoothScrollTo(0, max(0, chipTop - padding))
            chipBottom + padding > scroll.scrollY + viewHeight ->
                scroll.smoothScrollTo(0, chipBottom + padding - viewHeight)
        }
    }
}
