package io.github.kachaya.skk

import android.annotation.SuppressLint
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.CursorAnchorInfo
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.ViewFlipper
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.max
import kotlin.math.min

/**
 * IMEのステータスアイコン表示、カーソル追従ツールチップ、およびストロークヘルプ画面の制御を担当するクラス。
 */
class TooltipStatusController(
    private val service: InputService
) {
    val hideHandler: Handler = Handler(Looper.getMainLooper())

    var cursorHorizontal: Float = 0f
        private set
    var cursorTop: Float = 0f
        private set
    var cursorBottom: Float = 0f
        private set
    var isCursorInvisible: Boolean = false
        private set

    var needsTooltipUpdate: Boolean = false
    var isRegistering: Boolean = false

    var tooltipPopup: PopupWindow? = null
        private set
    var helpPopup: PopupWindow? = null
        private set

    private val hideRunnable = Runnable {
        tooltipPopup?.let { runCatching { it.dismiss() } }
    }

    val showTooltipRunnable = Runnable {
        if (!needsTooltipUpdate) return@Runnable
        performTooltipUpdate()
    }

    /**
     * カーソルアンカー情報の更新を受け取り、カーソル位置を再計算して各UI（ツールチップ、フローティング候補）に反映します。
     */
    fun onUpdateCursorAnchorInfo(cursorAnchorInfo: CursorAnchorInfo?) {
        if (cursorAnchorInfo == null) return

        val flags = cursorAnchorInfo.insertionMarkerFlags
        val wasInvisible = isCursorInvisible
        isCursorInvisible = (flags and CursorAnchorInfo.FLAG_HAS_INVISIBLE_REGION) != 0 &&
                (flags and CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION) == 0

        var horizontal = cursorAnchorInfo.insertionMarkerHorizontal
        var top = cursorAnchorInfo.insertionMarkerTop
        var bottom = cursorAnchorInfo.insertionMarkerBottom

        if (horizontal.isNaN() || top.isNaN() || bottom.isNaN()) {
            val charIndex = cursorAnchorInfo.composingTextStart.takeIf { it >= 0 }
                ?: cursorAnchorInfo.selectionStart
            if (charIndex >= 0) {
                cursorAnchorInfo.getCharacterBounds(charIndex)?.let { bounds ->
                    horizontal = bounds.left
                    top = bounds.top
                    bottom = bounds.bottom
                }
            }
        }

        val matrix = cursorAnchorInfo.matrix
        if (matrix != null && !horizontal.isNaN() && !top.isNaN() && !bottom.isNaN()) {
            val points = floatArrayOf(horizontal, top, horizontal, bottom)
            matrix.mapPoints(points)
            if (!points[0].isNaN() && !points[1].isNaN() && !points[3].isNaN()) {
                cursorHorizontal = points[0]
                cursorTop = points[1]
                cursorBottom = points[3]
            }
        }

        if (wasInvisible != isCursorInvisible) {
            updateStatusIcon()
        }

        updateTooltipPosition()
        service.inputView?.updateCandidatePopupPosition()
        performTooltipUpdate()
    }

    /**
     * カーソル位置の状態をリセットします。
     */
    fun resetCursorState() {
        cursorHorizontal = 0f
        cursorTop = 0f
        cursorBottom = 0f
        isCursorInvisible = false
    }

    /**
     * ツールチップの表示位置を現在のカーソル位置に合わせて更新します。
     */
    fun updateTooltipPosition() {
        val popup = tooltipPopup?.takeIf { it.isShowing } ?: return
        val view = popup.contentView ?: return
        val (x, y) = calculateTooltipScreenCoordinates(view)
        showPopupAtScreenLocation(popup, x, y)
    }

    private fun setTooltipViewText(view: View?, text: String) {
        view?.findViewById<TextView>(R.id.tooltip_text)?.text = text
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun getStatusBarHeight(): Int {
        val anchor = service.getAnchorView()
        if (anchor != null) {
            ViewCompat.getRootWindowInsets(anchor)
                ?.getInsets(WindowInsetsCompat.Type.statusBars())
                ?.top
                ?.takeIf { it > 0 }
                ?.let { return it }
        }

        val resourceId = service.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resourceId > 0) service.resources.getDimensionPixelSize(resourceId) else 0
    }

    private fun calculateTooltipScreenCoordinates(view: View): Pair<Int, Int> {
        val screenWidth = service.resources.displayMetrics.widthPixels
        val screenHeight = service.resources.displayMetrics.heightPixels
        val margin = (4 * service.resources.displayMetrics.density).toInt()

        view.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val viewWidth = view.measuredWidth
        val viewHeight = view.measuredHeight

        var keyboardTop = screenHeight
        val inputView = service.inputView
        if (inputView != null && inputView.isShown) {
            val loc = IntArray(2)
            inputView.getLocationOnScreen(loc)
            if (loc[1] > 0) keyboardTop = loc[1]
        }

        val rawTargetX = cursorHorizontal.toInt()
        val targetX = rawTargetX.coerceIn(margin, max(margin, screenWidth - viewWidth - margin))

        val caretTop = min(cursorTop, cursorBottom)
        val caretBottom = max(cursorTop, cursorBottom)

        val rawTargetY = if ("top" == service.tooltipPosition) {
            caretTop.toInt() - viewHeight - margin
        } else {
            caretBottom.toInt() + margin
        }

        val statusBarHeight = getStatusBarHeight()
        val targetY = rawTargetY.coerceIn(statusBarHeight, max(statusBarHeight, keyboardTop - viewHeight))

        return Pair(targetX, targetY)
    }

    private fun showPopupAtScreenLocation(popup: PopupWindow?, screenX: Int, screenY: Int) {
        val anchor = service.getAnchorView() ?: return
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
                popup.update(x, y, -1, -1)
            } else {
                popup.isClippingEnabled = false
                popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
                popup.update(x, y, -1, -1)
            }
        }
    }

    /**
     * ステータスバーアイコンの表示状態を更新します。
     */
    fun updateStatusIcon() {
        if (service.isInputDisabled || !service.showStatusBarIcon) {
            service.hideStatusIcon()
            return
        }
        val iconRes = getIconResourceId(service.engine?.currentIcon)
        if (iconRes != 0) service.showStatusIcon(iconRes) else service.hideStatusIcon()
    }

    fun getIconResourceId(icon: SKKIcon?): Int = when (icon) {
        SKKIcon.FULL_HIRAGANA -> R.drawable.ic_mode_full_hiragana
        SKKIcon.FULL_KATAKANA -> R.drawable.ic_mode_full_katakana
        SKKIcon.FULL_LATIN -> R.drawable.ic_mode_full_latin
        SKKIcon.HALF_KATAKANA -> R.drawable.ic_mode_half_katakana
        SKKIcon.ABBREV -> R.drawable.ic_mode_abbrev
        else -> 0
    }

    /**
     * ツールチップ、ステータスアイコン、およびヘルプウィンドウを閉じます。
     */
    fun dismissStatusUI() {
        needsTooltipUpdate = false
        isRegistering = false
        service.hideStatusIcon()
        hideHandler.removeCallbacks(hideRunnable)
        hideHandler.removeCallbacks(showTooltipRunnable)
        tooltipPopup?.let { runCatching { it.dismiss() } }
        service.inputView?.hideFloatingCandidates()
        helpPopup?.let { runCatching { it.dismiss() } }
    }

    /**
     * 必要に応じて現在のツールチップ内容を表示・更新します。
     */
    fun performTooltipUpdate() {
        if (!needsTooltipUpdate || service.isInputDisabled || isCursorInvisible) return
        needsTooltipUpdate = false

        if (service.tooltipDuration > 0) {
            service.engine?.currentTooltip?.takeIf { it.isNotEmpty() }?.let(::showTooltipNow)
        }
    }

    /**
     * 指定されたテキストのツールチップを直ちに表示します。
     */
    fun showTooltipNow(text: String) {
        hideHandler.removeCallbacks(hideRunnable)

        val existingPopup = tooltipPopup
        if (existingPopup != null && existingPopup.isShowing) {
            setTooltipViewText(existingPopup.contentView, text)
            updateTooltipPosition()
        } else {
            val view = LayoutInflater.from(service).inflate(R.layout.tooltip_view, null)
            setTooltipViewText(view, text)

            val popup = PopupWindow(
                view,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                isFocusable = false
                animationStyle = 0
            }
            tooltipPopup = popup

            val (x, y) = calculateTooltipScreenCoordinates(view)
            showPopupAtScreenLocation(popup, x, y)
        }
        if (!isRegistering) {
            hideHandler.postDelayed(hideRunnable, service.tooltipDuration.toLong())
        }
    }

    /**
     * ストロークヘルプ画面のポップアップを表示します。
     */
    fun showStrokeHelp() {
        if (helpPopup?.isShowing == true) return

        val helpView = LayoutInflater.from(service).inflate(R.layout.stroke_help, null)
        val screenWidth = service.resources.displayMetrics.widthPixels

        helpView.measure(
            View.MeasureSpec.makeMeasureSpec(screenWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val helpHeight = helpView.measuredHeight

        val anchor = service.getAnchorView()?.takeIf { it.windowToken != null && it.isAttachedToWindow } ?: return
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)

        val popup = PopupWindow(helpView, screenWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            isFocusable = true
            isOutsideTouchable = true
            isTouchable = true
            setBackgroundDrawable(ColorDrawable(0))
            animationStyle = 0
        }
        helpPopup = popup

        (helpView as ViewFlipper).setOnClickListener { helpView.showNext() }

        val targetX = loc[0]
        val targetY = max(getStatusBarHeight(), loc[1] - helpHeight)
        showPopupAtScreenLocation(popup, targetX, targetY)
    }
}
