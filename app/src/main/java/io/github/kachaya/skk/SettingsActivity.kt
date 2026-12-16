package io.github.kachaya.skk

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.LayoutInflater
import android.webkit.WebView
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager
import io.github.kachaya.skk.keyboard.KeyConfig
import io.github.kachaya.skk.keyboard.LayoutManager
import io.github.kachaya.skk.keyboard.PhysicalKeyBinding
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.TreeMap

/**
 * SKK の動作設定やカスタマイズを行うための設定画面アクティビティです。
 *
 * Android Jetpack の Preference ライブラリを使用しており、入力ルール、表示設定、記号ボタンの定義などの
 * ユーザー設定を管理します。内部の [SettingsFragment] および各サブフラグメントが実際の UI 構築を担当します。
 */
class SettingsActivity : AppCompatActivity(),
    PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    private val backupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
        ::backupSettings
    )

    private val restoreLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
        ::restoreSettings
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.settings_activity)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(R.id.settings, SettingsFragment())
                .commit()
        }
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        supportFragmentManager.addOnBackStackChangedListener {
            supportActionBar?.apply {
                setDisplayHomeAsUpEnabled(true)
                if (supportFragmentManager.backStackEntryCount == 0) {
                    setTitle(R.string.title_activity_settings)
                }
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        if (!supportFragmentManager.popBackStackImmediate()) {
            finish()
        }
        return true
    }

    override fun onPreferenceStartFragment(
        caller: PreferenceFragmentCompat,
        pref: Preference
    ): Boolean {
        val fragmentName = pref.fragment ?: return false
        val fragment = supportFragmentManager.fragmentFactory.instantiate(classLoader, fragmentName).apply {
            arguments = pref.extras
        }
        supportFragmentManager.beginTransaction()
            .replace(R.id.settings, fragment)
            .addToBackStack(null)
            .commit()
        pref.title?.let { title ->
            supportActionBar?.apply {
                this.title = title
                setDisplayHomeAsUpEnabled(true)
            }
        }
        return true
    }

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

    /**
     * 入力・変換設定サブ画面のフラグメントクラスです。
     */
    class InputSettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences_input, rootKey)
        }
    }

    /**
     * 物理キーボード設定サブ画面のフラグメントクラスです。
     */
    class PhysicalKeyboardSettingsFragment : PreferenceFragmentCompat() {

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences_physical_keyboard, rootKey)

            setupKeyPref(PhysicalKeyBinding.KEY_TOGGLE_EN_JP, "日英切り替えキー")
            setupKeyPref(PhysicalKeyBinding.KEY_JAPANESE_MODE, "日本語モード変更キー")
            setupKeyPref(PhysicalKeyBinding.KEY_ENGLISH_MODE, "英語モード変更キー")

            findPreference<Preference>("open_system_hard_keyboard_settings")
                ?.setOnPreferenceClickListener {
                    openSystemPhysicalKeyboardSettings()
                    true
                }

            updateKeyPrefEnabledState()
        }

        private fun openSystemPhysicalKeyboardSettings() {
            val candidateIntents = listOf(
                Intent(Settings.ACTION_HARD_KEYBOARD_SETTINGS),
                Intent("android.settings.KEYBOARD_SETTINGS"), // Android 14+ (API 34+)
                Intent(Settings.ACTION_INPUT_METHOD_SETTINGS),
                Intent("android.settings.INPUT_METHOD_AND_LANGUAGE_SETTINGS"),
                Intent(Settings.ACTION_SETTINGS)
            )

            val launched = candidateIntents.any { intent ->
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { startActivity(intent) }.isSuccess
            }

            if (!launched) {
                Toast.makeText(requireContext(), "システム設定画面を開けませんでした", Toast.LENGTH_SHORT).show()
            }
        }

        private fun updateKeyPrefEnabledState() {
            findPreference<PreferenceCategory>("category_mode_keys")?.apply {
                isEnabled = true
                summary = null
            }
        }

        private fun setupKeyPref(
            prefKey: String,
            title: String,
            defaultSerialized: String = PhysicalKeyBinding.getDefaultSerialized(prefKey)
        ) {
            val pref = findPreference<Preference>(prefKey) ?: return
            val binding = PhysicalKeyBinding.load(requireContext(), prefKey)
            pref.summary = binding.displayLabel

            pref.setOnPreferenceClickListener {
                showKeyCaptureDialog(pref, prefKey, defaultSerialized, title)
                true
            }
        }

        private fun showKeyCaptureDialog(
            pref: Preference,
            prefKey: String,
            defaultSerialized: String,
            title: String
        ) {
            val context = requireContext()
            var capturedBinding = PhysicalKeyBinding.load(context, prefKey)

            val dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_key_capture, null)
            val keyLabelText = dialogView.findViewById<TextView>(R.id.text_captured_key)
            val buttonClear = dialogView.findViewById<Button>(R.id.button_clear)
            val buttonResetDefault = dialogView.findViewById<Button>(R.id.button_reset_default)

            keyLabelText.text = capturedBinding.displayLabel

            val dialog = AlertDialog.Builder(context)
                .setTitle(title)
                .setView(dialogView)
                .setPositiveButton("保存") { _, _ ->
                    PhysicalKeyBinding.save(context, prefKey, capturedBinding)
                    pref.summary = capturedBinding.displayLabel
                }
                .setNegativeButton("キャンセル", null)
                .create()

            buttonClear.setOnClickListener {
                capturedBinding = PhysicalKeyBinding(0)
                keyLabelText.text = capturedBinding.displayLabel
            }

            buttonResetDefault.setOnClickListener {
                capturedBinding = PhysicalKeyBinding.deserialize(defaultSerialized)
                keyLabelText.text = capturedBinding.displayLabel
            }

            dialog.setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false

                if (keyCode == KeyEvent.KEYCODE_BACK && event.repeatCount == 0) {
                    dialog.dismiss()
                    return@setOnKeyListener true
                }

                // 単体の修飾キー（Fnキー, Shift, Ctrl, Alt）押下時は組み合わせキー入力を待つため無視
                if (keyCode in MODIFIER_KEY_CODES) {
                    return@setOnKeyListener true
                }

                val meta = PhysicalKeyBinding.getNormalizedMetaState(event)
                capturedBinding = PhysicalKeyBinding(keyCode, meta)
                keyLabelText.text = capturedBinding.displayLabel
                true
            }

            dialog.show()
        }

        companion object {
            private val MODIFIER_KEY_CODES = setOf(
                KeyEvent.KEYCODE_FUNCTION,
                KeyEvent.KEYCODE_SHIFT_LEFT,
                KeyEvent.KEYCODE_SHIFT_RIGHT,
                KeyEvent.KEYCODE_CTRL_LEFT,
                KeyEvent.KEYCODE_CTRL_RIGHT,
                KeyEvent.KEYCODE_ALT_LEFT,
                KeyEvent.KEYCODE_ALT_RIGHT
            )
        }
    }

    /**
     * 表示設定サブ画面のフラグメントクラスです。
     */
    class DisplaySettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences_display, rootKey)
        }
    }

    /**
     * 画面キーボード設定サブ画面のフラグメントクラスです。
     */
    class KeyboardSettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences_screen_keyboard, rootKey)
        }
    }

    /**
     * 辞書・学習設定サブ画面のフラグメントクラスです。
     */
    class DictionarySettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences_dictionary, rootKey)
        }
    }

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

    /**
     * 現在の設定（SharedPreferences およびキーボードレイアウト）を JSON ファイルにバックアップします。
     */
    private fun backupSettings(uri: Uri?) {
        if (uri == null) return
        runCatching {
            contentResolver.openOutputStream(uri, "wt")?.use { os ->
                val prefs = PreferenceManager.getDefaultSharedPreferences(this)
                val sortedMap = TreeMap<String, Any?>()

                prefs.all.forEach { (key, value) ->
                    if (LAYOUT_KEY_SUFFIXES.none { key.endsWith(it) }) {
                        sortedMap[key] = value
                    }
                }

                LayoutManager.getManagedKeys().forEach { key ->
                    LayoutManager.loadLayout(this, key, null)?.let { layoutStr ->
                        sortedMap[key] = KeyConfig.layoutFromAnyString(layoutStr)
                    }
                }

                val jsonOutput = buildString {
                    append("{\n")
                    sortedMap.entries.forEachIndexed { index, (key, value) ->
                        append("  \"").append(key).append("\": ")
                        when (value) {
                            is Array<*> -> {
                                @Suppress("UNCHECKED_CAST")
                                append(KeyConfig.layoutToJsonString(value as Array<Array<KeyConfig>>))
                            }
                            is String -> append(JSONObject.quote(value))
                            else -> append(value)
                        }
                        if (index < sortedMap.size - 1) append(',')
                        append('\n')
                    }
                    append('}')
                }

                os.write(jsonOutput.toByteArray(StandardCharsets.UTF_8))
                Toast.makeText(this, "バックアップを保存しました", Toast.LENGTH_SHORT).show()
            }
        }.onFailure { e ->
            Toast.makeText(this, "バックアップの保存に失敗しました: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * 指定された JSON ファイルから設定およびキーボードレイアウトを復元します。
     */
    private fun restoreSettings(uri: Uri?) {
        if (uri == null) return
        runCatching {
            val content = contentResolver.openInputStream(uri)?.bufferedReader(StandardCharsets.UTF_8)?.use {
                it.readText()
            } ?: return

            val json = JSONObject(content)
            val editor = PreferenceManager.getDefaultSharedPreferences(this).edit()

            json.keys().forEach { key ->
                when (val value = json.get(key)) {
                    is JSONArray -> LayoutManager.saveLayout(this, key, value.toString())
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is String -> editor.putString(key, value)
                }
            }
            editor.putLong(LayoutManager.PREF_LAYOUT_UPDATED, System.currentTimeMillis())
            editor.apply()
            Toast.makeText(this, "設定を復元しました", Toast.LENGTH_SHORT).show()
            recreate()
        }.onFailure { e ->
            Toast.makeText(this, "復元に失敗しました: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * assets/legal_info.html から法的情報を WebView でダイアログ表示します。
     */
    private fun showLegalInfoDialog() {
        val webView = WebView(this).apply {
            loadUrl("file:///android_asset/legal_info.html")
        }

        AlertDialog.Builder(this)
            .setTitle("法的情報・ライセンス")
            .setView(webView)
            .setPositiveButton("閉じる", null)
            .show()
    }

    companion object {
        private val LAYOUT_KEY_SUFFIXES = listOf("_normal", "_shift", "_symbol", "_primary", "_secondary")
    }
}
