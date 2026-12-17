package io.github.kachaya.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import io.github.kachaya.keyboard.R

/**
 * カスタムレイアウト（QWERTY、Tablet 等）を持つソフトウェアキーボードビューの共通基底クラスです。
 *
 * 通常・シフト・記号等のレイアウト読み込み、修飾キー状態の反映、Button ビューの構築、
 * およびキーリピート入力（長押し）の処理を共通で提供します。
 */
abstract class BaseLayoutKeyboardView : KeyboardView {

    /** レイアウトのベースキー名。 */
    protected val baseKey: String

    /** 1行あたりの高さ（ピクセル）。変更時にキーボードを再構築します。 */
    override var rowHeight: Int = 0
        set(value) {
            if (field != value) {
                field = value
                rebuildUnifiedKeys()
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

    /** 統合 KeySpec レイアウト定義（グリッド固定） */
    protected var unifiedLayout: List<List<KeySpec>>? = null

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
            rowHeight = resources.getDimension(R.dimen.kb_button_height).toInt()
        }

        val layoutName = when {
            baseKey.contains("tablet") -> "tablet"
            else -> "qwerty"
        }
        unifiedLayout = KeyboardLayoutManager.loadUnifiedLayout(context, layoutName)
        rebuildUnifiedKeys()
    }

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
        updateUnifiedKeyLabels()
        updateKeyStates()
    }

    /**
     * 統合 KeySpec 定義に基づき、初回のみグリッド構造を固定して Button ビューを構築します。
     * （Shift や Symbol 切り替え時にもビューの再生成や配置変更は発生せず、ラベルとアクションのみ動的更新されます）
     */
    @SuppressLint("ClickableViewAccessibility")
    protected fun rebuildUnifiedKeys() {
        removeAllViews()
        val layout = unifiedLayout ?: return

        for (rowSpec in layout) {
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, rowHeight))

            for (spec in rowSpec) {
                if (spec.normalType == KeyType.GAP) {
                    row.addView(View(context), LayoutParams(0, LayoutParams.MATCH_PARENT, spec.weight))
                    continue
                }

                val currentMode = getCurrentQwertyMode()
                val initialConfig = KeyConfig(
                    label = spec.getText(currentMode),
                    weight = spec.weight,
                    code = mapKeyTypeToCode(spec.getType(currentMode))
                )

                val button = KeyViewFactory.createKeyButton(context, initialConfig)
                button.tag = spec // KeySpec を tag に保持して動的ラベル更新に対応

                // マルチタッチ（Chording）対応のタッチリスナー
                button.setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            performHapticFeedback(v)
                            v.isPressed = true

                            // 修飾キー（Shift, Ctrl）の押しっぱなし（Chording）開始
                            if (spec.normalType == KeyType.SHIFT && !isShiftLocked) {
                                isShifted = true
                                updateKeyStates()
                                updateLayout()
                            } else if (spec.normalType == KeyType.CTRL) {
                                isControl = true
                                updateKeyStates()
                                updateLayout()
                            }

                            if (spec.repeatable) {
                                repeatRunnable?.let { repeatHandler.removeCallbacks(it) }
                                val runnable = object : Runnable {
                                    override fun run() {
                                        dispatchSpecAction(spec)
                                        repeatHandler.postDelayed(this, 50)
                                    }
                                }
                                repeatRunnable = runnable
                                dispatchSpecAction(spec)
                                repeatHandler.postDelayed(runnable, 500)
                            }
                            true
                        }

                        MotionEvent.ACTION_UP -> {
                            v.isPressed = false
                            repeatRunnable?.let {
                                repeatHandler.removeCallbacks(it)
                                repeatRunnable = null
                            }

                            if (spec.normalType == KeyType.SHIFT) {
                                // 指を離した時、修飾キーの同時押しでなく単独タップならトグル
                                if (isShiftLocked) {
                                    isShiftLocked = false
                                    isShifted = false
                                } else {
                                    // 通常タップによるShiftトグル
                                    dispatchSpecAction(spec)
                                }
                                updateKeyStates()
                                updateLayout()
                            } else if (spec.normalType == KeyType.CTRL) {
                                isControl = false
                                updateKeyStates()
                                updateLayout()
                            } else if (!spec.repeatable) {
                                dispatchSpecAction(spec)
                                // 文字入力完了後、Chording中でなければ1文字でShift解除
                                if (isShifted && !isShiftLocked) {
                                    isShifted = false
                                    updateKeyStates()
                                    updateLayout()
                                }
                                if (isControl) {
                                    isControl = false
                                    updateKeyStates()
                                    updateLayout()
                                }
                            }
                            true
                        }

                        MotionEvent.ACTION_CANCEL -> {
                            v.isPressed = false
                            repeatRunnable?.let {
                                repeatHandler.removeCallbacks(it)
                                repeatRunnable = null
                            }
                            if (isShifted && !isShiftLocked) {
                                isShifted = false
                                updateKeyStates()
                                updateLayout()
                            }
                            if (isControl) {
                                isControl = false
                                updateKeyStates()
                                updateLayout()
                            }
                            true
                        }

                        else -> false
                    }
                }
                row.addView(button, LayoutParams(0, LayoutParams.MATCH_PARENT, spec.weight))
            }
        }
        updateKeyStates()
    }

    private fun getCurrentQwertyMode(): QwertyMode = when {
        isControl -> QwertyMode.CTRL
        isSymbol -> QwertyMode.SYMBOL
        isShifted -> QwertyMode.SHIFT
        else -> QwertyMode.NORMAL
    }

    /**
     * グリッド配置を一切崩さず、現在のモードに合わせてキーの表示ラベルのみを高速更新します。
     */
    protected fun updateUnifiedKeyLabels() {
        val mode = getCurrentQwertyMode()
        for (i in 0 until childCount) {
            val row = getChildAt(i) as? LinearLayout ?: continue
            for (j in 0 until row.childCount) {
                val button = row.getChildAt(j) as? Button ?: continue
                val spec = button.tag as? KeySpec ?: continue
                val text = spec.getText(mode)
                val type = spec.getType(mode)
                val code = mapKeyTypeToCode(type)
                val config = KeyConfig(label = text, weight = spec.weight, code = code)
                KeyViewFactory.updateKeyButton(button, config)
            }
        }
    }

    private fun dispatchSpecAction(spec: KeySpec) {
        val mode = getCurrentQwertyMode()
        val text = spec.getText(mode)
        val type = spec.getType(mode)
        val code = KeyConfigActionMapper.mapKeyTypeToCode(type)
        val config = KeyConfig(label = text, weight = spec.weight, code = code)
        onKeyAction?.invoke(config)
    }

    private fun mapKeyTypeToCode(type: KeyType): Int = KeyConfigActionMapper.mapKeyTypeToCode(type)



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
