package io.github.kachaya.skk

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager

/**
 * ルート設定画面のフラグメントクラスです。
 */
class SettingsFragment : PreferenceFragmentCompat() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        InputService.setupDefaultPreferences(context)
        setPreferencesFromResource(R.xml.root_preferences, rootKey)

        findPreference<Preference>("legal_info")?.setOnPreferenceClickListener {
            (activity as? SettingsActivity)?.showLegalInfoDialog()
            true
        }

        findPreference<Preference>("app_version")?.summary = BuildConfig.VERSION_NAME

        findPreference<Preference>("backup_settings")?.setOnPreferenceClickListener {
            (activity as? SettingsActivity)?.backupLauncher?.launch("skk_backup.json")
            true
        }

        findPreference<Preference>("restore_settings")?.setOnPreferenceClickListener {
            (activity as? SettingsActivity)?.restoreLauncher?.launch(
                arrayOf("application/json", "text/plain")
            )
            true
        }

        findPreference<Preference>("reset_settings")?.setOnPreferenceClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("設定の初期化")
                .setMessage("すべての設定を初期状態に戻しますか？\n（学習辞書は初期化されません）")
                .setPositiveButton("初期化") { _, _ ->
                    val ctx = requireContext()
                    PreferenceManager.getDefaultSharedPreferences(ctx).edit().clear().apply()
                    LayoutManager.clearLayouts(ctx)
                    InputService.setupDefaultPreferences(ctx)
                    Toast.makeText(ctx, "設定を初期化しました", Toast.LENGTH_SHORT).show()
                    activity?.recreate()
                }
                .setNegativeButton("キャンセル", null)
                .show()
            true
        }
    }
}
