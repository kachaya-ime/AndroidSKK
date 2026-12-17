package io.github.kachaya.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.LinearLayout

/**
 * ニコタッチ入力（12キー・2タッチ入力）のソフトウェアキーボードビューです。
 *
 * 1打目の行選択、2打目の段（文字）確定、ガイド文字表示の更新、
 * および数字・記号入力面への切り替えを管理します。
 */
class NikoKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : KeyboardView(context, attrs) {

    /** キー操作時の [KeyAction] 通知コールバック */
    var onAction: ((KeyAction) -> Unit)? = null

    /** 1打目に選択された行キーインデックス（0〜9）。未選択時は null */
    var pendingNikoRowKey: Int? = null
        private set

    /** 現在の入力モード */
    var currentInputMode: InputMode = InputMode.HIRAGANA
        set(value) {
            if (field != value) {
                field = value
                pendingNikoRowKey = null
                rebuildLayout()
            }
        }

    /** 未確定入力が存在するかどうか */
    var currentHasInput: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (!value && pendingNikoRowKey != null) {
                    pendingNikoRowKey = null
                    rebuildLayout()
                }
            }
        }

    override var rowHeight: Int = 0
        set(value) {
            if (field != value) {
                field = value
                rebuildLayout()
            }
        }

    private val repeatHandler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null

    init {
        orientation = VERTICAL
        readPrefs()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (childCount == 0) {
            rebuildLayout()
        }
    }

    override fun updateState(state: KeyboardState) {
        // 修飾キー状態が必要な場合はここで更新
    }

    fun onNikoKeyClick(keyIdx: Int) {
        if (currentInputMode == InputMode.NUMERIC) {
            onAction?.invoke(KeyAction.KanaInput(keyIdx.toString()))
            return
        }

        val pending = pendingNikoRowKey
        if (pending == null) {
            // 1打目選択
            pendingNikoRowKey = keyIdx
            rebuildLayout()
        } else {
            // 2打目確定
            val guideList = KeyboardLayoutNiko.getRowGuideChars(pending)
            val indexInList = if (keyIdx == 0) 9 else keyIdx - 1
            val resultChar = guideList?.getOrNull(indexInList) ?: ""
            pendingNikoRowKey = null
            rebuildLayout()

            if (resultChar.isNotEmpty()) {
                onAction?.invoke(KeyAction.KanaInput(resultChar))
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun rebuildLayout() {
        removeAllViews()
        val calculatedHeight = if (rowHeight > 0) rowHeight else (resources.displayMetrics.density * 52).toInt()

        val layoutSpec = when (currentInputMode) {
            InputMode.NUMERIC -> KeyboardLayoutNiko.getNumericLayoutSpec(currentHasInput)
            InputMode.SYMBOL -> KeyboardLayoutNiko.getSymbolLayoutSpec(currentHasInput)
            else -> {
                val pending = pendingNikoRowKey
                if (pending != null) {
                    KeyboardLayoutNiko.getSecondStageLayoutSpec(pending, isHiragana = (currentInputMode == InputMode.HIRAGANA))
                } else {
                    KeyboardLayoutNiko.getLayoutSpec(currentHasInput, isHiragana = (currentInputMode == InputMode.HIRAGANA))
                }
            }
        }

        for (rowSpec in layoutSpec) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                isBaselineAligned = false
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, calculatedHeight)
            }
            for (keySpec in rowSpec) {
                val btn = NikoKeyButton(context, keySpec, calculatedHeight)

                btn.setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            performHapticFeedback(v)
                            v.isPressed = true

                            if (keySpec.repeatable) {
                                repeatRunnable?.let { repeatHandler.removeCallbacks(it) }
                                val runnable = object : Runnable {
                                    override fun run() {
                                        dispatchKeyAction(keySpec, btn)
                                        repeatHandler.postDelayed(this, 50)
                                    }
                                }
                                repeatRunnable = runnable
                                dispatchKeyAction(keySpec, btn)
                                repeatHandler.postDelayed(runnable, 500)
                            }
                            true
                        }

                        MotionEvent.ACTION_UP -> {
                            v.isPressed = false
                            val hadRepeat = repeatRunnable != null
                            repeatRunnable?.let {
                                repeatHandler.removeCallbacks(it)
                                repeatRunnable = null
                            }
                            if (!keySpec.repeatable || !hadRepeat) {
                                dispatchKeyAction(keySpec, btn)
                            }
                            true
                        }

                        MotionEvent.ACTION_CANCEL -> {
                            v.isPressed = false
                            repeatRunnable?.let {
                                repeatHandler.removeCallbacks(it)
                                repeatRunnable = null
                            }
                            true
                        }

                        else -> false
                    }
                }

                row.addView(btn)
            }
            addView(row)
        }
    }

    private fun dispatchKeyAction(spec: KeySpec, btn: NikoKeyButton) {
        val type = spec.normalType
        if (type.isNikoKey) {
            type.nikoKeyIndex?.let { onNikoKeyClick(it) }
            return
        }

        when (type) {
            KeyType.NIKO_GUIDE_CHAR -> {
                val char = btn.text.toString()
                pendingNikoRowKey = null
                rebuildLayout()
                if (char.isNotEmpty()) {
                    onAction?.invoke(KeyAction.KanaInput(char))
                }
            }

            KeyType.NIKO_CANCEL -> {
                pendingNikoRowKey = null
                rebuildLayout()
            }

            KeyType.NIKO_BACKSPACE -> {
                if (pendingNikoRowKey != null) {
                    pendingNikoRowKey = null
                    rebuildLayout()
                } else {
                    onAction?.invoke(KeyAction.Backspace)
                }
            }

            KeyType.BACKSPACE -> onAction?.invoke(KeyAction.Backspace)
            KeyType.DELETE -> onAction?.invoke(KeyAction.DeleteForward)
            KeyType.SPACE -> {
                pendingNikoRowKey = null
                if (currentInputMode != InputMode.HIRAGANA) rebuildLayout()
                onAction?.invoke(KeyAction.SpaceOrConvert)
            }

            KeyType.ENTER -> {
                pendingNikoRowKey = null
                if (currentInputMode != InputMode.HIRAGANA) rebuildLayout()
                onAction?.invoke(KeyAction.Commit(false))
            }

            KeyType.NIKO_LANG -> {
                pendingNikoRowKey = null
                currentInputMode = when (currentInputMode) {
                    InputMode.HIRAGANA -> InputMode.NUMERIC
                    InputMode.NUMERIC -> InputMode.ALPHANUMERIC
                    else -> InputMode.HIRAGANA
                }
                rebuildLayout()
                onAction?.invoke(KeyAction.NikoToggleLanguageMode)
            }

            KeyType.LANG -> {
                onAction?.invoke(KeyAction.ToggleLanguageMode)
            }

            KeyType.NIKO_TOGGLE -> onAction?.invoke(KeyAction.NikoToggle)
            KeyType.NIKO_INPUT_STAR -> onAction?.invoke(KeyAction.KanaInput("*"))
            KeyType.NIKO_INPUT_POUND -> onAction?.invoke(KeyAction.KanaInput("#"))
            KeyType.NIKO_SYMBOL_PALETTE -> {
                currentInputMode = if (currentInputMode == InputMode.SYMBOL) InputMode.HIRAGANA else InputMode.SYMBOL
                rebuildLayout()
                onAction?.invoke(KeyAction.ToggleSymbolPalette)
            }

            KeyType.EMOJI -> onAction?.invoke(KeyAction.ToggleEmojiPalette)
            KeyType.DPAD_LEFT -> onAction?.invoke(KeyAction.MoveLeft(false))
            KeyType.DPAD_RIGHT -> onAction?.invoke(KeyAction.MoveRight(false))
            KeyType.DPAD_UP -> onAction?.invoke(KeyAction.MoveUp(false))
            KeyType.DPAD_DOWN -> onAction?.invoke(KeyAction.MoveDown(false))
            KeyType.TAB -> onAction?.invoke(KeyAction.Tab(false))
            KeyType.ESC -> onAction?.invoke(KeyAction.Escape)
            KeyType.KATAKANA -> onAction?.invoke(KeyAction.CommitKatakana)
            KeyType.CHARACTER -> {
                val t = btn.text.toString()
                if (t.isNotEmpty()) {
                    onAction?.invoke(KeyAction.KanaInput(t))
                }
            }
            else -> {}
        }
    }
}
