package io.github.kachaya.skk.engine

import android.content.Context
import android.util.Log
import io.github.kachaya.skk.BuildConfig
import jdbm.RecordManager
import jdbm.RecordManagerFactory
import jdbm.btree.BTree
import jdbm.helper.StringComparator
import jdbm.helper.Tuple
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.regex.Pattern

/**
 * SKK の辞書データを管理・検索するクラスです。
 *
 * アセット（raw リソース）から展開される読み取り専用の「システム辞書」と、
 * ユーザーの登録・学習内容を保持する書き込み可能な「ユーザー辞書」の 2 つを管理します。
 * 内部ストレージ上の JDBM データベースを使用して BTree インデックスを構築し、高速な検索を実現しています。
 */
class Dictionary(context: Context) {

    /** アプリの内部ファイルディレクトリの絶対パス。 */
    private val mFilesDirPath: String = context.filesDir.absolutePath

    /** システム辞書（読み取り専用）の BTree インスタンス。 */
    private var mBTreeMainDict: BTree? = null

    /** インポート辞書の永続化を管理するレコードマネージャ。 */
    private var mRecManImportedDict: RecordManager? = null

    /** インポート辞書（読み書き可能）の BTree インスタンス。 */
    private var mBTreeImportedDict: BTree? = null

    /** ユーザー辞書の永続化を管理するレコードマネージャ。 */
    private var mRecManUserDict: RecordManager? = null

    /** ユーザー辞書（読み書き可能）の BTree インスタンス。 */
    private var mBTreeUserDict: BTree? = null

    /** ロールバック（Undo）機能のための前回操作キー。 */
    private var mOldKey: String? = null

    /** ロールバック（Undo）機能のための前回操作時の値。 */
    private var mOldValue: String? = null

