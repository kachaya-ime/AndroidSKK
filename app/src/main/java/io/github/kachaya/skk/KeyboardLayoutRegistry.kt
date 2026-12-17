package io.github.kachaya.skk

import android.content.Context
import android.view.View
import io.github.kachaya.keyboard.BaseLayoutKeyboardView
import io.github.kachaya.keyboard.EmojiKeyboardView
import io.github.kachaya.keyboard.KeyAction
import io.github.kachaya.keyboard.KeyboardLayoutNiko
import io.github.kachaya.keyboard.KeyboardLayoutProvider
import io.github.kachaya.keyboard.KeyboardState
import io.github.kachaya.keyboard.SymbolKeyboardView
import java.util.Locale

/**
 * キーボードレイアウトのテーブル（レジストリ）管理オブジェクト。
 * 各キーボードレイアウトIDに対応する [KeyboardLayoutProvider] を管理・提供します。
 */
object KeyboardLayoutRegistry {

    /**
     * QWERTY 配列プロバイダ
     */
    /**
     * QWERTY 配列プロバイダ
     */
    val qwertyProvider: KeyboardLayoutProvider = object : KeyboardLayoutProvider {
        override val layoutId: String = PrefKeys.KEYBOARD_TYPE_QWERTY
        override val displayName: String = "QWERTY"
        override val rowCount: Int = 5
        private var currentView: BaseLayoutKeyboardView.Qwerty? = null

        override fun createContainer(context: Context, rowHeight: Int, onAction: (KeyAction) -> Unit): View {
            return BaseLayoutKeyboardView.Qwerty(context).apply {
                this.rowHeight = rowHeight
                currentView = this
            }
        }

        override fun updateState(state: KeyboardState) {
            currentView?.updateState(state)
        }
    }

    /**
     * Tablet 配列プロバイダ
     */
    val tabletProvider: KeyboardLayoutProvider = object : KeyboardLayoutProvider {
        override val layoutId: String = PrefKeys.KEYBOARD_TYPE_TABLET
        override val displayName: String = "Tablet"
        override val rowCount: Int = 5
        private var currentView: BaseLayoutKeyboardView.Tablet? = null

        override fun createContainer(context: Context, rowHeight: Int, onAction: (KeyAction) -> Unit): View {
            return BaseLayoutKeyboardView.Tablet(context).apply {
                this.rowHeight = rowHeight
                currentView = this
            }
        }

        override fun updateState(state: KeyboardState) {
            currentView?.updateState(state)
        }
    }

    /**
     * Stroke (Graffiti) 手書き入力プロバイダ
     */
    val strokeProvider: KeyboardLayoutProvider = object : KeyboardLayoutProvider {
        override val layoutId: String = PrefKeys.KEYBOARD_TYPE_STROKE
        override val displayName: String = "ストローク"
        override val rowCount: Int = 4

        override fun createContainer(context: Context, rowHeight: Int, onAction: (KeyAction) -> Unit): View {
            return StrokeKeyboardView(context).apply {
                onHelpTriggered = {
                    onAction(KeyAction.ShowStrokeHelp)
                }
            }
        }
    }

    /**
     * Emoji パレットプロバイダ
     */
    val emojiProvider: KeyboardLayoutProvider = object : KeyboardLayoutProvider {
        override val layoutId: String = "emoji"
        override val displayName: String = "絵文字"
        override val rowCount: Int = 5

        override fun createContainer(context: Context, rowHeight: Int, onAction: (KeyAction) -> Unit): View {
            return EmojiKeyboardView(context).apply {
                this.rowHeight = rowHeight
            }
        }
    }

    /**
     * Symbol 記号パレット・記号バープロバイダ
     */
    val symbolsProvider: KeyboardLayoutProvider = object : KeyboardLayoutProvider {
        override val layoutId: String = PrefKeys.KEYBOARD_TYPE_SYMBOLS
        override val displayName: String = "記号バー"
        override val rowCount: Int = 1

        override fun createContainer(context: Context, rowHeight: Int, onAction: (KeyAction) -> Unit): View {
            return SymbolKeyboardView(context).apply {
                this.rowHeight = rowHeight
            }
        }
    }

    /**
     * なし（ソフトウェアキーボード非表示）プロバイダ
     */
    val noneProvider: KeyboardLayoutProvider = object : KeyboardLayoutProvider {
        override val layoutId: String = PrefKeys.KEYBOARD_TYPE_NONE
        override val displayName: String = "なし"
        override val rowCount: Int = 0

        override fun createContainer(context: Context, rowHeight: Int, onAction: (KeyAction) -> Unit): View {
            return View(context)
        }
    }

    /**
     * 設定画面でユーザーが選択可能なキーボード一覧
     */
    val userSelectableProviders: List<KeyboardLayoutProvider> = listOf(
        symbolsProvider,
        qwertyProvider,
        tabletProvider,
        KeyboardLayoutNiko,
        strokeProvider,
        noneProvider
    )

    private val providers: Map<String, KeyboardLayoutProvider> = mapOf(
        PrefKeys.KEYBOARD_TYPE_QWERTY to qwertyProvider,
        PrefKeys.KEYBOARD_TYPE_TABLET to tabletProvider,
        PrefKeys.KEYBOARD_TYPE_STROKE to strokeProvider,
        PrefKeys.KEYBOARD_TYPE_SYMBOLS to symbolsProvider,
        PrefKeys.KEYBOARD_TYPE_NONE to noneProvider,
        "emoji" to emojiProvider,
        "symbol" to symbolsProvider,
        "niko" to KeyboardLayoutNiko
    )

    /**
     * 指定されたレイアウト名に対応する [KeyboardLayoutProvider] を取得します。
     */
    fun getProvider(layoutName: String): KeyboardLayoutProvider {
        return providers[layoutName.lowercase(Locale.getDefault())] ?: qwertyProvider
    }
}
