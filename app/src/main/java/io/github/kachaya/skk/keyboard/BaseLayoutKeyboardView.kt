package io.github.kachaya.skk.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import io.github.kachaya.skk.R

/**
 * カスタムレイアウト（QWERTY、Tablet 等）を持つソフトウェアキーボードビューの共通基底クラスです。
 *
 * 通常・シフト・記号等のレイアウト読み込み、修飾キー状態の反映、Button ビューの構築、
 * およびキーリピート入力（長押し）の処理を共通で提供します。
 */
abstract class BaseLayoutKeyboardView : KeyboardView {

    /** 通常（小文字）レイアウトの定義。 */
    protected var mNormalLayout: Array<Array<KeyConfig>>? = null
    /** シフト（大文字）レイアウトの定義。 */
    protected var mShiftLayout: Array<Array<KeyConfig>>? = null
    /** 記号レイアウトの定義。 */
    protected var mSymbolLayout: Array<Array<KeyConfig>>? = null
    /** 現在画面に構築されているレイアウト。 */
    protected var mCurrentLayout: Array<Array<KeyConfig>>? = null

    /** レイアウトのベースキー名。 */
    protected var mBaseKey: String

    /** 1行あたりの高さ。 */
    protected var mRowHeight: Int = 0
    /** 現在の Shift 状態。 */
    protected var mIsShifted: Boolean = false
    /** 現在の Shift ロック状態。 */
    protected var mIsShiftLocked: Boolean = false
    /** 現在の Control 状態。 */
    protected var mIsControl: Boolean = false
    /** 現在の 記号レイアウト 状態。 */
    protected var mIsSymbol: Boolean = false

    /** リピート入力用のハンドラ。 */
    protected val mRepeatHandler = Handler(Looper.getMainLooper())
    /** リピート実行タスク。 */
    protected var mRepeatRunnable: Runnable? = null

    constructor(context: Context, baseKey: String) : super(context) {
        mBaseKey = baseKey
        orientation = VERTICAL
        readPrefs()
    }

    constructor(context: Context, attrs: AttributeSet?, baseKey: String) : super(context, attrs) {
        mBaseKey = baseKey
        orientation = VERTICAL
        readPrefs()
    }

    /**
     * 行の高さを設定し、キーボードを再構築します。
     *
     * @param height 行の高さ（ピクセル）
     */
    override fun setRowHeight(height: Int) {
        if (mRowHeight != height) {
            mRowHeight = height
            buildKeyboard()
        }
    }

    /**
     * 共有設定および内部ストレージから、最新のレイアウト定義を読み込みます。
     */
    override fun readPrefs() {
        super.readPrefs()

        if (mRowHeight <= 0) {
            mRowHeight = resources.getDimension(R.dimen.button_height).toInt()
        }
        mNormalLayout = loadIndependentLayout(mBaseKey, "_normal", DefaultLayouts.get(context, "${mBaseKey}_normal"))
        mShiftLayout = loadIndependentLayout(mBaseKey, "_shift", DefaultLayouts.get(context, "${mBaseKey}_shift"))
        mSymbolLayout = loadIndependentLayout(mBaseKey, "_symbol", DefaultLayouts.get(context, "${mBaseKey}_symbol"))

        updateLayout()
    }

    /**
     * 指定されたサフィックスを持つレイアウトファイルを読み込みます。
     */
    protected fun loadIndependentLayout(baseKey: String, suffix: String, defaultLayout: String?): Array<Array<KeyConfig>> {
        val key = baseKey + suffix
        val layoutStr = LayoutManager.loadLayout(context, key, defaultLayout)
        return KeyConfig.layoutFromAnyString(layoutStr)
    }

    /**
     * 修飾キーの状態が変更された際に呼び出され、必要に応じて表示レイアウトを切り替えます。
     *
     * @param state 新しい状態
     */
    override fun updateState(state: KeyboardState) {
        val layoutChanged = mIsShifted != state.shifted ||
            mIsShiftLocked != state.shiftLocked ||
            mIsControl != state.control ||
            mIsSymbol != state.symbol
        mIsShifted = state.shifted
        mIsShiftLocked = state.shiftLocked
        mIsControl = state.control
        mIsSymbol = state.symbol

        if (layoutChanged) {
            updateLayout()
        }
    }

