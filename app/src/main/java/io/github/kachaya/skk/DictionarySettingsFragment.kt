package io.github.kachaya.skk

import android.os.Bundle
import androidx.preference.PreferenceFragmentCompat

/**
 * 辞書・学習設定サブ画面のフラグメントクラスです。
 */
class DictionarySettingsFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences_dictionary, rootKey)
    }
}
