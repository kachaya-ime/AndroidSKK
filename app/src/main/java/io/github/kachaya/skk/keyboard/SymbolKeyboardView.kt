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
    private var mSymbolsPrimary: List<KeyConfig> = emptyList()
    /** 2つ目（切り替え後）の記号セット。 */
    private var mSymbolsSecondary: List<KeyConfig> = emptyList()
    /** 表示される最大ボタン数。 */
    private var mMaxButtonCount: Int = 0
    /** 現在、2つ目の記号セットを表示中かどうか。 */
    private var mIsAlternativeSymbols: Boolean = false

    /** 表示中の記号ボタンのリスト。 */
    private val mSymbolButtons = ArrayList<Button>()
    /** レイアウト（セット）を切り替えるためのトグルボタン。 */
    private val mToggleKeyboardButton: ImageButton

    init {
        orientation = HORIZONTAL

        val style = R.style.FunctionButton
        mToggleKeyboardButton = ImageButton(ContextThemeWrapper(context, style), null, 0).apply {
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
        mSymbolsPrimary = if (symLayout.isNotEmpty()) symLayout[0].toList() else emptyList()
        mSymbolsSecondary = if (symLayout.size > 1) symLayout[1].toList() else emptyList()
        mMaxButtonCount = max(mSymbolsPrimary.size, mSymbolsSecondary.size)

        if (mSymbolButtons.isNotEmpty()) {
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
        mSymbolButtons.clear()

        val lp = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.0f)

        for (i in 0 until mMaxButtonCount) {
            val b = KeyViewFactory.createKeyButton(context, KeyConfig(""))
            b.setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    performHapticFeedback(v)
                }
                false
            }
            b.setOnClickListener { v ->
                val config = v.tag as? KeyConfig
                if (config != null) {
                    mListener?.onKey(config)
                }
            }
            addView(b, lp)
            mSymbolButtons.add(b)
        }

        (mToggleKeyboardButton.parent as? ViewGroup)?.removeView(mToggleKeyboardButton)
        addView(mToggleKeyboardButton, lp)

        updateSymbolButtons()
    }

    /**
     * 選択されている記号セットのラベルおよびスタイル（機能キーか文字キーか）をボタンに反映させます。
     */
    private fun updateSymbolButtons() {
        val currentSet = if (mIsAlternativeSymbols) mSymbolsSecondary else mSymbolsPrimary
        for (i in mSymbolButtons.indices) {
            val b = mSymbolButtons[i]
            if (i < currentSet.size) {
                val config = currentSet[i]
                KeyViewFactory.updateKeyButton(b, config)
                b.isEnabled = true
                b.isClickable = true
            } else {
                KeyViewFactory.updateKeyButton(b, null)
                b.isEnabled = false
                b.isClickable = false
            }
        }
    }

    /**
     * トグルボタン押下時の処理。記号セットを切り替えます。
     */
    private fun onClickToggleKeyboardButton(v: View) {
        performHapticFeedback(v)
        mIsAlternativeSymbols = !mIsAlternativeSymbols
        updateSymbolButtons()
    }
}
