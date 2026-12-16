package io.github.kachaya.skk

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ListView
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.snackbar.Snackbar
import io.github.kachaya.skk.engine.Dictionary
import java.io.BufferedWriter
import java.io.OutputStreamWriter

/**
 * ユーザー辞書の内容を管理するための管理用アクティビティです。
 *
 * 学習済みエントリの一覧表示、個別の削除、外部ストレージへのエクスポート、
 * およびテキストファイルからのインポート機能を提供します。
 * Android の Storage Access Framework (SAF) を介して、セキュアなファイル操作を行います。
 */
class DictionaryTool : AppCompatActivity() {

    /** 辞書マネージャ。BTree データベースへの実操作を委譲します。 */
    private var mDictionary: Dictionary? = null

    /** 辞書エクスポート用の保存先指定を処理する結果ランチャー。 */
    private val mExportResultLauncher: ActivityResultLauncher<Intent> = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
        this::onExportActivityResult
    )

    /** ListView に辞書エントリ（文字列）を表示するためのアダプター。 */
    private lateinit var mAdapter: ArrayAdapter<String>

    /** アクティビティのオプションメニューへの参照。リストの空き状況に応じた動的制御に使用します。 */
    private var mOptionsMenu: Menu? = null

    /**
     * アクティビティ生成時のライフサイクルメソッドです。
     * UI コンポーネントの初期化、辞書データの読み込み、および削除用ダイアログの設定を行います。
     *
     * @param savedInstanceState 保存された状態
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dictionary_tool)
        mDictionary = Dictionary(this)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val listView = findViewById<ListView>(R.id.list_view)
        listView.emptyView = findViewById(R.id.empty_text)

        val dataList = ArrayList<String>()

        mAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, dataList)
        listView.adapter = mAdapter

        // 初回起動時のデータ同期
        refreshList()

        // 項目タップによる候補個別削除フローの設定
        listView.setOnItemClickListener { parent, _, position, _ ->
            val item = parent.getItemAtPosition(position) as String
            showCandidateSelectionDialog(item)
        }
    }

    override fun onDestroy() {
        mDictionary?.close()
        super.onDestroy()
    }

    /**
     * リスト表示を最新の状態に更新します。
     */
    private fun refreshList() {
        mAdapter.clear()
        mAdapter.addAll(exportDictionary())
        mAdapter.notifyDataSetChanged()
        invalidateOptionsMenu()
    }

    /**
     * 指定されたエントリ（見出し語 候補データ）を解析し、候補を個別に削除するためのダイアログを表示します。
     *
     * @param entryText 解析対象の辞書行文字列
     */
    private fun showCandidateSelectionDialog(entryText: String) {
        val parts = entryText.split(" ", limit = 2)
        if (parts.size < 2) return

        val key = parts[0]
        val value = parts[1] // 例: "/候補1/候補2/[送り/候補3/]/ "

        // 候補のパース
        val candidates = parseCandidates(value)
        val displayItems = Array(candidates.size + 1) { index ->
            if (index < candidates.size) candidates[index].displayText else "エントリ全体を削除"
        }

        AlertDialog.Builder(this)
            .setTitle("「$key」の削除項目を選択")
            .setItems(displayItems) { _, which ->
                val view: View = findViewById(R.id.list_view)
                if (which == candidates.size) {
                    // エントリ全体の削除
                    AlertDialog.Builder(this)
                        .setTitle("エントリの一括削除")
                        .setMessage("「$key」のすべての候補を削除しますか？")
                        .setPositiveButton("はい") { _, _ ->
                            mDictionary?.deleteEntry(key)
                            Snackbar.make(view, "エントリ「$key」を削除しました", Snackbar.LENGTH_SHORT).show()
                            refreshList()
                        }
                        .setNegativeButton("いいえ", null)
                        .show()
                } else {
                    // 特定の候補の削除
                    val target = candidates[which]
                    mDictionary?.removeEntry(key, target.rawValue, target.okurigana)
                    Snackbar.make(view, "「${target.displayText}」を削除しました", Snackbar.LENGTH_SHORT).show()
                    refreshList()
                }
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    /**
     * SKK 辞書形式の値をパースして候補リストを生成します。
     *
     * @param value パース対象の値文字列
     * @return 構造化された候補アイテムのリスト
     */
    private fun parseCandidates(value: String): List<CandidateItem> {
        val items = ArrayList<CandidateItem>()
        if (!value.startsWith("/") || value.length < 2) return items

        var content = value.substring(1)
        if (content.endsWith("/")) {
            content = content.substring(0, content.length - 1)
        }

        // 送りありブロックを分離
        val blocks = content.split("[")

        // 第1ブロックは送りなし候補群
        val normalCands = blocks[0].split("/")
        for (s in normalCands) {
            if (s.isNotEmpty()) {
                items.add(CandidateItem(s, s, null))
            }
        }

        // 第2ブロック以降は送りあり候補群
        for (i in 1 until blocks.size) {
            val block = blocks[i].replace("]", "")
            val parts = block.split("/")
            if (parts.size >= 2) {
                val okr = parts[0]
                for (j in 1 until parts.size) {
                    if (parts[j].isNotEmpty()) {
                        items.add(CandidateItem("${parts[j]}（送り：$okr）", parts[j], okr))
                    }
                }
            }
        }
        return items
    }

    /**
     * メニューリソースをインフレートし、ActionBar へ配置します。
     *
     * @param menu メニューインスタンス
     * @return 常に true
     */
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        mOptionsMenu = menu
        menuInflater.inflate(R.menu.dictionary_tool_menu, menu)
        return true
    }

    /**
     * メニューの表示直前に状態を更新します。
     * リストが空の場合は、エクスポートや全件削除を選択できないように無効化します。
     *
     * @param menu メニューインスタンス
     * @return 常に true
     */
    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        mOptionsMenu?.let { optionsMenu ->
            val hasItems = mAdapter.count > 0

            optionsMenu.findItem(R.id.menu_export_user)?.isEnabled = hasItems
            optionsMenu.findItem(R.id.menu_clear_user)?.isEnabled = hasItems
        }
        return super.onPrepareOptionsMenu(menu)
    }

    /**
     * オプションメニューの選択イベントを処理します。
     *
     * @param item 選択された項目
     * @return 処理を消費した場合は true
     */
    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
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
    }

    /**
     * 外部ファイル用の推奨ファイル名を取得します。
     *
     * @return デフォルトファイル名
     */
    fun getDefaultFileName(): String {
        return "${mDictionary?.getUserDictionaryName()}.txt"
    }

    /**
     * 現在のユーザー辞書の内容を文字列リストとして取得します。
     *
     * @return 辞書データ全件のリスト
     */
    fun exportDictionary(): List<String> {
        return mDictionary?.exportUserDictionary() ?: emptyList()
    }

    /**
     * エクスポート処理（保存先ファイル作成ピッカー）を起動します。
     */
    private fun onClickExportDictionary() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, getDefaultFileName())
        }
        mExportResultLauncher.launch(intent)
    }

    /**
     * エクスポートピッカーの結果を受け取り、辞書データを指定された URI へ書き出します。
     *
     * @param result ピッカーの戻り値
     */
    private fun onExportActivityResult(result: ActivityResult) {
        if (result.resultCode == RESULT_OK) {
            val uri = result.data?.data ?: return
            try {
                contentResolver.openOutputStream(uri, "wt")?.use { outputStream ->
                    BufferedWriter(OutputStreamWriter(outputStream)).use { writer ->
                        for (entry in exportDictionary()) {
                            writer.write("$entry\n")
                        }
                        writer.flush()
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * ユーザー学習辞書の全件削除（初期化）を実行します。
     * 実行前にユーザーへ警告ダイアログを表示します。
     */
    private fun onClickClearUserDictionary() {
        AlertDialog.Builder(this)
            .setTitle("学習辞書のクリア")
            .setMessage("ユーザー学習辞書のすべての単語を削除しますか？\n（インポートした追加辞書は保持されます）")
            .setPositiveButton("はい、削除します") { _, _ ->
                mDictionary?.clearUserDictionary()
                Snackbar.make(findViewById(R.id.list_view), "学習辞書をクリアしました", Snackbar.LENGTH_SHORT).show()
                refreshList()
            }
            .setNegativeButton("いいえ", null)
            .show()
    }

    /**
     * 内部用の候補データ保持クラスです。
     */
    private data class CandidateItem(
        /** 表示用文字列（送り仮名情報などを含む）。 */
        val displayText: String,
        /** 辞書に保存されている生データ。 */
        val rawValue: String,
        /** 関連付けられている送り仮名（存在しない場合は null）。 */
        val okurigana: String?
    )
}
