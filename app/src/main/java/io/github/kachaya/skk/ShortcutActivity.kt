package io.github.kachaya.skk

import android.os.Bundle
import android.view.KeyEvent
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
import io.github.kachaya.skk.engine.KeyShortcutManager
import io.github.kachaya.skk.engine.ShortcutAction

/**
 * キーショートカットの設定・カスタマイズを行うアクティビティです。
 */
class ShortcutActivity : AppCompatActivity() {

    private lateinit var mListView: ListView
    private var mAdapter: ShortcutAdapter? = null
    private var mMappings: MutableMap<Int, ShortcutAction> = mutableMapOf()

    /**
     * リストビューに表示するショートカット設定の 1 項目を表すデータクラスです。
     */
    private data class ShortcutItem(
        /** キーコード。 */
        val keyCode: Int,
        /** 表示用タイトル（例: "Ctrl + A"）。 */
        val title: String,
        /** OSシステム予約キーかどうか。 */
        val isReserved: Boolean,
        /** SKK標準予約キーかどうか。 */
        val isSkkStandard: Boolean,
        /** 設定中の機能または予約機能の説明ラベル。 */
        val summary: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_shortcut)

        supportActionBar?.apply {
            title = "ショートカットキーの設定"
            setDisplayHomeAsUpEnabled(true)
        }

        mListView = findViewById(R.id.list_view)

        loadData()

        mListView.setOnItemClickListener { _, _, position, _ ->
            val item = mAdapter?.getItem(position) ?: return@setOnItemClickListener
            when {
                item.isReserved -> {
                    Toast.makeText(this, "${item.title} はシステム予約のため変更できません", Toast.LENGTH_SHORT).show()
                }
                item.isSkkStandard -> {
                    Toast.makeText(this, "${item.title} はSKK標準機能のため変更できません", Toast.LENGTH_SHORT).show()
                }
                else -> {
                    showActionChoiceDialog(item)
                }
            }
        }
    }

    /**
     * SharedPreferences から設定を読み込み、リスト表示用のデータを構築します。
     */
    private fun loadData() {
        mMappings = KeyShortcutManager.loadMappings(this).toMutableMap()
        val items = ArrayList<ShortcutItem>()

        // 特殊キー: Ctrl + Space, Ctrl + Enter, Ctrl + Tab, Ctrl + Backspace
        val specialKeys = intArrayOf(
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_DEL
        )
        val specialTitles = arrayOf(
            "Ctrl + Space",
            "Ctrl + Enter",
            "Ctrl + Tab",
            "Ctrl + Backspace"
        )

        for (i in specialKeys.indices) {
            val key = specialKeys[i]
            val isReserved = KeyShortcutManager.isSystemReserved(key)
            val isSkkStandard = KeyShortcutManager.isSkkStandardReserved(key)
            val summary = when {
                isReserved -> KeyShortcutManager.getReservedLabel(key)
                isSkkStandard -> KeyShortcutManager.getSkkStandardLabel(key)
                else -> (mMappings[key] ?: ShortcutAction.NONE).label
            }
            items.add(ShortcutItem(key, specialTitles[i], isReserved, isSkkStandard, summary))
        }

        // Shift 特殊キー: Shift + Space, Shift + Enter, Shift + Tab, Shift + Backspace
        val shiftSpecialKeys = intArrayOf(
            KeyEvent.KEYCODE_SPACE or KeyShortcutManager.SHIFT_MASK,
            KeyEvent.KEYCODE_ENTER or KeyShortcutManager.SHIFT_MASK,
            KeyEvent.KEYCODE_TAB or KeyShortcutManager.SHIFT_MASK,
            KeyEvent.KEYCODE_DEL or KeyShortcutManager.SHIFT_MASK
        )
        val shiftSpecialTitles = arrayOf(
            "Shift + Space",
            "Shift + Enter",
            "Shift + Tab",
            "Shift + Backspace"
        )

        for (i in shiftSpecialKeys.indices) {
            val key = shiftSpecialKeys[i]
            val action = mMappings[key] ?: ShortcutAction.NONE
            items.add(ShortcutItem(key, shiftSpecialTitles[i], false, false, action.label))
        }

        for (keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
            val letter = ('A'.code + keyCode - KeyEvent.KEYCODE_A).toChar()
            val title = "Ctrl + $letter"
            val isReserved = KeyShortcutManager.isSystemReserved(keyCode)
            val isSkkStandard = KeyShortcutManager.isSkkStandardReserved(keyCode)
            val summary = when {
                isReserved -> KeyShortcutManager.getReservedLabel(keyCode)
                isSkkStandard -> KeyShortcutManager.getSkkStandardLabel(keyCode)
                else -> (mMappings[keyCode] ?: ShortcutAction.NONE).label
            }
            items.add(ShortcutItem(keyCode, title, isReserved, isSkkStandard, summary))
        }

        mAdapter = ShortcutAdapter(items)
        mListView.adapter = mAdapter
    }

    /**
     * ショートカットキーへの割り当てアクションを選択するダイアログを表示します。
     *
     * @param item 変更対象の ShortcutItem
     */
    private fun showActionChoiceDialog(item: ShortcutItem) {
        val labels = Array(CUSTOMIZABLE_ACTIONS.size) { CUSTOMIZABLE_ACTIONS[it].label }
        var currentIndex = 0
        val currentAction = mMappings[item.keyCode] ?: ShortcutAction.NONE

        for (i in CUSTOMIZABLE_ACTIONS.indices) {
            if (CUSTOMIZABLE_ACTIONS[i] == currentAction) {
                currentIndex = i
            }
        }

        AlertDialog.Builder(this)
            .setTitle("${item.title} の機能設定")
            .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                val selectedAction = CUSTOMIZABLE_ACTIONS[which]
                mMappings[item.keyCode] = selectedAction
                KeyShortcutManager.saveMappings(this, mMappings)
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

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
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
    }

    /**
     * ショートカットキー項目を ListView に表示するためのカスタムアダプターです。
     */
    private inner class ShortcutAdapter(items: List<ShortcutItem>) :
        ArrayAdapter<ShortcutItem>(this@ShortcutActivity, R.layout.item_shortcut, items) {

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.item_shortcut, parent, false)

            val item = getItem(position)
            val titleView = view.findViewById<TextView>(R.id.key_title)
            val summaryView = view.findViewById<TextView>(R.id.action_summary)

            if (item != null) {
                titleView.text = item.title
                summaryView.text = item.summary

                val alpha = if (item.isReserved || item.isSkkStandard) 0.5f else 1.0f
                titleView.alpha = alpha
                summaryView.alpha = alpha
            }

            return view
        }
    }

    companion object {
        /** カスタマイズ可能なアクションのリスト。 */
        private val CUSTOMIZABLE_ACTIONS = ShortcutAction.entries.toTypedArray()
    }
}
