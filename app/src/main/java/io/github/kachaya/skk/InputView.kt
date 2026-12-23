package io.github.kachaya.skk

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import io.github.kachaya.keyboard.CandidateItem
import io.github.kachaya.keyboard.CandidatePopupController
import io.github.kachaya.keyboard.InputEvent
import io.github.kachaya.keyboard.KeyboardLayoutProvider
import io.github.kachaya.keyboard.StrokeKeyboardView
import io.github.kachaya.keyboard.InputView as BaseInputView
import io.github.kachaya.keyboard.InputViewListener
import io.github.kachaya.keyboard.KeyboardLayoutRegistry as BaseKeyboardLayoutRegistry

/**
 * AndroidSKK 向けの [InputView] 実装。
 *
 * 基底の UI ロジックは `:keyboard` モジュールの [BaseInputView] に委譲し、
 * [InputService] とのイベント送受信およびキーボード機能のバインディングを行います。
 */
@SuppressLint("ViewConstructor")
class InputView(
    private val inputService: InputService?,
    themedContext: Context
) : BaseInputView(themedContext) {

    val candidatePopupController: CandidatePopupController = CandidatePopupController(
        context = context,
        anchorProvider = { this },
        listenerProvider = { listener }
    )

    constructor(context: Context) : this(
        context as? InputService,
        InputService.getThemedContext(context)
    )

    init {
        listener = object : InputViewListener {
            override fun onCandidatePicked(index: Int) {
                inputService?.pickCandidateViewManually(index)
            }

            override fun onInputEvent(event: InputEvent) {
                inputService?.dispatchInputEvent(event)
            }

            override fun hasHardwareKeyboardConnected(): Boolean {
                return inputService?.hasHardwareKeyboardConnected() == true
            }

            override fun isFloatingCandidateEnabled(): Boolean {
                return inputService?.isFloatingCandidateEnabled == true
            }

            override fun requestUIUpdate() {
                inputService?.requestUIUpdate()
            }

            override val cursorTop: Float
                get() = this@InputView.cursorYTop

            override val cursorBottom: Float
                get() = this@InputView.cursorYBottom

            override val cursorX: Float
                get() = this@InputView.cursorX

            override val isCursorInvisible: Boolean
                get() = inputService?.isCursorInvisible == true
        }

        layoutProviderResolver = { layoutId ->
            KeyboardLayoutRegistry.getProvider(layoutId)
        }

        candidatePopupHandler = candidatePopupController
    }

    /**
     * [Candidate] リストを [CandidateItem] に変換して候補バーに設定します。
     */
    fun setCandidateObjects(candidates: List<Candidate>?) {
        if (candidates == null) {
            setCandidateItems(null)
            return
        }
        val seen = mutableSetOf<String>()
        val filtered = mutableListOf<CandidateItem>()
        for (c in candidates) {
            val key = "${c.candidate};${c.annotation ?: ""}"
            if (seen.add(key)) {
                filtered.add(CandidateItem(c.candidate, c.annotation, c.isUserDict))
            }
        }
        setCandidateItems(filtered)
    }
}

/**
 * SKK アプリ層のキーボードレイアウト・レジストリオブジェクト。
 * SKK で利用可能なプロバイダ（記号バー、QWERTY、Tablet、ストローク、なし）を `:keyboard` の [BaseKeyboardLayoutRegistry] に登録します。
 */
object KeyboardLayoutRegistry {

    /**
     * Stroke (Graffiti) 手書き入力プロバイダ
     */
    val strokeProvider: KeyboardLayoutProvider = object : KeyboardLayoutProvider {
        override val layoutId: String = PrefKeys.KEYBOARD_TYPE_STROKE
        override val displayName: String = "ストローク"
        override val rowCount: Int = 4

        override fun createContainer(context: Context, rowHeight: Int, onAction: (InputEvent) -> Unit): View {
            return StrokeKeyboardView(context).apply {
                onHelpTriggered = {
                    onAction(InputEvent.Command(InputEvent.CommandType.SHOW_STROKE_HELP))
                }
            }
        }
    }

    init {
        // SKK で利用可能なレイアウト一覧を登録（ニコタッチは含めない）
        BaseKeyboardLayoutRegistry.setAvailableProviders(
            listOf(
                BaseKeyboardLayoutRegistry.builtinProvider,
                BaseKeyboardLayoutRegistry.qwertyProvider,
                BaseKeyboardLayoutRegistry.tabletProvider,
                strokeProvider,
                BaseKeyboardLayoutRegistry.noneProvider
            )
        )
    }

    val qwertyProvider: KeyboardLayoutProvider get() = BaseKeyboardLayoutRegistry.qwertyProvider
    val tabletProvider: KeyboardLayoutProvider get() = BaseKeyboardLayoutRegistry.tabletProvider
    val emojiProvider: KeyboardLayoutProvider get() = BaseKeyboardLayoutRegistry.emojiProvider
    val symbolsProvider: KeyboardLayoutProvider get() = BaseKeyboardLayoutRegistry.builtinProvider
    val noneProvider: KeyboardLayoutProvider get() = BaseKeyboardLayoutRegistry.noneProvider

    val userSelectableProviders: List<KeyboardLayoutProvider>
        get() = BaseKeyboardLayoutRegistry.userSelectableProviders

    fun getProvider(layoutName: String): KeyboardLayoutProvider {
        return BaseKeyboardLayoutRegistry.getProvider(layoutName)
    }
}

