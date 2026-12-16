package io.github.kachaya.skk

import android.os.Bundle
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat

/**
 * Zenz AI 変換設定サブ画面のフラグメントクラスです。
 */
class ZenzSettingsFragment : PreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences_zenz, rootKey)

        bindSummaryWithDescription("zenz_temperature", "出力のランダム性（0.0で確定・安定）", "0.0")
        bindSummaryWithDescription("zenz_top_p", "累積確率による候補絞り込み（上位N%）", "0.90")
        bindSummaryWithDescription("zenz_top_k", "件数による候補絞り込み（上位N件）", "50")
        bindSummaryWithDescription("zenz_threads", "推論に使用するCPUスレッド数", "4")
        bindSummaryWithDescription("zenz_ctx_size", "LLMのコンテキストウィンドウサイズ", "512")
        bindSummaryWithDescription("zenz_max_tokens", "1回の変換で生成する最大トークン数", "16")
        bindSummaryWithDescription("zenz_max_candidates", "ブランチサンプリングで取得する候補数", "3")
    }

    private fun bindSummaryWithDescription(key: String, description: String, defaultValue: String) {
        val pref = findPreference<EditTextPreference>(key) ?: return
        pref.summaryProvider = Preference.SummaryProvider<EditTextPreference> {
            val value = pref.text?.takeIf { it.isNotBlank() } ?: defaultValue
            "$value （$description）"
        }
    }
}
