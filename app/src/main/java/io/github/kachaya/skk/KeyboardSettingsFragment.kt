package io.github.kachaya.skk

import android.os.Bundle
import androidx.preference.PreferenceFragmentCompat

/**
 * 画面キーボード設定サブ画面のフラグメントクラスです。
 */
class KeyboardSettingsFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences_screen_keyboard, rootKey)
    }
}
