package io.github.kachaya.skk

import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager
import java.io.File
import java.util.Date

/**
 * Nagamochi AI の学習内容（Recurrent State）をメンテナンスする設定画面フラグメントです。
 *
 * 学習状態ファイルの情報表示、バックアップ（エクスポート）、復元（インポート）、初期化を行います。
 * 変更後は [NagamochiConfig.PREF_KEY_NAGAMOCHI_STATE_TOKEN] を更新し、
 * 動作中のエンジンに状態の再読込を促します。
 */
class NagamochiLearningFragment : PreferenceFragmentCompat() {

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> exportState(uri) }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> importState(uri) }

    private val stateFile: File
        get() = File(requireContext().filesDir, NagamochiConfig.STATE_FILE_NAME)

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences_nagamochi_learning, rootKey)

        findPreference<Preference>("nagamochi_state_export")?.setOnPreferenceClickListener {
            if (hasState()) {
                exportLauncher.launch("nagamochi_state.bin")
            } else {
                toast("学習内容がありません")
            }
            true
        }
        findPreference<Preference>("nagamochi_state_import")?.setOnPreferenceClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("学習内容の復元")
                .setMessage("現在の学習内容は上書きされます。ファイルを選択しますか？")
                .setPositiveButton("選択") { _, _ -> importLauncher.launch(arrayOf("*/*")) }
                .setNegativeButton("キャンセル", null)
                .show()
            true
        }
        findPreference<Preference>("nagamochi_state_reset")?.setOnPreferenceClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("学習内容の初期化")
                .setMessage("Nagamochi AI の学習内容をすべて消去しますか？\n（ユーザー辞書は削除されません）")
                .setPositiveButton("初期化") { _, _ ->
                    stateFile.delete()
                    notifyStateChanged()
                    toast("学習内容を初期化しました")
                    updateInfo()
                }
                .setNegativeButton("キャンセル", null)
                .show()
            true
        }
        updateInfo()
    }

    override fun onResume() {
        super.onResume()
        updateInfo()
    }

    private fun hasState(): Boolean = stateFile.let { it.exists() && it.length() > 0 }

    private fun updateInfo() {
        val pref = findPreference<Preference>("nagamochi_state_info") ?: return
        val file = stateFile
        pref.summary = if (hasState()) {
            val size = Formatter.formatShortFileSize(requireContext(), file.length())
            val date = DateFormat.format("yyyy/MM/dd HH:mm:ss", Date(file.lastModified()))
            "サイズ: $size\n最終更新: $date"
        } else {
            "学習内容はありません"
        }
    }

    private fun notifyStateChanged() {
        PreferenceManager.getDefaultSharedPreferences(requireContext()).edit {
            putString(NagamochiConfig.PREF_KEY_NAGAMOCHI_STATE_TOKEN, System.nanoTime().toString())
        }
    }

    private fun exportState(uri: Uri?) {
        if (uri == null) return
        runCatching {
            requireContext().contentResolver.openOutputStream(uri, "wt")?.use { out ->
                stateFile.inputStream().use { it.copyTo(out) }
            }
            toast("学習内容を書き出しました")
        }.onFailure { toast("書き出しに失敗しました: ${it.message}") }
    }

    private fun importState(uri: Uri?) {
        if (uri == null) return
        val tmp = File(requireContext().filesDir, NagamochiConfig.STATE_FILE_NAME + ".tmp")
        runCatching {
            requireContext().contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { input.copyTo(it) }
            } ?: error("ファイルを開けません")
            check(tmp.length() > 0) { "ファイルが空です" }
            val target = stateFile
            target.delete()
            check(tmp.renameTo(target)) { "保存に失敗しました" }
            notifyStateChanged()
            toast("学習内容を復元しました")
            updateInfo()
        }.onFailure {
            tmp.delete()
            toast("復元に失敗しました: ${it.message}")
        }
    }

    private fun toast(message: String) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
    }
}
