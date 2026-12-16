package io.github.kachaya.skk

import android.os.Bundle
import androidx.preference.PreferenceFragmentCompat

/**
 * 入力・変換設定サブ画面のフラグメントクラスです。
 */
class InputSettingsFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences_input, rootKey)
    }
}
