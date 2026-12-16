package io.github.kachaya.skk

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ListView
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.snackbar.Snackbar
import io.github.kachaya.skk.engine.Dictionary

/**
 * ユーザー辞書の内容を管理するための管理用アクティビティです。
 *
 * 学習済みエントリの一覧表示、個別の削除、外部ストレージへのエクスポート、
 * およびテキストファイルからのインポート機能を提供します。
 * Android の Storage Access Framework (SAF) を介して、セキュアなファイル操作を行います。
 */
class DictionaryTool : AppCompatActivity() {

    private var dictionary: Dictionary? = null

    private val exportResultLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
        ::onExportActivityResult
    )

    private lateinit var adapter: ArrayAdapter<String>
    private var optionsMenu: Menu? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dictionary_tool)
        dictionary = Dictionary(this)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val listView = findViewById<ListView>(R.id.list_view)
        listView.emptyView = findViewById(R.id.empty_text)

        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf())
        listView.adapter = adapter

        refreshList()

        listView.setOnItemClickListener { parent, _, position, _ ->
            showCandidateSelectionDialog(parent.getItemAtPosition(position) as String)
        }
    }

    override fun onDestroy() {
        dictionary?.close()
        super.onDestroy()
    }

    private fun refreshList() {
        adapter.clear()
        adapter.addAll(exportDictionary())
        adapter.notifyDataSetChanged()
        invalidateOptionsMenu()
    }

    private fun showCandidateSelectionDialog(entryText: String) {
        val parts = entryText.split(" ", limit = 2)
        if (parts.size < 2) return

        val (key, value) = parts
        val candidates = parseCandidates(value)
        val displayItems = (candidates.map { it.displayText } + "エントリ全体を削除").toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("「$key」の削除項目を選択")
            .setItems(displayItems) { _, which ->
                val view: View = findViewById(R.id.list_view)
                if (which == candidates.size) {
                    AlertDialog.Builder(this)
                        .setTitle("エントリの一括削除")
                        .setMessage("「$key」のすべての候補を削除しますか？")
                        .setPositiveButton("はい") { _, _ ->
                            dictionary?.deleteEntry(key)
                            Snackbar.make(view, "エントリ「$key」を削除しました", Snackbar.LENGTH_SHORT).show()
                            refreshList()
                        }
                        .setNegativeButton("いいえ", null)
                        .show()
                } else {
                    val target = candidates[which]
                    dictionary?.removeEntry(key, target.rawValue, target.okurigana)
                    Snackbar.make(view, "「${target.displayText}」を削除しました", Snackbar.LENGTH_SHORT).show()
                    refreshList()
                }
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun parseCandidates(value: String): List<CandidateItem> {
        if (!value.startsWith("/") || value.length < 2) return emptyList()

        val content = value.removePrefix("/").removeSuffix("/")
        val blocks = content.split("[")

        return buildList {
            // 第1ブロックは送りなし候補群
            blocks[0].split("/").filter { it.isNotEmpty() }.forEach { s ->
                add(CandidateItem(displayText = s, rawValue = s, okurigana = null))
            }

            // 第2ブロック以降は送りあり候補群
            blocks.drop(1).forEach { rawBlock ->
                val parts = rawBlock.replace("]", "").split("/")
                if (parts.size >= 2) {
                    val okr = parts[0]
                    parts.drop(1).filter { it.isNotEmpty() }.forEach { cand ->
                        add(CandidateItem("$cand（送り：$okr）", cand, okr))
                    }
                }
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        optionsMenu = menu
        menuInflater.inflate(R.menu.dictionary_tool_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        optionsMenu?.let { menuRef ->
            val hasItems = adapter.count > 0
            menuRef.findItem(R.id.menu_export_user)?.isEnabled = hasItems
            menuRef.findItem(R.id.menu_clear_user)?.isEnabled = hasItems
        }
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            finish()
            true
        }
        R.id.menu_export_user -> {
            onClickExportDictionary()
            true
        }
        R.id.menu_clear_user -> {
            onClickClearUserDictionary()
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    val defaultFileName: String
        get() = "${dictionary?.userDictionaryName}.txt"

    fun exportDictionary(): List<String> = dictionary?.exportUserDictionary().orEmpty()

    private fun onClickExportDictionary() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, defaultFileName)
        }
        exportResultLauncher.launch(intent)
    }

    private fun onExportActivityResult(result: ActivityResult) {
        if (result.resultCode != RESULT_OK) return
        val uri = result.data?.data ?: return
        runCatching {
            contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { writer ->
                exportDictionary().forEach { entry ->
                    writer.write("$entry\n")
                }
                writer.flush()
            }
        }
    }

    private fun onClickClearUserDictionary() {
        AlertDialog.Builder(this)
            .setTitle("学習辞書のクリア")
            .setMessage("ユーザー学習辞書のすべての単語を削除しますか？\n（インポートした追加辞書は保持されます）")
            .setPositiveButton("はい、削除します") { _, _ ->
                dictionary?.clearUserDictionary()
                Snackbar.make(findViewById(R.id.list_view), "学習辞書をクリアしました", Snackbar.LENGTH_SHORT).show()
                refreshList()
            }
            .setNegativeButton("いいえ", null)
            .show()
    }

    private data class CandidateItem(
        val displayText: String,
        val rawValue: String,
        val okurigana: String?
    )
}
