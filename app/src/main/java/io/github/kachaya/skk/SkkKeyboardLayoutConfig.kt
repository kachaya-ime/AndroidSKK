package io.github.kachaya.skk

import android.content.Context
import io.github.kachaya.keyboard.KeyConfig
import io.github.kachaya.keyboard.KeySpec
import io.github.kachaya.keyboard.KeyboardLayoutConfig
import io.github.kachaya.keyboard.KeyboardLayoutManager
import io.github.kachaya.keyboard.KeyboardLayoutParser

/**
 * SKK 固有のキーボードレイアウト構成・アセット読み込み実装。
 */
object SkkKeyboardLayoutConfig : KeyboardLayoutConfig {

    override fun getManagedLayoutKeys(): List<String> = listOf("qwerty", "tablet")

    override fun normalizeLayoutName(prefKey: String): String =
        if (prefKey.contains("tablet")) "tablet" else "qwerty"

    override fun loadDefaultLayout(context: Context, layoutId: String): List<List<KeySpec>> {
        return KeyboardLayoutParser.parseFromAsset(context, "layouts/${layoutId}_layout.json")
    }

    override fun getSpecialKeysPalette(layoutId: String): List<KeyConfig> {
        return if (layoutId.contains("tablet")) {
            KeyboardLayoutManager.PALETTE_SPECIAL_KEYS_TABLET
        } else {
            KeyboardLayoutManager.PALETTE_SPECIAL_KEYS
        }
    }

    override fun getAlphaKeysPalette(): List<KeyConfig> = KeyboardLayoutManager.PALETTE_ALPHA_KEYS

    override fun getSymbolKeysPalette(layoutId: String): List<KeyConfig> = KeyboardLayoutManager.PALETTE_SYMBOL_KEYS

    override fun isSymbolBar(layoutId: String): Boolean = false

    override fun hasSymbolMode(layoutId: String): Boolean = true
}
