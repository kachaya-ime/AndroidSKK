package io.github.kachaya.skk

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout

/**
 * カスタムレイアウト（QWERTY、Tablet 等）を持つソフトウェアキーボードビューの共通基底クラスです。
 *
 * 通常・シフト・記号等のレイアウト読み込み、修飾キー状態の反映、Button ビューの構築、
 * およびキーリピート入力（長押し）の処理を共通で提供します。
 */
abstract class BaseLayoutKeyboardView : KeyboardView {

    /** 通常（小文字）レイアウトの定義。 */
    protected var normalLayout: Array<Array<KeyConfig>>? = null

    /** シフト（大文字）レイアウトの定義。 */
    protected var shiftLayout: Array<Array<KeyConfig>>? = null

    /** 記号レイアウトの定義。 */
    protected var symbolLayout: Array<Array<KeyConfig>>? = null

    /** 現在画面に構築されているレイアウト。 */
    protected var currentLayout: Array<Array<KeyConfig>>? = null

    /** レイアウトのベースキー名。 */
    protected val baseKey: String

    /** 1行あたりの高さ（ピクセル）。変更時にキーボードを再構築します。 */
    override var rowHeight: Int = 0
        set(value) {
            if (field != value) {
                field = value
                rebuildKeys()
            }
        }

    /** 現在の Shift 状態。 */
    protected var isShifted: Boolean = false

    /** 現在の Shift ロック状態。 */
    protected var isShiftLocked: Boolean = false

    /** 現在の Control 状態。 */
    protected var isControl: Boolean = false

    /** 現在の 記号レイアウト 状態。 */
    protected var isSymbol: Boolean = false

    /** リピート入力用のハンドラ。 */
    protected val repeatHandler = Handler(Looper.getMainLooper())

    /** リピート実行タスク。 */
    protected var repeatRunnable: Runnable? = null

    constructor(context: Context, attrs: AttributeSet?, baseKey: String) : super(context, attrs) {
        this.baseKey = baseKey
        orientation = VERTICAL
        readPrefs()
    }

    /**
     * 共有設定および内部ストレージから、最新のレイアウト定義を読み込みます。
     */
    override fun readPrefs() {
        super.readPrefs()

        if (rowHeight <= 0) {
            rowHeight = resources.getDimension(R.dimen.button_height).toInt()
        }
        normalLayout = loadIndependentLayout(baseKey, "_normal", DefaultLayouts.get(context, "${baseKey}_normal"))
        shiftLayout = loadIndependentLayout(baseKey, "_shift", DefaultLayouts.get(context, "${baseKey}_shift"))
        symbolLayout = loadIndependentLayout(baseKey, "_symbol", DefaultLayouts.get(context, "${baseKey}_symbol"))

        updateLayout()
    }

    /**
     * 指定されたサフィックスを持つレイアウトファイルを読み込みます。
     */
    protected fun loadIndependentLayout(baseKey: String, suffix: String, defaultLayout: String?): Array<Array<KeyConfig>> {
        val layoutStr = LayoutManager.loadLayout(context, baseKey + suffix, defaultLayout)
        return KeyConfig.layoutFromAnyString(layoutStr)
    }

    /**
     * 修飾キーの状態が変更された際に呼び出され、必要に応じて表示レイアウトを切り替えます。
     *
     * @param state 新しい状態
     */
    override fun updateState(state: KeyboardState) {
        val layoutChanged = isShifted != state.shifted ||
                isShiftLocked != state.shiftLocked ||
                isControl != state.control ||
                isSymbol != state.symbol
        isShifted = state.shifted
        isShiftLocked = state.shiftLocked
        isControl = state.control
        isSymbol = state.symbol

        if (layoutChanged) {
            updateLayout()
        }
    }

    /**
     * 現在の状態に適したレイアウトを選択し、UI を更新します。
     */
    protected fun updateLayout() {
        val nextLayout = when {
            isSymbol && !symbolLayout.isNullOrEmpty() -> symbolLayout
            isShifted -> shiftLayout
            else -> normalLayout
        }

        if (currentLayout !== nextLayout) {
            currentLayout = nextLayout
            rebuildKeys()
        } else {
            updateKeyStates()
        }
    }

    /**
     * 現在のレイアウト定義に基づき、Button ビューを生成・配置してキーボード UI を構築します。
     */
    @SuppressLint("ClickableViewAccessibility")
    protected fun rebuildKeys() {
        removeAllViews()

        val layout = currentLayout ?: return

        for (rowConfig in layout) {
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, rowHeight))

            for (config in rowConfig) {
                if (config.code == KeyConfig.CODE_GAP || config.label == "GAP") {
                    row.addView(View(context), LayoutParams(0, LayoutParams.MATCH_PARENT, config.weight))
                    continue
                }

                val button = KeyViewFactory.createKeyButton(context, config)
                if (config.isRepeatable) {
                    setupRepeatKey(button, config)
                } else {
                    button.setOnTouchListener { v, event ->
                        if (event.action == MotionEvent.ACTION_DOWN) {
                            performHapticFeedback(v)
                        }
                        false
                    }
                    button.setOnClickListener { v ->
                        (v.tag as? KeyConfig)?.let { onKeyAction?.invoke(it) }
                    }
                }
                row.addView(button, LayoutParams(0, LayoutParams.MATCH_PARENT, config.weight))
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
                val button = row.getChildAt(j) as? Button ?: continue
                val config = button.tag as? KeyConfig ?: continue
                when (config.code) {
                    KeyConfig.CODE_SHIFT -> button.isSelected = isShifted
                    KeyConfig.CODE_CTRL -> button.isSelected = isControl
                    KeyConfig.CODE_SYM -> button.isSelected = isSymbol
                }
            }
        }
    }

    /**
     * 指定されたボタンに対して、リピート入力（長押しによる連続発火）の挙動を設定します。
     */
    @SuppressLint("ClickableViewAccessibility")
    protected fun setupRepeatKey(button: Button, config: KeyConfig) {
        button.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    performHapticFeedback(v)
                    repeatRunnable?.let { repeatHandler.removeCallbacks(it) }
                    val runnable = object : Runnable {
                        override fun run() {
                            onKeyAction?.invoke(config)
                            repeatHandler.postDelayed(this, 50)
                        }
                    }
                    repeatRunnable = runnable
                    onKeyAction?.invoke(config)
                    repeatHandler.postDelayed(runnable, 500)
                    v.isPressed = true
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (event.action == MotionEvent.ACTION_UP) {
                        v.performClick()
                    }
                    repeatRunnable?.let {
                        repeatHandler.removeCallbacks(it)
                        repeatRunnable = null
                    }
                    v.isPressed = false
                    true
                }

                else -> false
            }
        }
    }

    /**
     * QWERTY 配列のソフトウェアキーボードを表示・管理するビューです。
     */
    class Qwerty @JvmOverloads constructor(
        context: Context,
        attrs: AttributeSet? = null
    ) : BaseLayoutKeyboardView(context, attrs, "custom_qwerty_layout")

    /**
     * Tablet 配列のソフトウェアキーボードを表示・管理するビューです。
     */
    class Tablet @JvmOverloads constructor(
        context: Context,
        attrs: AttributeSet? = null
    ) : BaseLayoutKeyboardView(context, attrs, "custom_tablet_layout")
}