    /**
     * 現在の状態に適したレイアウトを選択し、UI を更新します。
     */
    protected fun updateLayout() {
        val nextLayout = when {
            mIsSymbol && !mSymbolLayout.isNullOrEmpty() -> mSymbolLayout
            mIsShifted -> mShiftLayout
            else -> mNormalLayout
        }

        if (mCurrentLayout !== nextLayout) {
            mCurrentLayout = nextLayout
            buildKeyboard()
        } else {
            updateKeyStates()
        }
    }

    /**
     * 現在のレイアウト定義に基づき、Button ビューを生成・配置してキーボード UI を構築します。
     */
    @SuppressLint("ClickableViewAccessibility")
    protected fun buildKeyboard() {
        removeAllViews()

        val currentLayout = mCurrentLayout ?: return

        for (rowConfig in currentLayout) {
            val row = LinearLayout(context)
            row.orientation = HORIZONTAL
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, mRowHeight))

            for (config in rowConfig) {
                if (config.code == KeyConfig.CODE_GAP || "GAP" == config.label) {
                    val gapView = View(context)
                    row.addView(gapView, LayoutParams(0, LayoutParams.MATCH_PARENT, config.weight))
                    continue
                }

                val b = KeyViewFactory.createKeyButton(context, config)
                if (config.isRepeatable()) {
                    setupRepeatKey(b, config)
                } else {
                    b.setOnTouchListener { v, event ->
                        if (event.action == MotionEvent.ACTION_DOWN) {
                            performHapticFeedback(v)
                        }
                        false
                    }
                    b.setOnClickListener { v ->
                        val tagConfig = v.tag as? KeyConfig
                        if (tagConfig != null) {
                            mListener?.onKey(tagConfig)
                        }
                    }
                }
                row.addView(b, LayoutParams(0, LayoutParams.MATCH_PARENT, config.weight))
            }
        }
        updateKeyStates()
    }

    /**
     * Shift/Ctrl/Sym ボタンの選択（ハイライト）状態を最新の内部フラグと同期させます。
     */
    protected fun updateKeyStates() {
        for (i in 0 until childCount) {
            val row = getChildAt(i) as? LinearLayout ?: continue
            for (j in 0 until row.childCount) {
                val b = row.getChildAt(j) as? Button ?: continue
                val config = b.tag as? KeyConfig ?: continue
                when (config.code) {
                    KeyConfig.CODE_SHIFT -> b.isSelected = mIsShifted
                    KeyConfig.CODE_CTRL -> b.isSelected = mIsControl
                    KeyConfig.CODE_SYM -> b.isSelected = mIsSymbol
                }
            }
        }
    }

    /**
     * 指定されたボタンに対して、リピート入力（長押しによる連続発火）の挙動を設定します。
     */
    @SuppressLint("ClickableViewAccessibility")
    protected fun setupRepeatKey(b: Button, config: KeyConfig) {
        b.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    performHapticFeedback(v)
                    mRepeatRunnable?.let { mRepeatHandler.removeCallbacks(it) }
                    val runnable = object : Runnable {
                        override fun run() {
                            mListener?.onKey(config)
                            mRepeatHandler.postDelayed(this, 50)
                        }
                    }
                    mRepeatRunnable = runnable
                    mListener?.onKey(config)
                    mRepeatHandler.postDelayed(runnable, 500)
                    v.isPressed = true
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (event.action == MotionEvent.ACTION_UP) {
                        v.performClick()
                    }
                    mRepeatRunnable?.let {
                        mRepeatHandler.removeCallbacks(it)
                        mRepeatRunnable = null
                    }
                    v.isPressed = false
                    true
                }

                else -> false
            }
        }
    }
}
