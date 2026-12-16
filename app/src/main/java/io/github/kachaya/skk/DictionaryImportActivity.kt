package io.github.kachaya.skk

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.snackbar.Snackbar
import io.github.kachaya.skk.engine.Dictionary
import java.nio.charset.CharacterCodingException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 外部 SKK 辞書（SKK-JISYO.L 等）の Web ダウンロード、インポート、および削除（クリア）を管理するアクティビティです。
 */
class DictionaryImportActivity : AppCompatActivity() {

    private var dictionary: Dictionary? = null

    private val importResultLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
        ::onImportActivityResult
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dictionary_import)
        dictionary = Dictionary(this)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        findViewById<Button>(R.id.btn_download_skk)?.setOnClickListener { onClickDownloadSkkDictionary() }
        findViewById<Button>(R.id.btn_import_skk)?.setOnClickListener { onClickImportDictionary() }
        findViewById<Button>(R.id.btn_clear_imported)?.setOnClickListener { onClickClearImportedDictionary() }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onDestroy() {
        dictionary?.close()
        super.onDestroy()
    }

    /**
     * 定番 SKK 辞書の Web ダウンロードリンク一覧ダイアログを表示し、外部ブラウザを起動します。
     */
    private fun onClickDownloadSkkDictionary() {
        val entries = listOf(
            "SKK-JISYO.L (大型辞書 / 推奨)" to "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.L",
            "SKK-JISYO.M (中型辞書)" to "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.M",
            "SKK-JISYO.S (小型辞書)" to "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.S",
            "SKK-JISYO.jinmei (人名辞書)" to "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.jinmei",
            "SKK-JISYO.geo (地名辞書)" to "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.geo",
            "SKK-JISYO.propernoun (固有名詞辞書)" to "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.propernoun",
            "SKK-JISYO.station (駅名辞書)" to "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.station",
            "skk-dev 辞書リポジトリ (GitHub)" to "https://github.com/skk-dev/dict"
        )

        AlertDialog.Builder(this)
            .setTitle("定番SKK辞書のダウンロード (Web)")
            .setItems(entries.map { it.first }.toTypedArray()) { _, which ->
                val targetUrl = entries[which].second
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
                }.onSuccess {
                    showSnackbar("ダウンロード完了後、「ローカルファイルからインポート」を選択してください", Snackbar.LENGTH_LONG)
                }.onFailure {
                    showSnackbar("ブラウザの起動に失敗しました", Snackbar.LENGTH_SHORT)
                }
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    /**
     * インポート処理（ファイル選択ピッカー）を起動します。
     */
    private fun onClickImportDictionary() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("text/plain", "text/*", "application/octet-stream", "*/*")
            )
        }
        importResultLauncher.launch(intent)
    }

    private fun onImportActivityResult(result: ActivityResult) {
        if (result.resultCode == RESULT_OK) {
            result.data?.data?.let(::showEncodingSelectionDialog)
        }
    }

    private fun showEncodingSelectionDialog(uri: Uri) {
        val encodings = arrayOf("自動判定（推奨）", "EUC-JP (SKK本家辞書 SKK-JISYO.L 等)", "UTF-8")
        AlertDialog.Builder(this)
            .setTitle("文字コードの選択")
            .setSingleChoiceItems(encodings, 0, null)
            .setPositiveButton("インポート開始") { dialog, _ ->
                val selectedIndex = (dialog as AlertDialog).listView.checkedItemPosition
                startImportProcess(uri, selectedIndex)
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    /**
     * バックグラウンドスレッドで辞書ファイルのインポート処理を実行します。
     */
    private fun startImportProcess(uri: Uri, encodingMode: Int) {
        val progressText = TextView(this).apply {
            text = "辞書ファイルを準備中..."
            setPadding(0, 20, 0, 0)
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(60, 40, 60, 40)
            addView(
                ProgressBar(this@DictionaryImportActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                    isIndeterminate = true
                }
            )
            addView(progressText)
        }

        val cancelled = AtomicBoolean(false)

        val progressDialog = AlertDialog.Builder(this)
            .setTitle("SKK辞書のインポート")
            .setView(layout)
            .setCancelable(false)
            .setNegativeButton("キャンセル") { _, _ -> cancelled.set(true) }
            .create()
        progressDialog.show()

        val mainHandler = Handler(Looper.getMainLooper())
        val executor = Executors.newSingleThreadExecutor()

        executor.execute {
            var importedCount = 0
            var errorException: Exception? = null

            val listener = object : Dictionary.ImportProgressListener {
                override fun onProgress(count: Int, currentKey: String) {
                    mainHandler.post { progressText.text = "$count 件処理済み ($currentKey)" }
                }

                override fun isCancelled(): Boolean = cancelled.get()
            }

            try {
                val dict = dictionary
                if (dict != null) {
                    if (encodingMode == 0) {
                        try {
                            contentResolver.openInputStream(uri)?.use { stream ->
                                importedCount = dict.importSkkDictionary(stream, "UTF-8", listener)
                            }
                        } catch (_: CharacterCodingException) {
                            if (!cancelled.get()) {
                                mainHandler.post {
                                    progressText.text = "文字コードを EUC-JP に切り替えて再実行中..."
                                }
                                contentResolver.openInputStream(uri)?.use { stream ->
                                    importedCount = dict.importSkkDictionary(stream, "EUC-JP", listener)
                                }
                            }
                        }
                    } else {
                        val targetCharset = if (encodingMode == 1) "EUC-JP" else "UTF-8"
                        contentResolver.openInputStream(uri)?.use { stream ->
                            importedCount = dict.importSkkDictionary(stream, targetCharset, listener)
                        }
                    }
                }
            } catch (e: Exception) {
                errorException = e
            }

            val finalCount = importedCount
            val finalError = errorException

            mainHandler.post {
                if (progressDialog.isShowing) {
                    progressDialog.dismiss()
                }
                when {
                    cancelled.get() -> showSnackbar("インポートが中断されました", Snackbar.LENGTH_SHORT)
                    finalError != null -> {
                        AlertDialog.Builder(this@DictionaryImportActivity)
                            .setTitle("インポートエラー")
                            .setMessage("辞書の読み込み中にエラーが発生しました:\n${finalError.message}")
                            .setPositiveButton("OK", null)
                            .show()
                    }
                    else -> showSnackbar("$finalCount 件のエントリをインポートしました", Snackbar.LENGTH_LONG)
                }
            }

            executor.shutdown()
        }
    }

    private fun onClickClearImportedDictionary() {
        AlertDialog.Builder(this)
            .setTitle("インポート辞書のクリア")
            .setMessage("インポートした追加SKK辞書のすべての単語を削除しますか？\n（ユーザー学習辞書は保持されます）")
            .setPositiveButton("はい、削除します") { _, _ ->
                dictionary?.clearImportedDictionary()
                showSnackbar("インポート辞書をクリアしました", Snackbar.LENGTH_SHORT)
            }
            .setNegativeButton("いいえ", null)
            .show()
    }

    private fun showSnackbar(message: String, duration: Int) {
        Snackbar.make(findViewById(android.R.id.content), message, duration).show()
    }
}
