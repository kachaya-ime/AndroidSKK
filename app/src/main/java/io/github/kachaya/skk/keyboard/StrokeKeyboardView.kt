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
import kotlin.math.sqrt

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

    /** アルファベット認識エンジン。 */
    private var alphabetStroke: Stroke
    /** 数字認識エンジン。 */
    private var numericStroke: Stroke
    /** 記号認識エンジン。 */
    private var punctuationStroke: Stroke

    /** 記号（ドットタップ）入力待ちフラグ。 */
    private var mPunctuationFlag: Boolean = false
    /** 現在の一時的 Shift 状態。 */
    private var mShiftSingleFlag: Boolean = false
    /** 現在の Shift ロック状態。 */
    private var mShiftLockFlag: Boolean = false
    /** 現在の Control 状態。 */
    private var mCtrlSingleFlag: Boolean = false
    /** 現在のモードアイコン。 */
    private var mModeIconDrawable: Drawable? = null

    /** 現在描画中の軌跡 Path オブジェクト。 */
    private val mStrokePath: Path
    /** 軌跡描画用の Paint オブジェクト。 */
    private val mPaint: Paint

    /** 最後のタッチ座標 X。 */
    private var mLastX: Float = 0f
    /** 最後のタッチ座標 Y。 */
    private var mLastY: Float = 0f
    /** タッチの遊び（移動判定しきい値）。 */
    private var mTouchTolerance: Float = 0f

    /** ヘルプ表示がトリガーされたかどうか。 */
    private var mHelpTriggered: Boolean = false

    /** Shift（単発）表示用アイコン。 */
    private val mShiftSingleDrawable: Drawable?
    /** Shift（ロック）表示用アイコン。 */
    private val mShiftLockDrawable: Drawable?
    /** Control 表示用アイコン。 */
    private val mCtrlSingleDrawable: Drawable?

    /** ヘルプ通知用リスナー。 */
    private var mHelpListener: OnHelpListener? = null

    /**
     * ストローク入力ヘルプの表示リクエストを受け取るリスナーインターフェースです。
     */
    fun interface OnHelpListener {
        /** ヘルプ表示が要求された際に呼び出されます。 */
        fun onHelpTriggered()
    }

    init {
        setWillNotDraw(false)
        readPrefs()

        alphabetStroke = Stroke(Stroke.ALPHABET_DIC)
        numericStroke = Stroke(Stroke.NUMERIC_DIC)
        punctuationStroke = Stroke(Stroke.PUNCTUATION_DIC)

        val res = context.resources

        mShiftSingleDrawable = ResourcesCompat.getDrawable(res, R.drawable.ic_shift_single, null)
        mShiftLockDrawable = ResourcesCompat.getDrawable(res, R.drawable.ic_shift_lock, null)
        mCtrlSingleDrawable = ResourcesCompat.getDrawable(res, R.drawable.ic_ctrl_single, null)

        mStrokePath = Path()

        mPaint = Paint().apply {
            isAntiAlias = true
            isDither = true
            color = ResourcesCompat.getColor(res, R.color.stroke_line_color, context.theme) // 線の色
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 3f // 線の太さ
        }
    }

    /**
     * ヘルプリスナーを設定します。
     *
     * @param listener リスナー
     */
    fun setOnHelpListener(listener: OnHelpListener?) {
        mHelpListener = listener
    }

    /**
     * 修飾キーの状態を反映し、インジケータ表示のために再描画を要求します。
     *
     * @param state 新しい状態
     */
    override fun updateState(state: KeyboardState) {
        mShiftSingleFlag = state.shifted
        mShiftLockFlag = state.shiftLocked
        mCtrlSingleFlag = state.control
        mModeIconDrawable = if (state.modeIconResId != 0) {
            ResourcesCompat.getDrawable(resources, state.modeIconResId, null)
        } else {
            null
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) {
            return
        }

        // タッチの遊び（1.0mm相当）をDPIに基づいて計算。これは描画開始判定に使用。
        val xdpi = context.resources.displayMetrics.xdpi
        mTouchTolerance = xdpi / 25.4f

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
                mHelpTriggered = false
                mStrokePath.reset()
                mStrokePath.moveTo(x, y)
                mLastX = x
                mLastY = y
                invalidate() // 再描画を要求
                return true // イベントを消費
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = x - mLastX
                val dy = y - mLastY

                // エリア外（上方向）へのスワイプによるヘルプ表示判定
                if (!mHelpTriggered && y < -mTouchTolerance * 2) {
                    mHelpTriggered = true
                    mHelpListener?.onHelpTriggered()
                    mStrokePath.reset()
                    invalidate()
                    return true
                }

                // エリア外（下方向）へのスワイプによるヘルプ非表示判定
                if (mHelpTriggered) {
                    return true
                }

                val d = sqrt((dx * dx + dy * dy).toDouble())
                if (d >= mTouchTolerance) {
                    mStrokePath.quadTo(mLastX, mLastY, (x + mLastX) / 2, (y + mLastY) / 2)
                    mLastX = x
                    mLastY = y
                    invalidate() // 再描画を要求
                }
                return true // イベントを消費
            }

            MotionEvent.ACTION_UP -> {
                if (mHelpTriggered) {
                    mHelpTriggered = false
                    return true
                }
                mStrokePath.lineTo(mLastX, mLastY)

                val bounds = RectF()
                mStrokePath.computeBounds(bounds, true)
                val isTap = bounds.width() < mTouchTolerance && bounds.height() < mTouchTolerance
                if (isTap) {
                    if (mPunctuationFlag) {
                        mPunctuationFlag = false
                        processCode('.'.code)
                    } else {
                        mPunctuationFlag = true
                    }
                } else {
                    val engine = when {
                        mPunctuationFlag -> punctuationStroke
                        bounds.centerX() > (width / 2.0f) -> numericStroke
                        else -> alphabetStroke
                    }

                    val code = engine.recognize(mStrokePath)
                    if (code != 0) {
                        processCode(code)
                        if (mPunctuationFlag) {
                            mPunctuationFlag = false
                        }
                    }
                }
                mStrokePath.reset()
                invalidate() // 再描画を要求
                return true // イベントを消費
            }
        }
        return super.onTouchEvent(event)
    }

    /**
     * 認識されたコードまたは文字を KeyConfig に変換し、リスナーへ通知します。
     */
    private fun processCode(code: Int) {
        val listener = mListener ?: return
        if (code == 0) {
            return
        }

        // ドットタップによる記号入力モードのキャンセル処理
        if (mPunctuationFlag && (code == KeyConfig.CODE_BACKSPACE || code == '.'.code)) {
            mPunctuationFlag = false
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

        mPaint.strokeWidth = r / 2
        mPaint.style = Paint.Style.STROKE
        canvas.drawRect(r / 2.0f, r / 2.0f, w - (r / 2.0f), h - (r / 2.0f), mPaint)
        canvas.drawLine(w / 2.0f, r / 2.0f, w / 2.0f, h - (r / 2.0f), mPaint)

        mPaint.style = Paint.Style.FILL_AND_STROKE
        mPaint.textSize = h * 0.1f
        mPaint.textAlign = Paint.Align.CENTER
        val ofsX = h * 0.07f
        val ofsY = h * 0.08f + ((mPaint.descent() + mPaint.ascent()) / 2)
        canvas.drawText("a", ofsX, h - ofsY, mPaint)
        canvas.drawText("1", w - ofsX, h - ofsY, mPaint)

        mPaint.style = Paint.Style.FILL_AND_STROKE
        val cx = h * 0.1f
        val cy = h * 0.1f
        r = h * 0.05f
        val left = (cx - r).toInt()
        val top = (cy - r).toInt()
        val right = (cx + r).toInt()
        val bottom = (cy + r).toInt()

        val strokeColor = ResourcesCompat.getColor(resources, R.color.stroke_line_color, context.theme)

        if (mCtrlSingleFlag) {
            mCtrlSingleDrawable?.let {
                DrawableCompat.setTint(it, strokeColor)
                it.setBounds(left, top, right, bottom)
                it.draw(canvas)
            }
        } else if (mPunctuationFlag) {
            canvas.drawCircle(cx, cy, r, mPaint)
        } else {
            if (mShiftLockFlag) {
                mShiftLockDrawable?.let {
                    DrawableCompat.setTint(it, strokeColor)
                    it.setBounds(left, top, right, bottom)
                    it.draw(canvas)
                }
            } else if (mShiftSingleFlag) {
                mShiftSingleDrawable?.let {
                    DrawableCompat.setTint(it, strokeColor)
                    it.setBounds(left, top, right, bottom)
                    it.draw(canvas)
                }
            }
        }
        mPaint.style = Paint.Style.STROKE
        canvas.drawPath(mStrokePath, mPaint)

        // モード表示
        mModeIconDrawable?.let {
            DrawableCompat.setTint(it, strokeColor)
            val size = h * 0.1f
            val margin = h * 0.05f
            val leftMode = (w - margin - size).toInt()
            val topMode = margin.toInt()
            val rightMode = (w - margin).toInt()
            val bottomMode = (margin + size).toInt()
            it.setBounds(leftMode, topMode, rightMode, bottomMode)
            it.draw(canvas)
        }
    }
}
