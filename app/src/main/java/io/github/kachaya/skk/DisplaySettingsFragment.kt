package io.github.kachaya.skk

import android.os.Bundle
import androidx.preference.PreferenceFragmentCompat

/**
 * 表示設定サブ画面のフラグメントクラスです。
 */
class DisplaySettingsFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences_display, rootKey)
    }
}
