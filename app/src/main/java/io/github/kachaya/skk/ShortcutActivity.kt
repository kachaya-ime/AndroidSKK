package io.github.kachaya.skk

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import io.github.kachaya.keyboard.ShortcutAction

/**
 * キーショートカットの設定・カスタマイズを行うアクティビティです。
 */
class ShortcutActivity : AppCompatActivity() {

    private lateinit var listView: ListView
    private var adapter: ShortcutAdapter? = null
    private var mappings: MutableMap<Int, ShortcutAction> = mutableMapOf()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_shortcut)

        supportActionBar?.apply {
            title = "ショートカットキーの設定"
            setDisplayHomeAsUpEnabled(true)
        }

        listView = findViewById(R.id.list_view)
        loadData()

        listView.setOnItemClickListener { _, _, position, _ ->
            val item = adapter?.getItem(position) ?: return@setOnItemClickListener
            when {
                item.isReserved -> {
                    Toast.makeText(this, "${item.title} はシステム予約のため変更できません", Toast.LENGTH_SHORT).show()
                }

                item.isSkkStandard -> {
                    Toast.makeText(this, "${item.title} は標準予約機能のため変更できません", Toast.LENGTH_SHORT).show()
                }

                else -> showActionChoiceDialog(item)
            }
        }
    }

    /**
     * SharedPreferences から設定を読み込み、リスト表示用のデータを構築します。
     */
    private fun loadData() {
        mappings = KeyShortcutManager.loadMappings(this).toMutableMap()

        val items = buildList {
            // 特殊キー: Ctrl + Space, Ctrl + Enter, Ctrl + Tab, Ctrl + Backspace
            listOf(
                KeyEvent.KEYCODE_SPACE to "Ctrl + Space",
                KeyEvent.KEYCODE_ENTER to "Ctrl + Enter",
                KeyEvent.KEYCODE_TAB to "Ctrl + Tab",
                KeyEvent.KEYCODE_DEL to "Ctrl + Backspace"
            ).forEach { (key, title) ->
                add(createCtrlItem(key, title))
            }

            // Shift 特殊キー: Shift + Space, Shift + Enter, Shift + Tab, Shift + Backspace
            listOf(
                (KeyEvent.KEYCODE_SPACE or KeyShortcutManager.SHIFT_MASK) to "Shift + Space",
                (KeyEvent.KEYCODE_ENTER or KeyShortcutManager.SHIFT_MASK) to "Shift + Enter",
                (KeyEvent.KEYCODE_TAB or KeyShortcutManager.SHIFT_MASK) to "Shift + Tab",
                (KeyEvent.KEYCODE_DEL or KeyShortcutManager.SHIFT_MASK) to "Shift + Backspace"
            ).forEach { (key, title) ->
                val action = mappings[key] ?: ShortcutAction.NONE
                add(ShortcutItem(key, title, isReserved = false, isSkkStandard = false, summary = action.label))
            }

            for (keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
                val letter = ('A'.code + keyCode - KeyEvent.KEYCODE_A).toChar()
                add(createCtrlItem(keyCode, "Ctrl + $letter"))
            }
        }

        adapter = ShortcutAdapter(this, items)
        listView.adapter = adapter
    }

    private fun createCtrlItem(keyCode: Int, title: String): ShortcutItem {
        val isReserved = KeyShortcutManager.isSystemReserved(keyCode)
        val isSkkStandard = KeyShortcutManager.isSkkStandardReserved(keyCode)
        val summary = when {
            isReserved -> KeyShortcutManager.getReservedLabel(keyCode)
            isSkkStandard -> KeyShortcutManager.getSkkStandardLabel(keyCode)
            else -> (mappings[keyCode] ?: ShortcutAction.NONE).label
        }
        return ShortcutItem(keyCode, title, isReserved, isSkkStandard, summary)
    }

    /**
     * ショートカットキーへの割り当てアクションを選択するダイアログを表示します。
     */
    private fun showActionChoiceDialog(item: ShortcutItem) {
        val actions = ShortcutAction.entries
        val labels = actions.map { it.label }.toTypedArray()
        val currentAction = mappings[item.keyCode] ?: ShortcutAction.NONE
        val currentIndex = actions.indexOf(currentAction).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("${item.title} の機能設定")
            .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                mappings[item.keyCode] = actions[which]
                KeyShortcutManager.saveMappings(this, mappings)
                loadData()
                dialog.dismiss()
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.shortcut_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            finish()
            true
        }

        R.id.menu_reset_defaults -> {
            AlertDialog.Builder(this)
                .setTitle("初期値に戻す")
                .setMessage("すべてのキーショートカットの設定を初期状態に戻しますか？")
                .setPositiveButton("リセット") { _, _ ->
                    KeyShortcutManager.resetToDefaults(this)
                    loadData()
                    Toast.makeText(this, "設定を初期状態に戻しました", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("キャンセル", null)
                .show()
            true
        }

        else -> super.onOptionsItemSelected(item)
    }

    /**
     * リストビューに表示するショートカット設定の 1 項目を表すデータクラスです。
     */
    private data class ShortcutItem(
        val keyCode: Int,
        val title: String,
        val isReserved: Boolean,
        val isSkkStandard: Boolean,
        val summary: String
    )

    /**
     * ショートカットキー項目を ListView に表示するためのカスタムアダプターです。
     */
    private class ShortcutAdapter(
        context: Context,
        items: List<ShortcutItem>
    ) : ArrayAdapter<ShortcutItem>(context, R.layout.item_shortcut, items) {

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: LayoutInflater.from(context).inflate(R.layout.item_shortcut, parent, false)
            val titleView = view.findViewById<TextView>(R.id.key_title)
            val summaryView = view.findViewById<TextView>(R.id.action_summary)

            getItem(position)?.let { item ->
                titleView.text = item.title
                summaryView.text = item.summary

                val alpha = if (item.isReserved || item.isSkkStandard) 0.5f else 1.0f
                titleView.alpha = alpha
                summaryView.alpha = alpha
            }
            return view
        }
    }
}
