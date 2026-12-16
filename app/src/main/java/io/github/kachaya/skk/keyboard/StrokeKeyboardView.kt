package io.github.kachaya.skk.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.DrawableCompat
import io.github.kachaya.skk.R
import kotlin.math.hypot

/**
 * 手書きジェスチャ（ストローク）による入力を管理するキーボードビューです。
 *
 * 画面上の描画軌跡を解析し、アルファベット、数字、記号等の文字コードとして認識します。
 * 上方向へのスワイプによるヘルプ表示機能や、Shift/Ctrl 等の修飾キー状態のインジケータ表示を含みます。
 */
class StrokeKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : KeyboardView(context, attrs) {

    /**
     * ストローク入力ヘルプの表示リクエストを受け取るリスナーインターフェースです。
     */
    fun interface OnHelpListener {
        /** ヘルプ表示が要求された際に呼び出されます。 */
        fun onHelpTriggered()
    }

    /** ヘルプ通知用リスナー。 */
    var onHelpListener: OnHelpListener? = null

    /** アルファベット認識エンジン。 */
    private var alphabetStroke: Stroke
    /** 数字認識エンジン。 */
    private var numericStroke: Stroke
    /** 記号認識エンジン。 */
    private var punctuationStroke: Stroke

    /** 記号（ドットタップ）入力待ちフラグ。 */
    private var punctuationFlag: Boolean = false
    /** 現在の一時的 Shift 状態。 */
    private var shiftSingleFlag: Boolean = false
    /** 現在の Shift ロック状態。 */
    private var shiftLockFlag: Boolean = false
    /** 現在の Control 状態。 */
    private var ctrlSingleFlag: Boolean = false
    /** 現在のモードアイコン。 */
    private var modeIconDrawable: Drawable? = null

    /** 現在描画中の軌跡 Path オブジェクト。 */
    private val strokePath = Path()
    /** 軌跡描画用の Paint オブジェクト。 */
    private val paint: Paint

    /** 最後のタッチ座標 X。 */
    private var lastX: Float = 0f
    /** 最後のタッチ座標 Y。 */
    private var lastY: Float = 0f
    /** タッチの遊び（移動判定しきい値）。 */
    private var touchTolerance: Float = 0f

    /** ヘルプ表示がトリガーされたかどうか。 */
    private var helpTriggered: Boolean = false

    /** Shift（単発）表示用アイコン。 */
    private val shiftSingleDrawable: Drawable?
    /** Shift（ロック）表示用アイコン。 */
    private val shiftLockDrawable: Drawable?
    /** Control 表示用アイコン。 */
    private val ctrlSingleDrawable: Drawable?

    init {
        setWillNotDraw(false)
        readPrefs()

        alphabetStroke = Stroke(Stroke.ALPHABET_DIC)
        numericStroke = Stroke(Stroke.NUMERIC_DIC)
        punctuationStroke = Stroke(Stroke.PUNCTUATION_DIC)

        val res = context.resources

        shiftSingleDrawable = ResourcesCompat.getDrawable(res, R.drawable.ic_shift_single, null)
        shiftLockDrawable = ResourcesCompat.getDrawable(res, R.drawable.ic_shift_lock, null)
        ctrlSingleDrawable = ResourcesCompat.getDrawable(res, R.drawable.ic_ctrl_single, null)

        paint = Paint().apply {
            isAntiAlias = true
            isDither = true
            color = ResourcesCompat.getColor(res, R.color.stroke_line_color, context.theme)
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 3f
        }
    }

