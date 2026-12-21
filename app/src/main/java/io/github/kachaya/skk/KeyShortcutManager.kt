package io.github.kachaya.skk

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import io.github.kachaya.keyboard.ShortcutAction
import org.json.JSONObject

/**
 * キーショートカット（Ctrl+アルファベット、Shift+特殊キー等）のカスタマイズ設定を管理するクラスです。
 */
object KeyShortcutManager {

    const val PREF_KEY = "ctrl_shortcuts_config"
    const val SHIFT_MASK = 0x10000

    private val SPECIAL_KEY_NAMES = mapOf(
        KeyEvent.KEYCODE_SPACE to "SPACE",
        KeyEvent.KEYCODE_ENTER to "ENTER",
        KeyEvent.KEYCODE_TAB to "TAB",
        KeyEvent.KEYCODE_DEL to "DEL",
        (KeyEvent.KEYCODE_SPACE or SHIFT_MASK) to "SHIFT_SPACE",
        (KeyEvent.KEYCODE_ENTER or SHIFT_MASK) to "SHIFT_ENTER",
        (KeyEvent.KEYCODE_TAB or SHIFT_MASK) to "SHIFT_TAB",
        (KeyEvent.KEYCODE_DEL or SHIFT_MASK) to "SHIFT_DEL",
    )

    /**
     * システムで予約されている Ctrl キー組み合わせ（Ctrl+A, Ctrl+C など）かどうかを判定します。
     *
     * @param keyCode キーコード
     * @return システム予約されている場合は true
     */
    fun isSystemReserved(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_A,
        KeyEvent.KEYCODE_C,
        KeyEvent.KEYCODE_V,
        KeyEvent.KEYCODE_X,
        KeyEvent.KEYCODE_Y,
        KeyEvent.KEYCODE_Z -> true

        else -> false
    }

    /**
     * システム予約キーのラベルを取得します。
     *
     * @param keyCode キーコード
     * @return システム予約機能の説明ラベル
     */
    fun getReservedLabel(keyCode: Int): String = when (keyCode) {
        KeyEvent.KEYCODE_A -> "システム予約 (全選択)"
        KeyEvent.KEYCODE_C -> "システム予約 (コピー)"
        KeyEvent.KEYCODE_V -> "システム予約 (貼り付け)"
        KeyEvent.KEYCODE_X -> "システム予約 (切り取り)"
        KeyEvent.KEYCODE_Y -> "システム予約 (やり直し)"
        KeyEvent.KEYCODE_Z -> "システム予約 (元に戻す)"
        else -> ""
    }

    /**
     * 標準で固定予約されている Ctrl キー組み合わせ（Ctrl+J, Ctrl+G など）かどうかを判定します。
     *
     * @param keyCode キーコード
     * @return 標準予約されている場合は true
     */
    fun isSkkStandardReserved(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_J,
        KeyEvent.KEYCODE_G,
        KeyEvent.KEYCODE_Q,
        KeyEvent.KEYCODE_F,
        KeyEvent.KEYCODE_B,
        KeyEvent.KEYCODE_P,
        KeyEvent.KEYCODE_N -> true

        else -> false
    }

    /**
     * 標準予約キーのラベルを取得します。
     *
     * @param keyCode キーコード
     * @return 標準機能の説明ラベル
     */
    fun getSkkStandardLabel(keyCode: Int): String = when (keyCode) {
        KeyEvent.KEYCODE_J -> "標準予約 (確定)"
        KeyEvent.KEYCODE_G -> "標準予約 (キャンセル)"
        KeyEvent.KEYCODE_Q -> "標準予約 (かな/カナ切替)"
        KeyEvent.KEYCODE_F -> "標準予約 (右移動 / 次候補)"
        KeyEvent.KEYCODE_B -> "標準予約 (左移動 / 前候補)"
        KeyEvent.KEYCODE_P -> "標準予約 (上移動 / 前候補)"
        KeyEvent.KEYCODE_N -> "標準予約 (下移動 / 次候補)"
        else -> ""
    }

