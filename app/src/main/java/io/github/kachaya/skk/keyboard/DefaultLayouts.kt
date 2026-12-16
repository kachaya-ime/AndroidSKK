package io.github.kachaya.skk.keyboard

import android.content.Context
import io.github.kachaya.skk.AssetLoader

/**
 * アセットからデフォルトのキーボードレイアウト JSON を取得するためのクラスです。
 *
 * アプリに含まれる標準的な QWERTY 配列や記号配列の定義をキー名に基づいて返します。
 */
object DefaultLayouts {
    /**
     * 指定されたキー名に対応するデフォルトレイアウトの JSON 文字列を取得します。
     *
     * @param context コンテキスト
     * @param key レイアウトを識別するキー名
     * @return レイアウトの JSON 文字列。見つからない場合は null。
     */
    @JvmStatic
    fun get(context: Context, key: String): String? = when (key) {
        "custom_qwerty_layout_normal" -> AssetLoader.loadAssetString(context, "layouts/qwerty_normal.json")
        "custom_qwerty_layout_shift" -> AssetLoader.loadAssetString(context, "layouts/qwerty_shift.json")
        "custom_qwerty_layout_symbol" -> AssetLoader.loadAssetString(context, "layouts/qwerty_symbol.json")
        "custom_tablet_layout_normal" -> AssetLoader.loadAssetString(context, "layouts/tablet_normal.json")
        "custom_tablet_layout_shift" -> AssetLoader.loadAssetString(context, "layouts/tablet_shift.json")
        "combined_symbols", "custom_symbols_layout" -> AssetLoader.loadAssetString(context, "layouts/combined_symbols.json")
        else -> null
    }
}
