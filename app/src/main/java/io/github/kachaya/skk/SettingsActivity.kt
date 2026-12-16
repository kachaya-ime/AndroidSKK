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
import androidx.activity.result.ActivityResultLauncher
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
import java.io.BufferedReader
import java.io.InputStreamReader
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

    /** バックアップ設定を JSON ファイルとして出力するための ActivityResultLauncher。 */
    private val mBackupLauncher: ActivityResultLauncher<String> = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
        this::backupSettings
    )

    /** JSON ファイルから設定を復元するための ActivityResultLauncher。 */
    private val mRestoreLauncher: ActivityResultLauncher<Array<String>> = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
        this::restoreSettings
    )

    /**
     * アクティビティ生成時の初期化を行います。
     * 設定用のフラグメントを画面に配置し、アクションバーのセットアップを行います。
     *
     * @param savedInstanceState 保存された状態
     */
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
            supportActionBar?.let { ab ->
                if (supportFragmentManager.backStackEntryCount > 0) {
                    ab.setDisplayHomeAsUpEnabled(true)
                } else {
                    ab.setDisplayHomeAsUpEnabled(true)
                    ab.setTitle(R.string.title_activity_settings)
                }
            }
        }
    }

    /**
     * ナビゲーションバーの戻るボタン（アップナビゲーション）が押された際の処理です。
     * バックスタックにフラグメントが存在する場合は前の画面に戻り、なければアクティビティを終了します。
     *
     * @return 遷移を消費した場合は true
     */
    override fun onSupportNavigateUp(): Boolean {
        if (supportFragmentManager.popBackStackImmediate()) {
            return true
        }
        finish()
        return true
    }

    /**
     * プレファレンス画面でネストされたサブフラグメントへの遷移が要求された際に呼び出されます。
     * 指定された [PreferenceFragmentCompat] をインスタンス化し、バックスタックに追加して画面を切り替えます。
     *
     * @param caller 呼び出し元の PreferenceFragmentCompat
     * @param pref 選択された Preference
     * @return 画面遷移を正常に処理した場合は true
     */
    override fun onPreferenceStartFragment(
        caller: PreferenceFragmentCompat,
        pref: Preference
    ): Boolean {
        val args = pref.extras
        val fragmentName = pref.fragment ?: return false
        val fragment = supportFragmentManager.fragmentFactory.instantiate(
            classLoader,
            fragmentName
        )
        fragment.arguments = args
        supportFragmentManager.beginTransaction()
            .replace(R.id.settings, fragment)
            .addToBackStack(null)
            .commit()
        if (pref.title != null) {
            supportActionBar?.apply {
                title = pref.title
                setDisplayHomeAsUpEnabled(true)
            }
        }
        return true
    }

    /**
     * ルート設定画面のフラグメントクラスです。
     *
     * 法的情報ダイアログの表示、アプリバージョンの動的反映、設定のバックアップ・復元、
     * および全設定の初期化処理のイベントハンドラを登録します。
     */
    class SettingsFragment : PreferenceFragmentCompat() {

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            InputService.setupDefaultPreferences(context)
            setPreferencesFromResource(R.xml.root_preferences, rootKey)

            findPreference<Preference>("legal_info")?.setOnPreferenceClickListener {
                (activity as? SettingsActivity)?.showLegalInfoDialog()
                true
            }

            // アプリバージョンのサマリーに現在のビルド情報を動的に反映
            findPreference<Preference>("app_version")?.summary = BuildConfig.VERSION_NAME

            findPreference<Preference>("backup_settings")?.setOnPreferenceClickListener {
                (activity as? SettingsActivity)?.mBackupLauncher?.launch("skk_backup.json")
                true
            }

            findPreference<Preference>("restore_settings")?.setOnPreferenceClickListener {
                (activity as? SettingsActivity)?.mRestoreLauncher?.launch(
                    arrayOf("application/json", "text/plain")
                )
                true
            }

            findPreference<Preference>("reset_settings")?.setOnPreferenceClickListener {
                AlertDialog.Builder(requireContext())
                    .setTitle("設定の初期化")
                    .setMessage("すべての設定を初期状態に戻しますか？\n（学習辞書は初期化されません）")
                    .setPositiveButton("初期化") { _, _ ->
                        val prefs = PreferenceManager.getDefaultSharedPreferences(requireContext())
                        prefs.edit().clear().apply()
                        LayoutManager.clearLayouts(requireContext())
                        InputService.setupDefaultPreferences(requireContext())
                        Toast.makeText(requireContext(), "設定を初期化しました", Toast.LENGTH_SHORT).show()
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
     *
     * 起動時の入力モード、句読点表記（「。」/「．」、「、」/「，」）、半角カタカナ使用の有無、
     * SandS (Space and Shift) 設定などを管理します。
     */
    class InputSettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences_input, rootKey)
        }
    }

    /**
     * 物理キーボード設定サブ画面のフラグメントクラスです。
     *
     * 日英切替キーやモード変更キーのキャプチャ・カスタマイズ、および OS の物理キーボード設定画面の呼び出しを担当します。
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

        /**
         * OSの物理キーボード / キーボード設定画面を開きます。
         * Android 14/15 などの新しい Android OS バージョンや、メーカー独自の端末設定の変更に対応するため、
         * 複数のインテントアクションを優先順にフォールバックしながら試行します。
         */
        private fun openSystemPhysicalKeyboardSettings() {
            val context = requireContext()
            val candidateIntents = arrayOf(
                Intent(Settings.ACTION_HARD_KEYBOARD_SETTINGS),
                Intent("android.settings.KEYBOARD_SETTINGS"), // Android 14+ (API 34+)
                Intent(Settings.ACTION_INPUT_METHOD_SETTINGS),
                Intent("android.settings.INPUT_METHOD_AND_LANGUAGE_SETTINGS"),
                Intent(Settings.ACTION_SETTINGS)
            )

            var launched = false
            for (intent in candidateIntents) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    startActivity(intent)
                    launched = true
                    break
                } catch (_: Exception) {
                    // 次のインテントを試行
                }
            }

            if (!launched) {
                Toast.makeText(context, "システム設定画面を開けませんでした", Toast.LENGTH_SHORT).show()
            }
        }

        /**
         * モード切替キー設定カテゴリーの有効状態とサマリーを更新します。
         */
        private fun updateKeyPrefEnabledState() {
            findPreference<PreferenceCategory>("category_mode_keys")?.apply {
                isEnabled = true
                summary = null
            }
        }

        /**
         * 指定されたキー設定プレファレンスのサマリーを更新し、クリック時のキーキャプチャダイアログを表示するイベントを設定します。
         *
         * @param prefKey 設定キー文字列
         * @param title ダイアログタイトル
         */
        private fun setupKeyPref(prefKey: String, title: String) {
            setupKeyPref(prefKey, PhysicalKeyBinding.getDefaultSerialized(prefKey), title)
        }

        /**
         * デフォルト値を指定して、キー設定プレファレンスのサマリー更新およびクリックイベントを設定します。
         *
         * @param prefKey 設定キー文字列
         * @param defaultSerialized デフォルトキーバインドのシリアライズ文字列
         * @param title ダイアログタイトル
         */
        private fun setupKeyPref(prefKey: String, defaultSerialized: String, title: String) {
            val pref = findPreference<Preference>(prefKey) ?: return

            val context = requireContext()
            val binding = PhysicalKeyBinding.load(context, prefKey)
            pref.summary = binding.getDisplayLabel()

            pref.setOnPreferenceClickListener {
                showKeyCaptureDialog(pref, prefKey, defaultSerialized, title)
                true
            }
        }

        /**
         * 物理キーボードのキー入力を検知して新しいキーバインドを設定するためのキャプチャダイアログを表示します。
         *
         * @param pref 対象の Preference
         * @param prefKey 設定キー文字列
         * @param defaultSerialized デフォルト値のシリアライズ文字列
         * @param title ダイアログタイトル
         */
        private fun showKeyCaptureDialog(
            pref: Preference,
            prefKey: String,
            defaultSerialized: String,
            title: String
        ) {
            val context = requireContext()
            val currentBinding = PhysicalKeyBinding.load(context, prefKey)
            val capturedBinding = arrayOf(currentBinding)

            val dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_key_capture, null)
            val keyLabelText = dialogView.findViewById<TextView>(R.id.text_captured_key)
            val buttonClear = dialogView.findViewById<Button>(R.id.button_clear)
            val buttonResetDefault = dialogView.findViewById<Button>(R.id.button_reset_default)

            keyLabelText.text = currentBinding.getDisplayLabel()

            val dialog = AlertDialog.Builder(context)
                .setTitle(title)
                .setView(dialogView)
                .setPositiveButton("保存") { _, _ ->
                    PhysicalKeyBinding.save(context, prefKey, capturedBinding[0])
                    pref.summary = capturedBinding[0].getDisplayLabel()
                }
                .setNegativeButton("キャンセル", null)
                .create()

            buttonClear.setOnClickListener {
                val emptyBinding = PhysicalKeyBinding(0)
                capturedBinding[0] = emptyBinding
                keyLabelText.text = emptyBinding.getDisplayLabel()
            }

            buttonResetDefault.setOnClickListener {
                val defaultBinding = PhysicalKeyBinding.deserialize(defaultSerialized)
                capturedBinding[0] = defaultBinding
                keyLabelText.text = defaultBinding.getDisplayLabel()
            }

            dialog.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (keyCode == KeyEvent.KEYCODE_BACK && event.repeatCount == 0) {
                        dialog.dismiss()
                        return@setOnKeyListener true
                    }

                    // 単体の修飾キー（Fnキー, Shift, Ctrl, Alt）押下時は組み合わせキー入力を待つため無視
                    if (keyCode == KeyEvent.KEYCODE_FUNCTION || keyCode == 119 ||
                        keyCode == KeyEvent.KEYCODE_SHIFT_LEFT || keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT ||
                        keyCode == KeyEvent.KEYCODE_CTRL_LEFT || keyCode == KeyEvent.KEYCODE_CTRL_RIGHT ||
                        keyCode == KeyEvent.KEYCODE_ALT_LEFT || keyCode == KeyEvent.KEYCODE_ALT_RIGHT
                    ) {
                        return@setOnKeyListener true
                    }

                    val meta = PhysicalKeyBinding.getNormalizedMetaState(event)

                    val binding = PhysicalKeyBinding(keyCode, meta)
                    capturedBinding[0] = binding
                    keyLabelText.text = binding.getDisplayLabel()
                    return@setOnKeyListener true
                }
                false
            }

            dialog.show()
        }
    }

    /**
     * 表示設定サブ画面のフラグメントクラスです。
     *
     * ▽▼モードインジケータ表示、ツールチップの表示時間および表示位置の設定を管理します。
     */
    class DisplaySettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences_display, rootKey)
        }
    }

    /**
     * 画面キーボード設定サブ画面のフラグメントクラスです。
     *
     * ソフトウェアキーボードの種別（QWERTY、Tablet、ストローク等）、サイズ・寄せ方向、
     * テーマ、バイブレーション、候補表示形式（フローティング/キーボード内）などを管理します。
     */
    class KeyboardSettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences_screen_keyboard, rootKey)
        }
    }

    /**
     * 辞書・学習設定サブ画面のフラグメントクラスです。
     *
     * 変換学習の有効化、候補末尾での辞書登録の動作、ユーザー学習辞書ツールおよび外部 SKK 辞書ツールの呼び出しを管理します。
     */
    class DictionarySettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences_dictionary, rootKey)
        }
    }

    /**
     * Zenz AI 変換設定サブ画面のフラグメントクラスです。
     *
     * モデルファイルのパス、CPUスレッド数、コンテキストサイズ、生成・サンプリングパラメータを管理します。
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
                val raw = pref.text
                val value = if (raw.isNullOrBlank()) defaultValue else raw
                "$value （$description）"
            }
        }
    }

    /**
     * 現在の設定（SharedPreferences およびキーボードレイアウト）を JSON ファイルにバックアップします。
     *
     * @param uri 保存先ファイルの URI
     */
    private fun backupSettings(uri: Uri?) {
        if (uri == null) {
            return
        }
        try {
            contentResolver.openOutputStream(uri, "wt")?.use { os ->
                val prefs = PreferenceManager.getDefaultSharedPreferences(this)
                val allEntries = prefs.all
                val sortedMap = TreeMap<String, Any?>()

                for ((key, value) in allEntries) {
                    if (key.endsWith("_normal") || key.endsWith("_shift") || key.endsWith("_symbol") ||
                        key.endsWith("_primary") || key.endsWith("_secondary")
                    ) {
                        continue
                    }
                    sortedMap[key] = value
                }

                for (key in LayoutManager.getManagedKeys()) {
                    val layoutStr = LayoutManager.loadLayout(this, key, null)
                    if (layoutStr != null) {
                        sortedMap[key] = KeyConfig.layoutFromAnyString(layoutStr)
                    }
                }

                val sb = StringBuilder()
                sb.append("{\n")
                var count = 0
                val total = sortedMap.size
                for ((key, value) in sortedMap) {
                    sb.append("  \"").append(key).append("\": ")
                    when (value) {
                        is Array<*> -> {
                            @Suppress("UNCHECKED_CAST")
                            sb.append(KeyConfig.layoutToJsonString(value as Array<Array<KeyConfig>>))
                        }
                        is String -> sb.append(JSONObject.quote(value))
                        else -> sb.append(value)
                    }
                    if (++count < total) sb.append(",")
                    sb.append("\n")
                }
                sb.append("}")

                os.write(sb.toString().toByteArray(StandardCharsets.UTF_8))
                Toast.makeText(this, "バックアップを保存しました", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "バックアップの保存に失敗しました: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * 指定された JSON ファイルから設定およびキーボードレイアウトを復元します。
     *
     * @param uri 読み込み元ファイルの URI
     */
    private fun restoreSettings(uri: Uri?) {
        if (uri == null) {
            return
        }
        try {
            contentResolver.openInputStream(uri)?.use { inputStream ->
                BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8)).use { reader ->
                    val sb = StringBuilder()
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        sb.append(line)
                    }

                    val json = JSONObject(sb.toString())
                    val editor = PreferenceManager.getDefaultSharedPreferences(this).edit()

                    val keys = json.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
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
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "復元に失敗しました: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * assets/legal_info.html から法的情報を WebView でダイアログ表示します。
     */
    private fun showLegalInfoDialog() {
        val webView = WebView(this)
        webView.loadUrl("file:///android_asset/legal_info.html")

        AlertDialog.Builder(this)
            .setTitle("法的情報・ライセンス")
            .setView(webView)
            .setPositiveButton("閉じる", null)
            .show()
    }
}