    /**
     * デフォルトのキー割り当てマップを取得します。
     *
     * @return キーコードと ShortcutAction のデフォルトマップ
     */
    fun getDefaultMappings(): MutableMap<Int, ShortcutAction> = mutableMapOf(
        KeyEvent.KEYCODE_B to ShortcutAction.CURSOR_LEFT,
        KeyEvent.KEYCODE_F to ShortcutAction.CURSOR_RIGHT,
        KeyEvent.KEYCODE_P to ShortcutAction.CURSOR_UP,
        KeyEvent.KEYCODE_N to ShortcutAction.CURSOR_DOWN,
        KeyEvent.KEYCODE_D to ShortcutAction.FORWARD_DELETE,
        KeyEvent.KEYCODE_H to ShortcutAction.DELETE_CHAR,
        KeyEvent.KEYCODE_E to ShortcutAction.LINE_END,
        KeyEvent.KEYCODE_K to ShortcutAction.KILL_LINE,
        KeyEvent.KEYCODE_S to ShortcutAction.LAUNCH_SETTINGS,
        KeyEvent.KEYCODE_O to ShortcutAction.OPEN_EMOJI,
        KeyEvent.KEYCODE_J to ShortcutAction.KANA_KEY,
        KeyEvent.KEYCODE_G to ShortcutAction.CANCEL,
        KeyEvent.KEYCODE_Q to ShortcutAction.TOGGLE_KANA,
        KeyEvent.KEYCODE_U to ShortcutAction.RE_CONVERSION,
        KeyEvent.KEYCODE_L to ShortcutAction.CONVERT_PREV_WORD,
        KeyEvent.KEYCODE_R to ShortcutAction.CONVERT_NEXT_WORD,
        KeyEvent.KEYCODE_W to ShortcutAction.KILL_WORD_BACKWARD,
        KeyEvent.KEYCODE_I to ShortcutAction.COMPLETION,
        KeyEvent.KEYCODE_SPACE to ShortcutAction.NONE,
        KeyEvent.KEYCODE_ENTER to ShortcutAction.NONE,
        KeyEvent.KEYCODE_TAB to ShortcutAction.NONE,
        KeyEvent.KEYCODE_DEL to ShortcutAction.KILL_LINE_BACKWARD,
        (KeyEvent.KEYCODE_SPACE or SHIFT_MASK) to ShortcutAction.OPEN_EMOJI,
        (KeyEvent.KEYCODE_ENTER or SHIFT_MASK) to ShortcutAction.INSERT_NEWLINE,
        (KeyEvent.KEYCODE_TAB or SHIFT_MASK) to ShortcutAction.NONE,
        (KeyEvent.KEYCODE_DEL or SHIFT_MASK) to ShortcutAction.FORWARD_DELETE,
    )

    /**
     * 設定から現在のショートカット割り当てマップを読み込みます。
     *
     * @param context コンテキスト
     * @return キーコードと ShortcutAction のマップ
     */
    fun loadMappings(context: Context): MutableMap<Int, ShortcutAction> =
        loadMappings(PreferenceManager.getDefaultSharedPreferences(context))

    /**
     * SharedPreferences から現在のショートカット割り当てマップを読み込みます。
     *
     * @param prefs SharedPreferences
     * @return キーコードと ShortcutAction のマップ
     */
    fun loadMappings(prefs: SharedPreferences): MutableMap<Int, ShortcutAction> {
        val mappings = getDefaultMappings()
        val jsonStr = prefs.getString(PREF_KEY, null)
        if (jsonStr.isNullOrEmpty()) {
            return mappings
        }
        try {
            val json = JSONObject(jsonStr)
            for (keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
                if (isSystemReserved(keyCode) || isSkkStandardReserved(keyCode)) continue
                val keyStr = ('A'.code + keyCode - KeyEvent.KEYCODE_A).toChar().toString()
                if (json.has(keyStr)) {
                    mappings[keyCode] = ShortcutAction.fromId(json.getString(keyStr))
                }
            }
            for ((keyCode, name) in SPECIAL_KEY_NAMES) {
                if (json.has(name)) {
                    mappings[keyCode] = ShortcutAction.fromId(json.getString(name))
                }
            }
        } catch (_: Exception) {
        }
        return mappings
    }

    /**
     * ショートカット割り当てマップを設定に保存します。
     *
     * @param context  コンテキスト
     * @param mappings キーコードと ShortcutAction のマップ
     */
    fun saveMappings(context: Context, mappings: Map<Int, ShortcutAction>) {
        saveMappings(PreferenceManager.getDefaultSharedPreferences(context), mappings)
    }

    /**
     * ショートカット割り当てマップを SharedPreferences に保存します。
     *
     * @param prefs    SharedPreferences
     * @param mappings キーコードと ShortcutAction のマップ
     */
    fun saveMappings(prefs: SharedPreferences, mappings: Map<Int, ShortcutAction>) {
        try {
            val json = JSONObject()
            for ((code, action) in mappings) {
                if (isSystemReserved(code) || isSkkStandardReserved(code)) continue
                val specialName = SPECIAL_KEY_NAMES[code]
                if (specialName != null) {
                    json.put(specialName, action.id)
                } else if (code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
                    val letter = ('A'.code + code - KeyEvent.KEYCODE_A).toChar()
                    json.put(letter.toString(), action.id)
                }
            }
            prefs.edit { putString(PREF_KEY, json.toString()) }
        } catch (_: Exception) {
        }
    }

    /**
     * キーショートカットの設定を初期状態にリセットします。
     *
     * @param context コンテキスト
     */
    fun resetToDefaults(context: Context) {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit {
                remove(PREF_KEY)
            }
    }
}
