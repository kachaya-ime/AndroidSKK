package io.github.kachaya.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat

/**
 * ニコタッチキーボード（12キー）専用のキートップ描画を行う View です。
 *
 * メインかな文字とサブテキスト（数字、英字記号）、ガイド文字、およびベクターアイコンの描画を担います。
 */
class NikoKeyButton @JvmOverloads constructor(
    context: Context,
    val spec: KeySpec = KeySpec(),
    keyHeight: Int = (context.resources.displayMetrics.density * 52).toInt()
) : View(context) {

    var text: CharSequence = spec.normalText
        set(value) {
            field = value
            invalidate()
        }

    val isActionKey: Boolean
        get() {
            if (spec.normalType.isNikoKey || spec.normalType == KeyType.NIKO_GUIDE_CHAR) return false
            return spec.normalType != KeyType.CHARACTER
        }

    var isGuideMode: Boolean = false
        private set

    private val density by lazy { resources.displayMetrics.density }

    private val mainPaint = TextPaint().apply {
        isAntiAlias = true
    }

    private val subPaint = TextPaint().apply {
        isAntiAlias = true
    }

    var activeDrawableResId: Int = KeyIconResolver.getDrawableResId(spec.normalType, null, spec.drawableResId)
        private set

    private var currentTextColor: Int = 0

    init {
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(0, keyHeight, spec.weight)

        if (spec.normalType == KeyType.GAP) {
            text = ""
            background = null
            isClickable = false
            isFocusable = false
            isEnabled = false
        } else {
            val bgRes = if (isActionKey) {
                R.drawable.kb_bg_function_button_selector
            } else {
                R.drawable.kb_bg_character_button_selector
            }
            setBackgroundResource(bgRes)

            val textColorRes = if (isActionKey) {
                R.color.kb_function_button_fg
            } else {
                R.color.kb_character_button_fg
            }
            currentTextColor = ContextCompat.getColor(context, textColorRes)
        }
    }

    fun setGuideText(guideText: String) {
        text = guideText
        isGuideMode = true
        invalidate()
    }

    fun clearGuideText() {
        isGuideMode = false
        text = spec.normalText
        invalidate()
    }

    fun updateEditorInfo(info: EditorInfo?) {
        val newResId = KeyIconResolver.getDrawableResId(spec.normalType, info, spec.drawableResId)
        if (activeDrawableResId != newResId) {
            activeDrawableResId = newResId
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (spec.normalType == KeyType.GAP) return

        // 1. アイコン描画
        if (activeDrawableResId != 0) {
            val drawable = ContextCompat.getDrawable(context, activeDrawableResId)?.mutate()
            if (drawable != null) {
                DrawableCompat.setTint(drawable, currentTextColor)
                val iconSize = (20f * density).toInt()
                val left = (width - iconSize) / 2
                val top = (height - iconSize) / 2
                drawable.setBounds(left, top, left + iconSize, top + iconSize)
                drawable.draw(canvas)
                return
            }
        }

        // 2. 言語・文字種切替キー ("あ1")
        if (spec.normalType == KeyType.NIKO_LANG) {
            drawNikoLangText(canvas)
            return
        }

        // 3. テンキー (1..9, 0) のメイン文字 + サブテキスト2段表示
        if (spec.normalType.isNikoKey && !isGuideMode && (spec.subText.isNotEmpty() || spec.subText2.isNotEmpty())) {
            drawNikoKeyText(canvas)
            return
        }

        // 4. ガイド文字または通常文字のセンタリング描画
        drawStandardText(canvas)
    }

    private fun drawNikoKeyText(canvas: Canvas) {
        val mainT = text.toString()
        val subT = spec.subText
        val subT2 = spec.subText2

        mainPaint.textSize = 20f * density
        mainPaint.color = currentTextColor
        mainPaint.textAlign = Paint.Align.RIGHT

        subPaint.textSize = 10f * density
        subPaint.color = currentTextColor
        subPaint.textAlign = Paint.Align.LEFT

        val mainMetrics = mainPaint.fontMetrics
        val subMetrics = subPaint.fontMetrics

        val mainHeight = mainMetrics.descent - mainMetrics.ascent
        val subLineHeight = subMetrics.descent - subMetrics.ascent
        val subGap = 2f * density
        val totalSubHeight = subLineHeight * 2 + subGap

        val groupHeight = maxOf(mainHeight, totalSubHeight)
        val groupTop = (height - groupHeight) / 2f
        val commonBottom = groupTop + groupHeight

        val mainY = commonBottom - mainMetrics.descent
        val sub2Y = commonBottom - subMetrics.descent
        val sub1Y = sub2Y - subLineHeight - subGap

        val centerX = width / 2f
        val gap = 3f * density

        canvas.drawText(mainT, centerX - gap, mainY, mainPaint)

        val rightX = centerX + gap
        canvas.drawText(subT, rightX, sub1Y, subPaint)
        canvas.drawText(subT2, rightX, sub2Y, subPaint)
    }

    private fun drawNikoLangText(canvas: Canvas) {
        mainPaint.textSize = 16f * density
        mainPaint.color = currentTextColor
        mainPaint.textAlign = Paint.Align.CENTER

        val metrics = mainPaint.fontMetrics
        val y = (height - (metrics.descent + metrics.ascent)) / 2f
        canvas.drawText("あ1", width / 2f, y, mainPaint)
    }

    private fun drawStandardText(canvas: Canvas) {
        val t = text.toString()
        if (t.isEmpty()) return

        mainPaint.textSize = (if (t.length >= 2) 14f else 20f) * density
        mainPaint.color = currentTextColor
        mainPaint.textAlign = Paint.Align.CENTER

        val metrics = mainPaint.fontMetrics
        val y = (height - (metrics.descent + metrics.ascent)) / 2f
        canvas.drawText(t, width / 2f, y, mainPaint)
    }
}
