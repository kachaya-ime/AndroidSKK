package io.github.kachaya.skk

import android.app.Activity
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
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.snackbar.Snackbar
import io.github.kachaya.skk.engine.Dictionary
import java.nio.charset.CharacterCodingException
import java.util.concurrent.Executors

/**
 * 外部 SKK 辞書（SKK-JISYO.L 等）の Web ダウンロード、インポート、および削除（クリア）を管理するアクティビティです。
 */
class DictionaryImportActivity : AppCompatActivity() {

    private var mDictionary: Dictionary? = null

    private val mImportResultLauncher: ActivityResultLauncher<Intent> = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
        this::onImportActivityResult
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dictionary_import)
        mDictionary = Dictionary(this)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val btnDownload = findViewById<Button>(R.id.btn_download_skk)
        val btnImport = findViewById<Button>(R.id.btn_import_skk)
        val btnClear = findViewById<Button>(R.id.btn_clear_imported)

        btnDownload?.setOnClickListener { onClickDownloadSkkDictionary() }
        btnImport?.setOnClickListener { onClickImportDictionary() }
        btnClear?.setOnClickListener { onClickClearImportedDictionary() }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onDestroy() {
        mDictionary?.close()
        super.onDestroy()
    }

    /**
     * 定番 SKK 辞書の Web ダウンロードリンク一覧ダイアログを表示し、外部ブラウザを起動します。
     */
    private fun onClickDownloadSkkDictionary() {
        val titles = arrayOf(
            "SKK-JISYO.L (大型辞書 / 推奨)",
            "SKK-JISYO.M (中型辞書)",
            "SKK-JISYO.S (小型辞書)",
            "SKK-JISYO.jinmei (人名辞書)",
            "SKK-JISYO.geo (地名辞書)",
            "SKK-JISYO.propernoun (固有名詞辞書)",
            "SKK-JISYO.station (駅名辞書)",
            "skk-dev 辞書リポジトリ (GitHub)"
        )

        val urls = arrayOf(
            "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.L",
            "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.M",
            "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.S",
            "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.jinmei",
            "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.geo",
            "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.propernoun",
            "https://raw.githubusercontent.com/skk-dev/dict/master/SKK-JISYO.station",
            "https://github.com/skk-dev/dict"
        )

        AlertDialog.Builder(this)
            .setTitle("定番SKK辞書のダウンロード (Web)")
            .setItems(titles) { _, which ->
                val targetUrl = urls[which]
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))
                    startActivity(intent)
                    Snackbar.make(
                        findViewById(android.R.id.content),
                        "ダウンロード完了後、「ローカルファイルからインポート」を選択してください",
                        Snackbar.LENGTH_LONG
                    ).show()
                } catch (_: Exception) {
                    Snackbar.make(
                        findViewById(android.R.id.content),
                        "ブラウザの起動に失敗しました",
                        Snackbar.LENGTH_SHORT
                    ).show()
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
        mImportResultLauncher.launch(intent)
    }

    /**
     * ファイル選択ピッカーの結果を処理します。
     *
     * @param result アクティビティ実行結果
     */
    private fun onImportActivityResult(result: ActivityResult) {
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data
            if (uri != null) {
                showEncodingSelectionDialog(uri)
            }
        }
    }

    /**
     * インポート対象ファイルの文字コード選択ダイアログを表示します。
     *
     * @param uri 選択されたファイルの URI
     */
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
     *
     * @param uri          インポート対象ファイルの URI
     * @param encodingMode 文字コードモード（0: 自動判定, 1: EUC-JP, 2: UTF-8）
     */
    private fun startImportProcess(uri: Uri, encodingMode: Int) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(60, 40, 60, 40)
        }

        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
        }
        layout.addView(progressBar)

        val progressText = TextView(this).apply {
            text = "辞書ファイルを準備中..."
            setPadding(0, 20, 0, 0)
        }
        layout.addView(progressText)

        val cancelled = booleanArrayOf(false)

        val progressDialog = AlertDialog.Builder(this)
            .setTitle("SKK辞書のインポート")
            .setView(layout)
            .setCancelable(false)
            .setNegativeButton("キャンセル") { _, _ -> cancelled[0] = true }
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

                override fun isCancelled(): Boolean = cancelled[0]
            }

            try {
                val dictionary = mDictionary
                if (dictionary != null) {
                    if (encodingMode == 0) {
                        try {
                            contentResolver.openInputStream(uri)?.use { inputStream ->
                                importedCount = dictionary.importSkkDictionary(inputStream, "UTF-8", listener)
                            }
                        } catch (_: CharacterCodingException) {
                            if (!cancelled[0]) {
                                mainHandler.post {
                                    progressText.text = "文字コードを EUC-JP に切り替えて再実行中..."
                                }
                                contentResolver.openInputStream(uri)?.use { inputStream2 ->
                                    importedCount = dictionary.importSkkDictionary(inputStream2, "EUC-JP", listener)
                                }
                            }
                        }
                    } else {
                        val targetCharset = if (encodingMode == 1) "EUC-JP" else "UTF-8"
                        contentResolver.openInputStream(uri)?.use { inputStream ->
                            importedCount = dictionary.importSkkDictionary(inputStream, targetCharset, listener)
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
                    cancelled[0] -> {
                        Snackbar.make(findViewById(android.R.id.content), "インポートが中断されました", Snackbar.LENGTH_SHORT).show()
                    }
                    finalError != null -> {
                        AlertDialog.Builder(this@DictionaryImportActivity)
                            .setTitle("インポートエラー")
                            .setMessage("辞書の読み込み中にエラーが発生しました:\n${finalError.message}")
                            .setPositiveButton("OK", null)
                            .show()
                    }
                    else -> {
                        Snackbar.make(
                            findViewById(android.R.id.content),
                            "$finalCount 件のエントリをインポートしました",
                            Snackbar.LENGTH_LONG
                        ).show()
                    }
                }
            }

            executor.shutdown()
        }
    }

    /**
     * インポート済み追加辞書の全件消去（クリア）ダイアログを表示・実行します。
     */
    private fun onClickClearImportedDictionary() {
        AlertDialog.Builder(this)
            .setTitle("インポート辞書のクリア")
            .setMessage("インポートした追加SKK辞書のすべての単語を削除しますか？\n（ユーザー学習辞書は保持されます）")
            .setPositiveButton("はい、削除します") { _, _ ->
                mDictionary?.clearImportedDictionary()
                Snackbar.make(findViewById(android.R.id.content), "インポート辞書をクリアしました", Snackbar.LENGTH_SHORT).show()
            }
            .setNegativeButton("いいえ", null)
            .show()
    }
}
