package io.github.kachaya.skk.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import io.github.kachaya.skk.R
import kotlin.math.max

/**
 * 記号や特定の機能キーを 1 行（バー状）で表示・管理するビューです。
 *
 * 物理キーボード使用時など、限られたスペースで補助的な記号入力手段を提供します。
 * 2 つの記号セットをトグルボタンで切り替えて表示できます。
 */
class SymbolKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : KeyboardView(context, attrs) {

    /** 1つ目の記号セット。 */
    private var symbolsPrimary: List<KeyConfig> = emptyList()
    /** 2つ目（切り替え後）の記号セット。 */
    private var symbolsSecondary: List<KeyConfig> = emptyList()
    /** 表示される最大ボタン数。 */
    private var maxButtonCount: Int = 0
    /** 現在、2つ目の記号セットを表示中かどうか。 */
    private var isAlternativeSymbols: Boolean = false

    /** 表示中の記号ボタンのリスト。 */
    private val symbolButtons = mutableListOf<Button>()
    /** レイアウト（セット）を切り替えるためのトグルボタン。 */
    private val toggleKeyboardButton: ImageButton

    init {
        orientation = HORIZONTAL

        toggleKeyboardButton = ImageButton(ContextThemeWrapper(context, R.style.FunctionButton), null, 0).apply {
            setOnClickListener(::onClickToggleKeyboardButton)
            setImageResource(R.drawable.ic_keyboard_swap)
        }

        readPrefs()
        buildKeyboard()
    }

    /**
     * カスタム記号レイアウトの設定を読み込みます。
     */
    override fun readPrefs() {
        super.readPrefs()

        val symLayout = KeyConfig.layoutFromAnyString(
            LayoutManager.loadLayout(
                context,
                "custom_symbols_layout",
                DefaultLayouts.get(context, "custom_symbols_layout")
            )
        )
        symbolsPrimary = symLayout.getOrNull(0)?.toList() ?: emptyList()
        symbolsSecondary = symLayout.getOrNull(1)?.toList() ?: emptyList()
        maxButtonCount = max(symbolsPrimary.size, symbolsSecondary.size)

        if (symbolButtons.isNotEmpty()) {
            buildKeyboard()
        }
    }

    /**
     * 記号バーは現状、修飾キーの状態を反映しません。
     *
     * @param state 新しい状態
     */
    override fun updateState(state: KeyboardState) {
        // 記号バーは修飾キーの状態に依存しない
    }

    /**
     * 現在の定義に基づいてボタンを生成し、記号バーを構築します。
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun buildKeyboard() {
        removeAllViews()
        symbolButtons.clear()

        val lp = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.0f)

        repeat(maxButtonCount) {
            val button = KeyViewFactory.createKeyButton(context, KeyConfig("")).apply {
                setOnTouchListener { v, event ->
                    if (event.action == MotionEvent.ACTION_DOWN) {
                        performHapticFeedback(v)
                    }
                    false
                }
                setOnClickListener { v ->
                    (v.tag as? KeyConfig)?.let { onKeyActionListener?.onKey(it) }
                }
            }
            addView(button, lp)
            symbolButtons.add(button)
        }

        (toggleKeyboardButton.parent as? ViewGroup)?.removeView(toggleKeyboardButton)
        addView(toggleKeyboardButton, lp)

        updateSymbolButtons()
    }

    /**
     * 選択されている記号セットのラベルおよびスタイル（機能キーか文字キーか）をボタンに反映させます。
     */
    private fun updateSymbolButtons() {
        val currentSet = if (isAlternativeSymbols) symbolsSecondary else symbolsPrimary
        symbolButtons.forEachIndexed { index, button ->
            val config = currentSet.getOrNull(index)
            KeyViewFactory.updateKeyButton(button, config)
            button.isEnabled = config != null
            button.isClickable = config != null
        }
    }

    /**
     * トグルボタン押下時の処理。記号セットを切り替えます。
     */
    private fun onClickToggleKeyboardButton(v: View) {
        performHapticFeedback(v)
        isAlternativeSymbols = !isAlternativeSymbols
        updateSymbolButtons()
    }
}