    /**
     * デバッグビルド時のみログを出力する内部ユーティリティです。
     *
     * @param msg ログメッセージ
     */
    private fun logI(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.i(javaClass.simpleName, msg)
        }
    }

    init {
        // システム辞書のロード
        try {
            copySystemDict(context)
            val recMan = RecordManagerFactory.createRecordManager("$mFilesDirPath/$MAIN_DICT")
            mBTreeMainDict = BTree.load(recMan, recMan.getNamedObject(BTREE_NAME))
        } catch (e: IOException) {
            Log.e("Dictionary", "MainDictionary: ${e.message}")
            mBTreeMainDict = null
        }
        // インポート辞書のロード（存在しない場合は新規作成）
        try {
            val recMan = RecordManagerFactory.createRecordManager("$mFilesDirPath/$IMPORTED_DICT")
            mRecManImportedDict = recMan
            val recId = recMan.getNamedObject(BTREE_NAME)
            if (recId == 0L) {
                val bTree = BTree.createInstance(recMan, StringComparator())
                mBTreeImportedDict = bTree
                recMan.setNamedObject(BTREE_NAME, bTree.recid)
                recMan.commit()
            } else {
                mBTreeImportedDict = BTree.load(recMan, recId)
            }
        } catch (e: IOException) {
            Log.e("Dictionary", "ImportedDictionary: ${e.message}")
            mRecManImportedDict = null
            mBTreeImportedDict = null
        }
        // ユーザー辞書のロード（存在しない場合は新規作成）
        try {
            val recMan = RecordManagerFactory.createRecordManager("$mFilesDirPath/$USER_DICT")
            mRecManUserDict = recMan
            val recId = recMan.getNamedObject(BTREE_NAME)
            if (recId == 0L) {
                val bTree = BTree.createInstance(recMan, StringComparator())
                mBTreeUserDict = bTree
                recMan.setNamedObject(BTREE_NAME, bTree.recid)
                recMan.commit()
            } else {
                mBTreeUserDict = BTree.load(recMan, recId)
            }
        } catch (e: IOException) {
            Log.e("Dictionary", "UserDictionary: ${e.message}")
            mRecManUserDict = null
            mBTreeUserDict = null
        }
    }

    /**
     * アセットから、システム辞書の DB ファイルを内部ストレージへ展開します。
     * ファイルサイズが一致する場合はコピーをスキップします。
     *
     * @param context コンテキスト
     * @throws IOException ファイルアクセスエラー時にスローされます
     */
    @Throws(IOException::class)
    private fun copySystemDict(context: Context) {
        val dbFileName = "$mFilesDirPath/$MAIN_DICT.db"
        val dbFile = File(dbFileName)

        try {
            context.assets.openFd("$MAIN_DICT.db").use { afd ->
                if (afd.length == dbFile.length()) {
                    return
                }
            }
        } catch (_: Exception) {
        }

        context.assets.open("$MAIN_DICT.db").use { input ->
            FileOutputStream(dbFile).use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val size = input.read(buf)
                    if (size <= 0) break
                    output.write(buf, 0, size)
                }
                output.flush()
            }
        }
    }

    /**
     * 指定された BTree から、指定された文字列で始まるキーを前方一致で検索します。
     * 検索結果は最大 5 件に制限されます。
     *
     * @param key   検索するプレフィックス文字列
     * @param bTree 検索対象の BTree インスタンス
     * @return 見つかったキーのリスト
     */
    private fun findKeys(key: String, bTree: BTree): MutableList<String> {
        val list = ArrayList<String>()
        val tuple = Tuple()
        try {
            val browser = bTree.browse(key)
            while (list.size < 5) {
                if (!browser.getNext(tuple)) {
                    break
                }
                val str = tuple.key as String
                if (!str.startsWith(key)) {
                    break
                }
                // 送りありエントリは（ここでは）飛ばす
                if (RomajiConverter.isAlphabet(str[str.length - 1].code) && !RomajiConverter.isAlphabet(str[0].code)) {
                    continue
                }
                list.add(str)
            }
        } catch (_: IOException) {
        }
        return list
    }

    /**
     * 指定された BTree から、指定された見出し語に対応する候補群（生データ）を抽出します。
     *
     * @param key 見出し語
     * @param bTree 検索対象の BTree
     * @return スラッシュで区切られた候補の配列。存在しない場合は null。
     */
    private fun getCandidatesFromBTree(key: String, bTree: BTree?): Array<String>? {
        if (bTree == null) return null
        val value: String = try {
            bTree.find(key) as? String
        } catch (_: IOException) {
            return null
        } ?: return null
        return PAT_SLASH.split(value.substring(1))
    }

    /**
     * システム辞書、インポート辞書、およびユーザー辞書から変換候補を検索し、統合されたリストを返します。
     *
     * 検索キーに数字が含まれる場合、SKK の仕様に基づき数字を '#' に置換して検索を行います。
     * 検索結果は、ユーザー辞書の学習内容（直近に選択されたもの）が優先的に先頭に配置されます。
     *
     * @param key       見出し語（"かな" または "漢字"）
     * @param okurigana 送り仮名。送りなし変換の場合は null。
     * @return 候補オブジェクト [Candidate] のリスト。見つからない場合は空のリスト。
     */
    fun findCandidates(key: String, okurigana: String?): List<Candidate> {
        val nums = ArrayList<String>()
        var searchKey = key

        // 数値部分を抽出して # に置換
        val m = PAT_NUM_IN_KEY.matcher(key)
        var hasNum = false
        while (m.find()) {
            hasNum = true
            nums.add(m.group())
        }
        if (hasNum) {
            searchKey = m.replaceAll("#")
        }

        val list1 = ArrayList<String>()
        val set1 = HashSet<String>()

        // 1. インポート辞書の検索
        var cands2 = getCandidatesFromBTree(searchKey, mBTreeImportedDict)
        if (cands2 == null && searchKey != searchKey.lowercase(Locale.ENGLISH)) {
            cands2 = getCandidatesFromBTree(searchKey.lowercase(Locale.ENGLISH), mBTreeImportedDict)
        }
        if (cands2 != null) {
            for (c in cands2) {
                if (c.isNotEmpty() && set1.add(c)) {
                    list1.add(c)
                }
            }
        }

        // 2. システム辞書の検索
        var cands1 = getCandidatesFromBTree(searchKey, mBTreeMainDict)
        if (cands1 == null && searchKey != searchKey.lowercase(Locale.ENGLISH)) {
            cands1 = getCandidatesFromBTree(searchKey.lowercase(Locale.ENGLISH), mBTreeMainDict)
        }
        if (cands1 != null) {
            for (c in cands1) {
                if (c.isNotEmpty() && set1.add(c)) {
                    list1.add(c)
                }
            }
        }

        // 3. ユーザー辞書の検索
        var entry = getUserDictEntry(searchKey)
        if (entry == null && searchKey != searchKey.lowercase(Locale.ENGLISH)) {
            entry = getUserDictEntry(searchKey.lowercase(Locale.ENGLISH))
        }
        val list2 = entry?.candidates
        val userCandsSet = HashSet<String>()

        if (list1.isEmpty() && list2 == null) {
            return emptyList()
        }

        // 学習内容（ユーザー辞書）の優先反映
        if (list2 != null && entry != null) {
            var idx = 0
            for (s in list2) {
                val isValidForOkuri = validateForOkuri(okurigana, s, entry)
                if (isValidForOkuri) {
                    userCandsSet.add(s)
                    list1.remove(s)
                    list1.add(idx++, s)
                }
            }
        }

        if (list1.isEmpty()) {
            return emptyList()
        }

        val candidates = ArrayList<Candidate>()
        for (rawCand in list1) {
            val template: String
            val annotation: String?
            if (rawCand.startsWith("(concat \"") && rawCand.endsWith("\")")) {
                val inner = rawCand.substring(9, rawCand.length - 2)
                val sepIdx = findUnescapedSemicolon(inner)
                if (sepIdx != -1) {
                    val innerTemplate = inner.substring(0, sepIdx)
                    val innerAnnotation = inner.substring(sepIdx + 1)
                    template = "(concat \"$innerTemplate\")"
                    annotation = "(concat \"$innerAnnotation\")"
                } else {
                    template = rawCand
                    annotation = null
                }
            } else {
                val i = findAnnotationSeparator(rawCand)
                if (i != -1) {
                    template = rawCand.substring(0, i)
                    annotation = rawCand.substring(i + 1)
                } else {
                    template = rawCand
                    annotation = null
                }
            }
            // デコードおよび数値置換処理は Candidate クラス側で行われる
            val isUser = userCandsSet.contains(rawCand)
            candidates.add(Candidate(rawCand, template, annotation, nums, isUser))
        }
        return candidates
    }

    /**
     * 動的補完のために、指定された文字列で始まる見出し語を検索します。
     *
     * @param key 入力途中のプレフィックス
     * @return 前方一致する見出し語のリスト。システム・インポート・ユーザー辞書から取得されます。
     */
    fun findSuggestions(key: String): List<String> {
        val set = LinkedHashSet<String>()
        mBTreeMainDict?.let { mainDict ->
            set.addAll(findKeys(key, mainDict))
            if (key != key.lowercase(Locale.ENGLISH)) {
                set.addAll(findKeys(key.lowercase(Locale.ENGLISH), mainDict))
            }
        }
        mBTreeImportedDict?.let { importedDict ->
            set.addAll(findKeys(key, importedDict))
            if (key != key.lowercase(Locale.ENGLISH)) {
                set.addAll(findKeys(key.lowercase(Locale.ENGLISH), importedDict))
            }
        }
        val list = ArrayList(set)

        mBTreeUserDict?.let { userDict ->
            val list2 = findKeys(key, userDict)
            var idx = 0
            for (s in list2) {
                list.remove(s)
                list.add(idx++, s)
            }
        }
        return list
    }

    /**
     * ユーザー辞書のベース名を取得します。
     *
     * @return ユーザー辞書ファイル名
     */
    fun getUserDictionaryName(): String = USER_DICT

    /**
     * ユーザー辞書の全内容を削除し、データベースを初期状態にリセットします。
     */
    @Synchronized
    fun clearUserDictionary() {
        mOldKey = null
        mOldValue = null
        val recMan = mRecManUserDict ?: return
        try {
            val bTree = BTree.createInstance(recMan, StringComparator())
            mBTreeUserDict = bTree
            recMan.setNamedObject(BTREE_NAME, bTree.recid)
            recMan.commit()
            Log.d("Dictionary", "Cleared all entries from user dictionary.")
        } catch (e: IOException) {
            Log.e("Dictionary", "Failed to clear user dictionary", e)
            throw RuntimeException("Failed to clear user dictionary", e)
        }
    }

    /**
     * ユーザー辞書のデータベースをディスクから再読み込みし、インメモリキャッシュをクリアします。
     * 設定画面や辞書ツールで学習辞書が変更・削除された後に呼び出されます。
     */
    @Synchronized
    fun reloadUserDictionary() {
        mOldKey = null
        mOldValue = null
        try {
            mRecManUserDict?.let { oldRecMan ->
                try {
                    oldRecMan.close()
                } catch (_: Exception) {
                }
                mRecManUserDict = null
            }
            val recMan = RecordManagerFactory.createRecordManager("$mFilesDirPath/$USER_DICT")
            mRecManUserDict = recMan
            val recId = recMan.getNamedObject(BTREE_NAME)
            if (recId == 0L) {
                val bTree = BTree.createInstance(recMan, StringComparator())
                mBTreeUserDict = bTree
                recMan.setNamedObject(BTREE_NAME, bTree.recid)
                recMan.commit()
            } else {
                mBTreeUserDict = BTree.load(recMan, recId)
            }
        } catch (e: IOException) {
            Log.e("Dictionary", "Failed to reload user dictionary: ${e.message}")
            mRecManUserDict = null
            mBTreeUserDict = null
        }
    }

    /**
     * インポート辞書のデータベースをディスクから再読み込みします。
     * 外部辞書の追加やクリアが行われた後に呼び出されます。
     */
    @Synchronized
    fun reloadImportedDictionary() {
        try {
            mRecManImportedDict?.let { oldRecMan ->
                try {
                    oldRecMan.close()
                } catch (_: Exception) {
                }
                mRecManImportedDict = null
            }
            val recMan = RecordManagerFactory.createRecordManager("$mFilesDirPath/$IMPORTED_DICT")
            mRecManImportedDict = recMan
            val recId = recMan.getNamedObject(BTREE_NAME)
            if (recId == 0L) {
                val bTree = BTree.createInstance(recMan, StringComparator())
                mBTreeImportedDict = bTree
                recMan.setNamedObject(BTREE_NAME, bTree.recid)
                recMan.commit()
            } else {
                mBTreeImportedDict = BTree.load(recMan, recId)
            }
        } catch (e: IOException) {
            Log.e("Dictionary", "Failed to reload imported dictionary: ${e.message}")
            mRecManImportedDict = null
            mBTreeImportedDict = null
        }
    }

    /**
     * システム辞書から、指定された見出し語に対応する候補群（生データ）を抽出します。
     *
     * @param key 見出し語
     * @return スラッシュで区切られた候補の配列。存在しない場合は null。
     */
    fun getMainDictCandidates(key: String): Array<String>? {
        val value: String = try {
            mBTreeMainDict?.find(key) as? String
        } catch (e: IOException) {
            throw RuntimeException(e)
        } ?: return null
        return PAT_SLASH.split(value.substring(1))
    }

    /**
     * ユーザー辞書から指定された見出し語に対応するエントリを読み込み、構造化します。
     *
     * 空文字の混入によるデータ破損を防ぐため、パース時に厳密なフィルタリングを行います。
     *
     * @param key 見出し語
     * @return 構造化されたエントリ。存在しない場合は null。
     */
    private fun getUserDictEntry(key: String): Entry? {
        val value: String = try {
            mBTreeUserDict?.find(key) as? String
        } catch (_: IOException) {
            return null
        } ?: return null

        var vaArray = PAT_SLASH.split(value.substring(1))
        val cd = ArrayList<String>()
        for (str in vaArray) {
            if (str.isEmpty() || str.startsWith("[")) {
                break
            }
            cd.add(str)
        }

        val okr = ArrayList<MutableList<String>>()
        if (value.contains("[") && value.contains("]")) {
            vaArray = PAT_BRACKETS.split(value)
            for (i in 1 until vaArray.size) {
                if (vaArray[i] == "/") {
                    continue
                }
                val vaArray2 = PAT_SLASH.split(vaArray[i])
                val tmpOkr = ArrayList<String>()
                for (s in vaArray2) {
                    if (s.isNotEmpty()) {
                        tmpOkr.add(s)
                    }
                }
                if (tmpOkr.isNotEmpty()) {
                    okr.add(tmpOkr)
                }
            }
        }
        return Entry(cd, okr)
    }

    /**
     * ユーザー辞書の全内容を、SKK 辞書形式（Lisp 互換）の文字列リストとして一括エクスポートします。
     *
     * @return 辞書全件の文字列リスト
     */
    fun exportUserDictionary(): MutableList<String> {
        val list = ArrayList<String>()
        val tuple = Tuple()
        try {
            mRecManUserDict?.commit()
            val browser = mBTreeUserDict?.browse() ?: return list
            while (browser.getNext(tuple)) {
                list.add("${tuple.key} ${tuple.value}")
            }
        } catch (_: IOException) {
        }
        return list
    }

    /**
     * インポート進捗を通知・制御するためのリスナーインターフェースです。
     */
    interface ImportProgressListener {
        fun onProgress(count: Int, currentKey: String)

        fun isCancelled(): Boolean
    }

    /**
     * SKK辞書テキスト（SKK-JISYO.L 等）をストリーミング形式でインポート辞書へ保存します。
     *
     * @param inputStream インポート元の InputStream
     * @param charsetName 文字コード名 ("UTF-8", "EUC-JP" など)
     * @param listener 進捗リスナー
     * @return インポートされたエントリ数
     * @throws IOException 読み込みまたはデコードエラーが発生した場合
     */
    @Throws(IOException::class)
    fun importSkkDictionary(
        inputStream: InputStream,
        charsetName: String,
        listener: ImportProgressListener?
    ): Int {
        val recMan = mRecManImportedDict
        if (mBTreeImportedDict == null || recMan == null) {
            return 0
        }

        val charset = Charset.forName(charsetName)
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)

        val br = BufferedReader(InputStreamReader(inputStream, decoder))
        var count = 0
        var batch = 0

        while (true) {
            var line = br.readLine() ?: break
            if (listener != null && listener.isCancelled()) {
                break
            }

            if (line.startsWith(";;") || line.trim().isEmpty()) {
                continue
            }

            var idx = -1
            for (i in line.indices) {
                val c = line[i]
                if (c == ' ' || c == '\t') {
                    idx = i
                    break
                }
            }
            if (idx == -1) {
                continue
            }

            line = normalizeKana(line)!!
            val key = line.substring(0, idx).trim()
            val candidatesPart = line.substring(idx + 1).trim()

            if (key.isEmpty() || candidatesPart.isEmpty()) {
                continue
            }

            mergeImportedEntry(key, candidatesPart)

            count++
            batch++

            if (batch >= 2000) {
                recMan.commit()
                batch = 0
                listener?.onProgress(count, key)
            }
        }

        recMan.commit()
        return count
    }

    /**
     * インポートした見出し語と候補群をインポート辞書にマージします。
     *
     * @param key 見出し語キー
     * @param rawCandidatesPart 候補部分の文字列（例: "/候補1/候補2/"）
     */
    private fun mergeImportedEntry(key: String, rawCandidatesPart: String) {
        val bTree = mBTreeImportedDict ?: return
        var existingValue: String? = null
        try {
            existingValue = bTree.find(key) as? String
        } catch (_: IOException) {
        }

        var content = rawCandidatesPart
        if (content.startsWith("/")) content = content.substring(1)
        if (content.endsWith("/")) content = content.substring(0, content.length - 1)

        if (existingValue == null) {
            val items = splitCandidates(content)
            if (items.isEmpty()) return

            val sb = StringBuilder("/")
            for (item in items) {
                if (item.isNotEmpty()) {
                    sb.append(item).append("/")
                }
            }
            if (sb.length <= 1) return

            try {
                bTree.insert(key, sb.toString(), true)
            } catch (_: IOException) {
            }
            return
        }

        // 既存エントリが存在する場合、重複を除いて追記マージ
        var existingContent = if (existingValue.startsWith("/")) existingValue.substring(1) else existingValue
        if (existingContent.endsWith("/")) {
            existingContent = existingContent.substring(0, existingContent.length - 1)
        }

        val currentCands = splitCandidates(existingContent)
        val currentSet = HashSet(currentCands)

        val newItems = splitCandidates(content)
        var changed = false
        for (item in newItems) {
            if (item.isEmpty()) continue
            if (!currentSet.contains(item)) {
                currentCands.add(item)
                currentSet.add(item)
                changed = true
            }
        }

        if (!changed) return

        val newVal = StringBuilder("/")
        for (str in currentCands) {
            newVal.append(str).append("/")
        }

        try {
            bTree.insert(key, newVal.toString(), true)
        } catch (_: IOException) {
        }
    }

    /**
     * インポート辞書の全内容を削除し、データベースをクリアします。
     */
    fun clearImportedDictionary() {
        val recMan = mRecManImportedDict
        if (mBTreeImportedDict == null || recMan == null) return
        try {
            val bTree = BTree.createInstance(recMan, StringComparator())
            mBTreeImportedDict = bTree
            recMan.setNamedObject(BTREE_NAME, bTree.recid)
            recMan.commit()
            Log.d("Dictionary", "Cleared all entries from imported dictionary.")
        } catch (e: IOException) {
            Log.e("Dictionary", "Failed to clear imported dictionary", e)
        }
    }

    /**
     * テキスト形式の辞書データを、現在のユーザー辞書へ一括インポートします。
     *
     * @param entries 「キー 値」形式の文字列リスト
     */
    fun importUserDictionary(entries: List<String>) {
        val bTree = mBTreeUserDict ?: return
        val recMan = mRecManUserDict ?: return
        for (entry in entries) {
            val parts = PAT_SPACE.split(entry)
            if (parts.size != 2) {
                continue
            }
            try {
                bTree.insert(parts[0], parts[1], true)
                recMan.commit()
            } catch (_: IOException) {
            }
        }
    }

    /**
     * ユーザー辞書に新しい変換エントリを追加、または既存の学習順序を更新します。
     *
     * 選択された候補をリストの先頭へ移動させることで、次回以降の優先順位を上げます。
     * また、直前の状態を保持し、[rollback] による 1 段階の Undo を可能にします。
     *
     * @param key   見出し語キー
     * @param valStr 確定された候補の生データ
     * @param okuri 送り仮名。存在しない場合は null。
     */
    fun addEntry(key: String, valStr: String, okuri: String?) {
        val bTree = mBTreeUserDict
        val recMan = mRecManUserDict
        if (bTree == null || recMan == null) {
            Log.e("Dictionary", "User dictionary is not available for addEntry")
            return
        }
        logI("addEntry: key=$key, val=$valStr, okuri=$okuri")

        mOldKey = key
        val escapedVal = escape(valStr)!! // 保存前にエスケープを保証
        val newVal = StringBuilder()
        val entry = getUserDictEntry(key)

        if (entry == null) {
            newVal.append("/").append(escapedVal).append("/")
            if (okuri != null) {
                newVal.append("[").append(okuri).append("/").append(escapedVal).append("/]/")
            }
            mOldValue = null
        } else {
            val cands = entry.candidates
            cands.remove(escapedVal)
            cands.add(0, escapedVal) // 常に先頭に追加（学習）

            val okrs = entry.okuri_blocks
            if (okuri != null) {
                var found = false
                for (lst in okrs) {
                    if (lst[0] == okuri) {
                        found = true
                        if (!lst.contains(escapedVal)) {
                            lst.add(escapedVal)
                        }
                    }
                }
                if (!found) {
                    val newOkr = ArrayList<String>()
                    newOkr.add(okuri)
                    newOkr.add(escapedVal)
                    okrs.add(newOkr)
                }
            }

            for (str in cands) {
                newVal.append("/").append(str)
            }
            for (lst in okrs) {
                newVal.append("/[")
                for (str in lst) {
                    newVal.append(str).append("/")
                }
                newVal.append("]")
            }
            newVal.append("/")

            try {
                mOldValue = bTree.find(key) as? String
            } catch (_: IOException) {
            }
        }

        try {
            bTree.insert(key, newVal.toString(), true)
            recMan.commit()
        } catch (_: IOException) {
        }
    }

    /**
     * ユーザー辞書から特定の見出し語に対応する特定の候補を削除します。
     * 削除の結果、エントリが空になった場合はエントリ自体を削除します。
     *
     * @param key   見出し語キー
     * @param valStr 削除する候補の生データ
     * @param okuri 送り仮名。送りなしの場合は null。
     */
    fun removeEntry(key: String, valStr: String, okuri: String?) {
        val escapedVal = escape(valStr)!! // 比較前にエスケープ形式に統一
        val entry = getUserDictEntry(key) ?: return

        // 送りなし候補リストから削除
        entry.candidates.remove(escapedVal)

        // 送りありブロックから削除
        if (okuri != null) {
            val it = entry.okuri_blocks.iterator()
            while (it.hasNext()) {
                val lst = it.next()
                if (lst[0] == okuri) {
                    lst.remove(escapedVal)
                    // 送り仮名以外に候補がなくなったらブロックごと削除
                    if (lst.size <= 1) {
                        it.remove()
                    }
                }
            }
        }

        // 候補が完全になくなった場合はエントリ自体を削除
        if (entry.candidates.isEmpty() && entry.okuri_blocks.isEmpty()) {
            deleteEntry(key)
        } else {
            // 文字列を再構築して更新
            val newVal = StringBuilder()
            for (str in entry.candidates) {
                newVal.append("/").append(str)
            }
            for (lst in entry.okuri_blocks) {
                newVal.append("/[")
                for (str in lst) {
                    newVal.append(str).append("/")
                }
                newVal.append("]")
            }
            newVal.append("/")

            try {
                mBTreeUserDict?.insert(key, newVal.toString(), true)
                mRecManUserDict?.commit()
            } catch (_: IOException) {
            }
        }
    }

    /**
     * ユーザー辞書から特定のキーに対応するエントリを完全に削除します。
     *
     * @param key 削除する見出し語
     */
    fun deleteEntry(key: String) {
        try {
            mBTreeUserDict?.remove(key)
            mRecManUserDict?.commit()
        } catch (_: IOException) {
        }
        if (key == mOldKey) {
            mOldKey = null
            mOldValue = null
        }
    }

    /**
     * 直前の [addEntry] 操作を取り消し、辞書の状態を 1 段階戻します。
     * 再変換（Re-conversion）時などに、学習による順序変更をキャンセルするために使用されます。
     */
    fun rollback() {
        val oldKey = mOldKey ?: return
        try {
            val oldValue = mOldValue
            if (oldValue == null) {
                mBTreeUserDict?.remove(oldKey)
            } else {
                mBTreeUserDict?.insert(oldKey, oldValue, true)
            }
            mRecManUserDict?.commit()
        } catch (_: IOException) {
        }
        mOldValue = null
        mOldKey = null
    }

    /**
     * 現在までのデータベースの変更をディスクへ永続化（フラッシュ）します。
     */
    fun commitChanges() {
        try {
            mRecManUserDict?.commit()
        } catch (_: Exception) {
        }
    }

    /**
     * データベースリソースをコミットして正常にクローズします。
     */
    @Synchronized
    fun close() {
        mOldKey = null
        mOldValue = null
        try {
            mRecManUserDict?.let { recMan ->
                recMan.commit()
                recMan.close()
                mRecManUserDict = null
                mBTreeUserDict = null
            }
        } catch (_: Exception) {
        }
        try {
            mRecManImportedDict?.let { recMan ->
                recMan.commit()
                recMan.close()
                mRecManImportedDict = null
                mBTreeImportedDict = null
            }
        } catch (_: Exception) {
        }
    }

    /**
     * ユーザー辞書の 1 つのエントリを構造化した内部クラスです。
     * SKK 辞書形式の文字列（例: "/候補1/候補2/[送り/候補3/]/") をパースして保持します。
     */
    class Entry(
        /** 送りなしの変換候補リスト。 */
        @JvmField
        var candidates: MutableList<String>,
        /**
         * 送りあり（動詞・形容詞等）の候補ブロックリスト。
         * 各リストの 0 番目の要素が送り仮名、それ以降がその送りに対する候補です。
         */
        @JvmField
        var okuri_blocks: MutableList<MutableList<String>>
    )

    companion object {
        /** システム辞書の DB ファイルベース名。 */
        private const val MAIN_DICT = "skk_main_dict"

        /** インポート辞書の DB ファイルベース名。 */
        private const val IMPORTED_DICT = "skk_imported_dict"

        /** ユーザー辞書の DB ファイルベース名。 */
        private const val USER_DICT = "skk_user_dict"

        /** DB 内で使用する BTree の名前。 */
        private const val BTREE_NAME = "skk_dict"

        /** 見出し語内の数値を抽出・置換するための正規表現パターン。 */
        private val PAT_NUM_IN_KEY: Pattern = Pattern.compile("[0-9]+")

        /** スラッシュ区切り分割用パターン（Java String.split("/") 互換）。 */
        private val PAT_SLASH: Pattern = Pattern.compile("/")

        /** 角括弧分割用パターン（Java String.split("[\\[\\]]") 互換）。 */
        private val PAT_BRACKETS: Pattern = Pattern.compile("[\\[\\]]")

        /** スペース分割用パターン（Java String.split(" ") 互換）。 */
        private val PAT_SPACE: Pattern = Pattern.compile(" ")

        /**
         * 指定された候補が、指定された送り仮名の制約を満たしているか検証します。
         *
         * @param okurigana 送り仮名（例: "い"）
         * @param s          検証対象の候補文字列（生データ）
         * @param entry      検索された辞書エントリ
         * @return 制約を満たしている（または制約がない）場合は true
         */
        private fun validateForOkuri(okurigana: String?, s: String, entry: Entry): Boolean {
            var isValidForOkuri = true
            if (okurigana != null) {
                var found = false
                for (lst in entry.okuri_blocks) {
                    if (lst[0] == okurigana && lst.contains(s)) {
                        found = true
                        break
                    }
                }
                if (!found) {
                    isValidForOkuri = false
                }
            }
            return isValidForOkuri
        }

        /**
         * 語句を SKK 辞書のエスケープ形式（concat）に変換します。
         * '/' や ';' が含まれる場合に必要です。
         *
         * @param valStr 変換対象の語句
         * @return エスケープ済みの語句
         */
        @JvmStatic
        fun escape(valStr: String?): String? {
            if (valStr == null) return null
            // すでに concat 形式ならそのまま
            if (valStr.startsWith("(concat \"") && valStr.endsWith("\")")) {
                return valStr
            }
            // 特殊文字が含まれていなければそのまま
            if (valStr.indexOf('/') == -1 && valStr.indexOf(';') == -1) {
                return valStr
            }
            // 8進数エスケープ形式に置換
            return "(concat \"${valStr.replace(";", "\\073").replace("/", "\\057")}\")"
        }

        private fun findUnescapedSemicolon(inner: String?): Int {
            if (inner == null) return -1
            var escaped = false
            for (i in inner.indices) {
                val c = inner[i]
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == ';') {
                    return i
                }
            }
            return -1
        }

        /**
         * SKK 辞書の候補文字列（rawCand）から、候補本体と注釈（アノテーション）を区切る ';' のインデックスを検索します。
         * Lisp 式 (concat ...) 内のエスケープや文字列リテラルを考慮し、最初の非保護 ';' を探します。
         */
        private fun findAnnotationSeparator(rawCand: String?): Int {
            if (rawCand.isNullOrEmpty()) return -1
            var inQuote = false
            var nest = 0
            for (i in rawCand.indices) {
                val c = rawCand[i]
                if (c == '"') {
                    inQuote = !inQuote
                } else if (!inQuote) {
                    if (c == '(') {
                        nest++
                    } else if (c == ')') {
                        if (nest > 0) nest--
                    } else if (c == ';' && nest == 0) {
                        return i
                    }
                }
            }
            return -1
        }

        /**
         * 仮名文字列内の結合用濁点表記（例: "う゛"）を単一の対応文字（"ゔ"）に正規化します。
         *
         * @param s 対象の文字列
         * @return 正規化後の文字列
         */
        @JvmStatic
        fun normalizeKana(s: String?): String? {
            return s?.replace("う゛", "\u3094")
        }

        /**
         * スラッシュ（/）区切りの候補文字列を分割します（Lisp括弧を考慮）。
         *
         * @param s 候補部分の文字列
         * @return 分割された各候補のリスト
         */
        @JvmStatic
        fun splitCandidates(s: String): MutableList<String> {
            val res = ArrayList<String>()
            var start = 0
            var nest = 0
            for (i in s.indices) {
                val c = s[i]
                if (c == '(') nest++
                else if (c == ')') nest--
                else if (c == '/' && nest == 0) {
                    res.add(s.substring(start, i))
                    start = i + 1
                }
            }
            if (start < s.length) {
                res.add(s.substring(start))
            }
            return res
        }
    }
}
