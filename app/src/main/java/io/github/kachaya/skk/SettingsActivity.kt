package io.github.kachaya.skk

import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.TreeMap

/**
 * 入力メソッドの動作設定やカスタマイズを行うための設定画面アクティビティです。
 *
 * Android Jetpack の Preference ライブラリを使用しており、入力ルール、表示設定、記号ボタンの定義などの
 * ユーザー設定を管理します。内部の [SettingsFragment] および各サブフラグメントが実際の UI 構築を担当します。
 */
class SettingsActivity : AppCompatActivity(),
    PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    internal val backupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
        ::backupSettings
    )

    internal val restoreLauncher = registerForActivityResult(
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
    internal fun showLegalInfoDialog() {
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
