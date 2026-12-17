package io.github.kachaya.keyboard

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import androidx.core.view.isGone

/**
 * IME 変換候補の複数行表示（折り返しレイアウト）用カスタム ViewGroup。
 *
 * 各候補チップのサイズを自動測定し、水平方向の空き領域に応じて折り返し配置します。
 */
class CandidateFlowLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ViewGroup(context, attrs, defStyleAttr) {

    private val density = context.resources.displayMetrics.density
    var horizontalGapPx: Int = (6 * density).toInt()
    var verticalGapPx: Int = (6 * density).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthSize = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        var currentLineWidth = 0
        var currentLineHeight = 0
        var totalHeight = paddingTop + paddingBottom
        var hasVisibleChildInLine = false

        val childWidthSpec = MeasureSpec.makeMeasureSpec(maxOf(0, widthSize), MeasureSpec.AT_MOST)
        val childHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.isGone) continue

            child.measure(childWidthSpec, childHeightSpec)
            val childWidth = child.measuredWidth
            val childHeight = child.measuredHeight

            if (hasVisibleChildInLine && (currentLineWidth + horizontalGapPx + childWidth > widthSize)) {
                totalHeight += currentLineHeight + verticalGapPx
                currentLineWidth = childWidth
                currentLineHeight = childHeight
            } else {
                if (hasVisibleChildInLine) {
                    currentLineWidth += horizontalGapPx
                }
                currentLineWidth += childWidth
                currentLineHeight = maxOf(currentLineHeight, childHeight)
            }
            hasVisibleChildInLine = true
        }

        totalHeight += currentLineHeight
        setMeasuredDimension(
            resolveSize(widthSize + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(totalHeight, heightMeasureSpec)
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l - paddingRight
        var currentX = paddingLeft
        var currentY = paddingTop
        var currentLineHeight = 0
        var hasVisibleChildInLine = false

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.isGone) continue

            val childWidth = child.measuredWidth
            val childHeight = child.measuredHeight

            if (hasVisibleChildInLine && (currentX + horizontalGapPx + childWidth > width)) {
                currentX = paddingLeft
                currentY += currentLineHeight + verticalGapPx
                currentLineHeight = childHeight
            } else {
                if (hasVisibleChildInLine) {
                    currentX += horizontalGapPx
                }
                currentLineHeight = maxOf(currentLineHeight, childHeight)
            }

            child.layout(currentX, currentY, currentX + childWidth, currentY + childHeight)
            currentX += childWidth
            hasVisibleChildInLine = true
        }
    }
}