    /**
     * 修飾キーの状態を反映し、インジケータ表示のために再描画を要求します。
     *
     * @param state 新しい状態
     */
    override fun updateState(state: KeyboardState) {
        shiftSingleFlag = state.shifted
        shiftLockFlag = state.shiftLocked
        ctrlSingleFlag = state.control
        modeIconDrawable = if (state.modeIconResId != 0) {
            ResourcesCompat.getDrawable(resources, state.modeIconResId, null)
        } else {
            null
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        // タッチの遊び（1.0mm相当）をDPIに基づいて計算。これは描画開始判定に使用。
        val xdpi = context.resources.displayMetrics.xdpi
        touchTolerance = xdpi / 25.4f

        alphabetStroke = Stroke(Stroke.ALPHABET_DIC)
        numericStroke = Stroke(Stroke.NUMERIC_DIC)
        punctuationStroke = Stroke(Stroke.PUNCTUATION_DIC)
    }

    /**
     * タッチイベントを処理し、軌跡の描画と文字認識を実行します。
     *
     * DOWN で開始、MOVE で軌跡更新（上方向スワイプでヘルプ）、UP で認識確定を行います。
     * 短いタップ（遊びの範囲内）は記号入力（ドットタップ）モードの切り替えとして扱います。
     */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                helpTriggered = false
                strokePath.reset()
                strokePath.moveTo(x, y)
                lastX = x
                lastY = y
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = x - lastX
                val dy = y - lastY

                // エリア外（上方向）へのスワイプによるヘルプ表示判定
                if (!helpTriggered && y < -touchTolerance * 2) {
                    helpTriggered = true
                    onHelpListener?.onHelpTriggered()
                    strokePath.reset()
                    invalidate()
                    return true
                }

                // エリア外（下方向）へのスワイプによるヘルプ非表示判定
                if (helpTriggered) return true

                if (hypot(dx.toDouble(), dy.toDouble()) >= touchTolerance) {
                    strokePath.quadTo(lastX, lastY, (x + lastX) / 2, (y + lastY) / 2)
                    lastX = x
                    lastY = y
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (helpTriggered) {
                    helpTriggered = false
                    return true
                }
                strokePath.lineTo(lastX, lastY)

                val bounds = RectF()
                strokePath.computeBounds(bounds, true)
                val isTap = bounds.width() < touchTolerance && bounds.height() < touchTolerance
                if (isTap) {
                    if (punctuationFlag) {
                        punctuationFlag = false
                        processCode('.'.code)
                    } else {
                        punctuationFlag = true
                    }
                } else {
                    val engine = when {
                        punctuationFlag -> punctuationStroke
                        bounds.centerX() > (width / 2.0f) -> numericStroke
                        else -> alphabetStroke
                    }

                    val code = engine.recognize(strokePath)
                    if (code != 0) {
                        processCode(code)
                        if (punctuationFlag) {
                            punctuationFlag = false
                        }
                    }
                }
                strokePath.reset()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    /**
     * 認識されたコードまたは文字を KeyConfig に変換し、リスナーへ通知します。
     */
    private fun processCode(code: Int) {
        val listener = onKeyActionListener ?: return
        if (code == 0) return

        // ドットタップによる記号入力モードのキャンセル処理
        if (punctuationFlag && (code == KeyConfig.CODE_BACKSPACE || code == '.'.code)) {
            punctuationFlag = false
            if (code == KeyConfig.CODE_BACKSPACE) return
        }

        // KeyConfig で定義されている機能コードかどうかを確認
        val config = if (KeyConfig.codeToString(code) != null) {
            KeyConfig(code)
        } else {
            // 文字として処理
            KeyConfig(code.toChar().toString())
        }
        listener.onKey(config)
    }

    /**
     * 背景、中心線、ガイドテキスト（a, 1）、修飾キーインジケータ、および軌跡を描画します。
     */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        var r = h / 100f

        paint.strokeWidth = r / 2
        paint.style = Paint.Style.STROKE
        canvas.drawRect(r / 2.0f, r / 2.0f, w - (r / 2.0f), h - (r / 2.0f), paint)
        canvas.drawLine(w / 2.0f, r / 2.0f, w / 2.0f, h - (r / 2.0f), paint)

        paint.style = Paint.Style.FILL_AND_STROKE
        paint.textSize = h * 0.1f
        paint.textAlign = Paint.Align.CENTER
        val ofsX = h * 0.07f
        val ofsY = h * 0.08f + ((paint.descent() + paint.ascent()) / 2)
        canvas.drawText("a", ofsX, h - ofsY, paint)
        canvas.drawText("1", w - ofsX, h - ofsY, paint)

        paint.style = Paint.Style.FILL_AND_STROKE
        val cx = h * 0.1f
        val cy = h * 0.1f
        r = h * 0.05f
        val left = (cx - r).toInt()
        val top = (cy - r).toInt()
        val right = (cx + r).toInt()
        val bottom = (cy + r).toInt()

        val strokeColor = ResourcesCompat.getColor(resources, R.color.stroke_line_color, context.theme)

        when {
            ctrlSingleFlag -> ctrlSingleDrawable?.drawTinted(canvas, strokeColor, left, top, right, bottom)
            punctuationFlag -> canvas.drawCircle(cx, cy, r, paint)
            shiftLockFlag -> shiftLockDrawable?.drawTinted(canvas, strokeColor, left, top, right, bottom)
            shiftSingleFlag -> shiftSingleDrawable?.drawTinted(canvas, strokeColor, left, top, right, bottom)
        }

        paint.style = Paint.Style.STROKE
        canvas.drawPath(strokePath, paint)

        // モード表示
        modeIconDrawable?.let { drawable ->
            val size = h * 0.1f
            val margin = h * 0.05f
            drawable.drawTinted(
                canvas,
                strokeColor,
                (w - margin - size).toInt(),
                margin.toInt(),
                (w - margin).toInt(),
                (margin + size).toInt()
            )
        }
    }

    private fun Drawable.drawTinted(
        canvas: Canvas,
        tintColor: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ) {
        DrawableCompat.setTint(this, tintColor)
        setBounds(left, top, right, bottom)
        draw(canvas)
    }
}
