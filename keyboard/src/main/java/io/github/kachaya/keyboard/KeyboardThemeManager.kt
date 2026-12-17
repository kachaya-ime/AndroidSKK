package io.github.kachaya.keyboard

import android.content.Context
import android.content.res.Configuration
import androidx.preference.PreferenceManager

/**
 * 画面キーボードのテーマ（ライト／ダーク／システム連動）の判定および
 * テーマ適用済み Context の生成を一元管理するオブジェクトです。
 */
object KeyboardThemeManager {

    /**
     * SharedPreferences のテーマ設定キー名。
     * デフォルトは "keyboard_theme"（SKK用）。JapaneseIME では "pref_keyboard_theme" を設定可能。
     */
    var prefKey: String = "keyboard_theme"

    enum class ThemeMode {
        AUTO,
        LIGHT,
        DARK;

        companion object {
            fun fromString(value: String?): ThemeMode = when (value?.lowercase()) {
                "light" -> LIGHT
                "dark" -> DARK
                "system", "auto" -> AUTO
                else -> AUTO
            }
        }
    }

    /**
     * 現在設定されている ThemeMode を返します。
     */
    fun getThemeMode(context: Context): ThemeMode {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val value = prefs.getString(prefKey, "auto")
        return ThemeMode.fromString(value)
    }

    /**
     * 現在のテーマ設定とシステム状態に基づいて、ダークテーマであるかどうかを判定します。
     */
    fun isDarkTheme(context: Context): Boolean = when (getThemeMode(context)) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.AUTO -> {
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
    }

    /**
     * キーボード用テーマ（ライト／ダーク）が適用された Configuration Context を生成して返します。
     * リソース（colors, drawables, styles）を DayNight 切り替えする際に使用します。
     */
    fun getThemedContext(context: Context): Context {
        val mode = getThemeMode(context)
        if (mode == ThemeMode.AUTO) return context

        val config = Configuration(context.resources.configuration).apply {
            uiMode = when (mode) {
                ThemeMode.DARK -> (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
                ThemeMode.LIGHT -> (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
                else -> uiMode
            }
        }
        return context.createConfigurationContext(config)
    }
}
