package io.github.kachaya.skk.keyboard

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * キーボード配列の永続化（保存・読み込み）およびカスタマイズ用パレット・構成情報を一元管理するクラスです。
 *
 * アプリの内部ストレージ（files/layouts/）に JSON ファイルとしてレイアウト情報を保持します。
 */
object LayoutManager {
    private const val TAG = "LayoutManager"
    /** レイアウトファイルを保存するディレクトリ名。 */
    private const val LAYOUT_DIR = "layouts"

    /** レイアウト更新日時を記録するための設定キー。 */
    const val PREF_LAYOUT_UPDATED = "layout_updated_at"

    /** パレット用：特殊キー (QWERTY等) */
    val PALETTE_SPECIAL_KEYS: List<KeyConfig> = listOf(
        KeyConfig(KeyConfig.CODE_SPACE),
        KeyConfig(KeyConfig.CODE_ENTER),
        KeyConfig(KeyConfig.CODE_BACKSPACE),
        KeyConfig(KeyConfig.CODE_SHIFT),
        KeyConfig(KeyConfig.CODE_CTRL),
        KeyConfig(KeyConfig.CODE_TAB),
        KeyConfig(KeyConfig.CODE_LEFT),
        KeyConfig(KeyConfig.CODE_UP),
        KeyConfig(KeyConfig.CODE_DOWN),
        KeyConfig(KeyConfig.CODE_RIGHT),
        KeyConfig(KeyConfig.CODE_SYM),
        KeyConfig(KeyConfig.CODE_ABC),
        KeyConfig(KeyConfig.CODE_GAP),
        KeyConfig(KeyConfig.CODE_ESC)
    )

    /** パレット用：Tablet特殊キー（Symキーを除外） */
    val PALETTE_SPECIAL_KEYS_TABLET: List<KeyConfig> = listOf(
        KeyConfig(KeyConfig.CODE_SPACE),
        KeyConfig(KeyConfig.CODE_ENTER),
        KeyConfig(KeyConfig.CODE_BACKSPACE),
        KeyConfig(KeyConfig.CODE_SHIFT),
        KeyConfig(KeyConfig.CODE_CTRL),
        KeyConfig(KeyConfig.CODE_TAB),
        KeyConfig(KeyConfig.CODE_LEFT),
        KeyConfig(KeyConfig.CODE_UP),
        KeyConfig(KeyConfig.CODE_DOWN),
        KeyConfig(KeyConfig.CODE_RIGHT),
        KeyConfig(KeyConfig.CODE_GAP),
        KeyConfig(KeyConfig.CODE_ESC)
    )

    /** パレット用：英数字 */
    val PALETTE_ALPHA_KEYS: List<KeyConfig> =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz".map { KeyConfig(it.toString()) }

    /** パレット用：記号（QWERTYカスタマイズ用。数字を含む標準的なセット） */
    val PALETTE_SYMBOL_KEYS: List<KeyConfig> =
        "0123456789!\"#\$%&'()*+,-./:;<=>?@[\\]^_`{|}~¥".map { KeyConfig(it.toString()) } +
            KeyConfig(KeyConfig.CODE_ESC)

    /** パレット用：記号バー専用（物理キーボードにない記号やESCを補完するための最小限の ASCII セット） */
    val PALETTE_SYMBOL_BAR_KEYS: List<KeyConfig> =
        "!\"#\$%&'()*+,-./:;<=>?@[\\]^_`{|}~¥".map { KeyConfig(it.toString()) } +
            KeyConfig(KeyConfig.CODE_ESC)

    /**
     * 指定されたキーに対応するレイアウト情報をファイルから読み込みます。
     *
     * @param context コンテキスト
     * @param key レイアウトを識別するキー名
     * @param defaultValue ファイルが存在しない場合のデフォルト値
     * @return 読み込まれたレイアウトの JSON 文字列
     */
    fun loadLayout(context: Context, key: String, defaultValue: String?): String? {
        val file = getLayoutFile(context, key)
        if (file.exists()) {
            try {
                return file.readText(Charsets.UTF_8).trim()
            } catch (e: IOException) {
                Log.e(TAG, "Failed to load layout: $key", e)
            }
        }
        return defaultValue
    }

