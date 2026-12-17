package io.github.kachaya.keyboard

import android.content.Context

/**
 * IME ごとに異なるキーボードレイアウト定義やカスタマイズパレットを提供する設定インターフェース。
 * 画面キーボードライブラリが特定 IME のアセット構造やキー体系に依存しないようにするための抽象化です。
 */
interface KeyboardLayoutConfig {

    /**
     * カスタマイズ対象・管理対象のレイアウトID一覧を返します（例: "qwerty", "tablet"）。
     */
    fun getManagedLayoutKeys(): List<String>

    /**
     * 設定キー（例: "custom_qwerty_layout"）からレイアウト識別子（例: "qwerty"）に正規化します。
     */
    fun normalizeLayoutName(prefKey: String): String =
        if (prefKey.contains("tablet")) "tablet" else "qwerty"

    /**
     * デフォルトのレイアウトを読み込みます（ユーザー保存ファイルがない場合のフォールバック）。
     */
    fun loadDefaultLayout(context: Context, layoutId: String): List<List<KeySpec>>

    /**
     * カスタマイザー用：特殊キーパレットを返します。
     */
    fun getSpecialKeysPalette(layoutId: String): List<KeyConfig>

    /**
     * カスタマイザー用：英数字パレットを返します。
     */
    fun getAlphaKeysPalette(): List<KeyConfig>

    /**
     * カスタマイザー用：記号パレットを返します。
     */
    fun getSymbolKeysPalette(layoutId: String): List<KeyConfig>

    /**
     * 指定されたターゲットレイアウトが記号バー（単一モード構成）かどうかを返します。
     */
    fun isSymbolBar(layoutId: String): Boolean = false

    /**
     * 指定されたターゲットレイアウトが記号サブモード（3モード構成）を持つかどうかを返します。
     */
    fun hasSymbolMode(layoutId: String): Boolean = true
}
