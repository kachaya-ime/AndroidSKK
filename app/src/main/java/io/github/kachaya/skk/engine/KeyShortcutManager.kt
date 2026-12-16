package io.github.kachaya.skk.engine

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent
import androidx.preference.PreferenceManager
import org.json.JSONObject

/**
 * キーショートカット（Ctrl+アルファベット、Shift+特殊キー等）のカスタマイズ設定を管理するクラスです。
 */
object KeyShortcutManager {

    const val PREF_KEY = "ctrl_shortcuts_config"
    const val SHIFT_MASK = 0x10000

    /**
     * システムで予約されている Ctrl キー組み合わせ（Ctrl+A, Ctrl+C など）かどうかを判定します。
     *
     * @param keyCode キーコード
     * @return システム予約されている場合は true
     */
    @JvmStatic
    fun isSystemReserved(keyCode: Int): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_A,
            KeyEvent.KEYCODE_C,
            KeyEvent.KEYCODE_V,
            KeyEvent.KEYCODE_X,
            KeyEvent.KEYCODE_Y,
            KeyEvent.KEYCODE_Z -> true
            else -> false
        }
    }

    /**
     * システム予約キーのラベルを取得します。
     *
     * @param keyCode キーコード
     * @return システム予約機能の説明ラベル
     */
    @JvmStatic
    fun getReservedLabel(keyCode: Int): String {
        return when (keyCode) {
            KeyEvent.KEYCODE_A -> "システム予約 (全選択)"
            KeyEvent.KEYCODE_C -> "システム予約 (コピー)"
            KeyEvent.KEYCODE_V -> "システム予約 (貼り付け)"
            KeyEvent.KEYCODE_X -> "システム予約 (切り取り)"
            KeyEvent.KEYCODE_Y -> "システム予約 (やり直し)"
            KeyEvent.KEYCODE_Z -> "システム予約 (元に戻す)"
            else -> ""
        }
    }

    /**
     * SKK 標準で固定予約されている Ctrl キー組み合わせ（Ctrl+J, Ctrl+G など）かどうかを判定します。
     *
     * @param keyCode キーコード
     * @return SKK 標準予約されている場合は true
     */
    @JvmStatic
    fun isSkkStandardReserved(keyCode: Int): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_J,
            KeyEvent.KEYCODE_G,
            KeyEvent.KEYCODE_Q,
            KeyEvent.KEYCODE_F,
            KeyEvent.KEYCODE_B,
            KeyEvent.KEYCODE_P,
            KeyEvent.KEYCODE_N -> true
            else -> false
        }
    }

    /**
     * SKK 標準予約キーのラベルを取得します。
     *
     * @param keyCode キーコード
     * @return SKK 標準機能の説明ラベル
     */
    @JvmStatic
    fun getSkkStandardLabel(keyCode: Int): String {
        return when (keyCode) {
            KeyEvent.KEYCODE_J -> "SKK標準 (確定)"
            KeyEvent.KEYCODE_G -> "SKK標準 (キャンセル)"
            KeyEvent.KEYCODE_Q -> "SKK標準 (かな/カナ切替)"
            KeyEvent.KEYCODE_F -> "SKK標準 (右移動 / 次候補)"
            KeyEvent.KEYCODE_B -> "SKK標準 (左移動 / 前候補)"
            KeyEvent.KEYCODE_P -> "SKK標準 (上移動 / 前候補)"
            KeyEvent.KEYCODE_N -> "SKK標準 (下移動 / 次候補)"
            else -> ""
        }
    }

    /**
     * デフォルトのキー割り当てマップを取得します。
     *
     * @return キーコードと ShortcutAction のデフォルトマップ
     */
    @JvmStatic
    fun getDefaultMappings(): MutableMap<Int, ShortcutAction> {
        val defaults = HashMap<Int, ShortcutAction>()
        defaults[KeyEvent.KEYCODE_B] = ShortcutAction.CURSOR_LEFT
        defaults[KeyEvent.KEYCODE_F] = ShortcutAction.CURSOR_RIGHT
        defaults[KeyEvent.KEYCODE_P] = ShortcutAction.CURSOR_UP
        defaults[KeyEvent.KEYCODE_N] = ShortcutAction.CURSOR_DOWN
        defaults[KeyEvent.KEYCODE_D] = ShortcutAction.FORWARD_DELETE
        defaults[KeyEvent.KEYCODE_H] = ShortcutAction.DELETE_CHAR
        defaults[KeyEvent.KEYCODE_E] = ShortcutAction.LINE_END
        defaults[KeyEvent.KEYCODE_K] = ShortcutAction.KILL_LINE
        defaults[KeyEvent.KEYCODE_S] = ShortcutAction.LAUNCH_SETTINGS
        defaults[KeyEvent.KEYCODE_O] = ShortcutAction.OPEN_EMOJI
        defaults[KeyEvent.KEYCODE_J] = ShortcutAction.KANA_KEY
        defaults[KeyEvent.KEYCODE_G] = ShortcutAction.CANCEL
        defaults[KeyEvent.KEYCODE_Q] = ShortcutAction.TOGGLE_KANA
        defaults[KeyEvent.KEYCODE_U] = ShortcutAction.RE_CONVERSION
        defaults[KeyEvent.KEYCODE_L] = ShortcutAction.CONVERT_PREV_WORD
        defaults[KeyEvent.KEYCODE_R] = ShortcutAction.CONVERT_NEXT_WORD
        defaults[KeyEvent.KEYCODE_W] = ShortcutAction.KILL_WORD_BACKWARD
        defaults[KeyEvent.KEYCODE_I] = ShortcutAction.COMPLETION
        defaults[KeyEvent.KEYCODE_SPACE] = ShortcutAction.NONE
        defaults[KeyEvent.KEYCODE_ENTER] = ShortcutAction.NONE
        defaults[KeyEvent.KEYCODE_TAB] = ShortcutAction.NONE
        defaults[KeyEvent.KEYCODE_DEL] = ShortcutAction.KILL_LINE_BACKWARD

        defaults[KeyEvent.KEYCODE_SPACE or SHIFT_MASK] = ShortcutAction.OPEN_EMOJI
        defaults[KeyEvent.KEYCODE_ENTER or SHIFT_MASK] = ShortcutAction.INSERT_NEWLINE
        defaults[KeyEvent.KEYCODE_TAB or SHIFT_MASK] = ShortcutAction.NONE
        defaults[KeyEvent.KEYCODE_DEL or SHIFT_MASK] = ShortcutAction.FORWARD_DELETE
        return defaults
    }

    /**
     * 設定から現在のショートカット割り当てマップを読み込みます。
     *
     * @param context コンテキスト
     * @return キーコードと ShortcutAction のマップ
     */
    @JvmStatic
    fun loadMappings(context: Context): MutableMap<Int, ShortcutAction> {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        return loadMappings(prefs)
    }

    /**
     * SharedPreferences から現在のショートカット割り当てマップを読み込みます。
     *
     * @param prefs SharedPreferences
     * @return キーコードと ShortcutAction のマップ
     */
    @JvmStatic
    fun loadMappings(prefs: SharedPreferences): MutableMap<Int, ShortcutAction> {
        val mappings = getDefaultMappings()
        val jsonStr = prefs.getString(PREF_KEY, null)
        if (jsonStr.isNullOrEmpty()) {
            return mappings
        }
        try {
            val json = JSONObject(jsonStr)
            for (keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
                if (isSystemReserved(keyCode) || isSkkStandardReserved(keyCode)) {
                    continue
                }
                val letter = ('A'.code + keyCode - KeyEvent.KEYCODE_A).toChar()
                val keyStr = letter.toString()
                if (json.has(keyStr)) {
                    val actionId = json.getString(keyStr)
                    mappings[keyCode] = ShortcutAction.fromId(actionId)
                }
            }
            if (json.has("SPACE")) {
                mappings[KeyEvent.KEYCODE_SPACE] = ShortcutAction.fromId(json.getString("SPACE"))
            }
            if (json.has("ENTER")) {
                mappings[KeyEvent.KEYCODE_ENTER] = ShortcutAction.fromId(json.getString("ENTER"))
            }
            if (json.has("TAB")) {
                mappings[KeyEvent.KEYCODE_TAB] = ShortcutAction.fromId(json.getString("TAB"))
            }
            if (json.has("DEL")) {
                mappings[KeyEvent.KEYCODE_DEL] = ShortcutAction.fromId(json.getString("DEL"))
            }
            if (json.has("SHIFT_SPACE")) {
                mappings[KeyEvent.KEYCODE_SPACE or SHIFT_MASK] = ShortcutAction.fromId(json.getString("SHIFT_SPACE"))
            }
            if (json.has("SHIFT_ENTER")) {
                mappings[KeyEvent.KEYCODE_ENTER or SHIFT_MASK] = ShortcutAction.fromId(json.getString("SHIFT_ENTER"))
            }
            if (json.has("SHIFT_TAB")) {
                mappings[KeyEvent.KEYCODE_TAB or SHIFT_MASK] = ShortcutAction.fromId(json.getString("SHIFT_TAB"))
            }
            if (json.has("SHIFT_DEL")) {
                mappings[KeyEvent.KEYCODE_DEL or SHIFT_MASK] = ShortcutAction.fromId(json.getString("SHIFT_DEL"))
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
    @JvmStatic
    fun saveMappings(context: Context, mappings: Map<Int, ShortcutAction>) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        saveMappings(prefs, mappings)
    }

    /**
     * ショートカット割り当てマップを SharedPreferences に保存します。
     *
     * @param prefs    SharedPreferences
     * @param mappings キーコードと ShortcutAction のマップ
     */
    @JvmStatic
    fun saveMappings(prefs: SharedPreferences, mappings: Map<Int, ShortcutAction>) {
        try {
            val json = JSONObject()
            for ((code, action) in mappings) {
                if (isSystemReserved(code) || isSkkStandardReserved(code)) {
                    continue
                }
                when (code) {
                    KeyEvent.KEYCODE_SPACE -> json.put("SPACE", action.id)
                    KeyEvent.KEYCODE_ENTER -> json.put("ENTER", action.id)
                    KeyEvent.KEYCODE_TAB -> json.put("TAB", action.id)
                    KeyEvent.KEYCODE_DEL -> json.put("DEL", action.id)
                    KeyEvent.KEYCODE_SPACE or SHIFT_MASK -> json.put("SHIFT_SPACE", action.id)
                    KeyEvent.KEYCODE_ENTER or SHIFT_MASK -> json.put("SHIFT_ENTER", action.id)
                    KeyEvent.KEYCODE_TAB or SHIFT_MASK -> json.put("SHIFT_TAB", action.id)
                    KeyEvent.KEYCODE_DEL or SHIFT_MASK -> json.put("SHIFT_DEL", action.id)
                    in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> {
                        val letter = ('A'.code + code - KeyEvent.KEYCODE_A).toChar()
                        json.put(letter.toString(), action.id)
                    }
                }
            }
            prefs.edit().putString(PREF_KEY, json.toString()).apply()
        } catch (_: Exception) {
        }
    }

    /**
     * キーショートカットの設定を初期状態にリセットします。
     *
     * @param context コンテキスト
     */
    @JvmStatic
    fun resetToDefaults(context: Context) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit().remove(PREF_KEY).apply()
    }
}