    /**
     * 指定されたキーのレイアウト情報をファイルに保存します。
     *
     * @param context コンテキスト
     * @param key レイアウトを識別するキー名
     * @param layoutJson 保存するレイアウトの JSON 文字列
     */
    fun saveLayout(context: Context, key: String, layoutJson: String?) {
        if (layoutJson == null) return
        val file = getLayoutFile(context, key)
        val dir = file.parentFile
        if (dir != null && !dir.exists() && !dir.mkdirs()) {
            Log.e(TAG, "Failed to create directory: ${dir.absolutePath}")
        }

        try {
            file.writeText(layoutJson, Charsets.UTF_8)
        } catch (e: IOException) {
            Log.e(TAG, "Failed to save layout: $key", e)
        }
    }

    /**
     * アプリによって管理されている（カスタマイズ可能な）レイアウトキーのリストを返します。
     *
     * @return レイアウトキーのリスト
     */
    fun getManagedKeys(): List<String> = listOf(
        "custom_qwerty_layout_normal",
        "custom_qwerty_layout_shift",
        "custom_qwerty_layout_symbol",
        "custom_tablet_layout_normal",
        "custom_tablet_layout_shift",
        "custom_symbols_layout"
    )

    /**
     * 指定されたターゲットレイアウトキーに対応する特殊キーパレットを返します。
     *
     * @param targetPrefKey 対象のレイアウトキー（例: "custom_qwerty_layout", "custom_tablet_layout"）
     * @return 特殊キーパレットのリスト
     */
    fun getSpecialKeysPalette(targetPrefKey: String?): List<KeyConfig> =
        if (targetPrefKey == "custom_tablet_layout") PALETTE_SPECIAL_KEYS_TABLET else PALETTE_SPECIAL_KEYS

    /**
     * 英字キーパレットを返します。
     *
     * @return 英字キーパレットのリスト
     */
    fun getAlphaKeysPalette(): List<KeyConfig> = PALETTE_ALPHA_KEYS

    /**
     * 指定されたターゲットレイアウトキーに対応する記号キーパレットを返します。
     *
     * @param targetPrefKey 対象のレイアウトキー
     * @return 記号キーパレットのリスト
     */
    fun getSymbolKeysPalette(targetPrefKey: String?): List<KeyConfig> =
        if (targetPrefKey == "combined_symbols") PALETTE_SYMBOL_BAR_KEYS else PALETTE_SYMBOL_KEYS

    /**
     * 指定されたターゲットレイアウトキーが記号バー（単一モード構成）かどうかを返します。
     *
     * @param targetPrefKey 対象のレイアウトキー
     * @return 記号バーの場合は true
     */
    fun isSymbolBar(targetPrefKey: String?): Boolean = targetPrefKey == "combined_symbols"

    /**
     * 指定されたターゲットレイアウトキーが「記号」サブモード（3モード構成）を持つかどうかを返します。
     *
     * @param targetPrefKey 対象のレイアウトキー
     * @return 記号モードを持つ場合は true
     */
    fun hasSymbolMode(targetPrefKey: String?): Boolean = targetPrefKey == "custom_qwerty_layout"

    /**
     * 指定されたキーに対応するファイルオブジェクトを取得します。
     */
    private fun getLayoutFile(context: Context, key: String): File =
        File(File(context.filesDir, LAYOUT_DIR), "$key.json")

    /**
     * 指定されたターゲットレイアウトキーに対応する保存済みカスタムレイアウトファイルを削除し、初期状態に戻します。
     *
     * @param context コンテキスト
     * @param targetPrefKey 対象のレイアウトキー（例: "custom_qwerty_layout", "custom_tablet_layout", "combined_symbols"）
     */
    fun clearLayout(context: Context, targetPrefKey: String?) {
        if (targetPrefKey == "combined_symbols") {
            val file = getLayoutFile(context, "custom_symbols_layout")
            if (file.exists() && !file.delete()) {
                Log.e(TAG, "Failed to delete file: ${file.absolutePath}")
            }
        } else {
            val suffixes = listOf("_normal", "_shift", "_symbol")
            for (suffix in suffixes) {
                val file = getLayoutFile(context, "$targetPrefKey$suffix")
                if (file.exists() && !file.delete()) {
                    Log.e(TAG, "Failed to delete file: ${file.absolutePath}")
                }
            }
        }
    }

    /**
     * 内部ストレージに保存されているすべてのカスタムレイアウトファイルを削除し、初期状態に戻します。
     *
     * @param context コンテキスト
     */
    fun clearLayouts(context: Context) {
        val dir = File(context.filesDir, LAYOUT_DIR)
        if (dir.exists() && dir.isDirectory) {
            dir.listFiles()?.forEach { file ->
                if (file.exists() && !file.delete()) {
                    Log.w(TAG, "Failed to delete file: ${file.absolutePath}")
                }
            }
        }
    }
}
