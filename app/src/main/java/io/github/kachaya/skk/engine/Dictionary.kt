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
    private val filesDirPath: String = context.filesDir.absolutePath

    /** システム辞書（読み取り専用）の BTree インスタンス。 */
    private var mainDictBTree: BTree? = null

    /** インポート辞書の永続化を管理するレコードマネージャ。 */
    private var importedDictRecMan: RecordManager? = null

    /** インポート辞書（読み書き可能）の BTree インスタンス。 */
    private var importedDictBTree: BTree? = null

    /** ユーザー辞書の永続化を管理するレコードマネージャ。 */
    private var userDictRecMan: RecordManager? = null

    /** ユーザー辞書（読み書き可能）の BTree インスタンス。 */
    private var userDictBTree: BTree? = null

    /** ロールバック（Undo）機能のための前回操作キー。 */
    private var oldKey: String? = null

    /** ロールバック（Undo）機能のための前回操作時の値。 */
    private var oldValue: String? = null

    /** ユーザー辞書のベース名。 */
    val userDictionaryName: String
        get() = USER_DICT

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
            val recMan = RecordManagerFactory.createRecordManager("$filesDirPath/$MAIN_DICT")
            mainDictBTree = BTree.load(recMan, recMan.getNamedObject(BTREE_NAME))
        } catch (e: IOException) {
            Log.e(TAG, "MainDictionary: ${e.message}")
            mainDictBTree = null
        }
        // インポート辞書のロード（存在しない場合は新規作成）
        openOrCreateWritableDict(IMPORTED_DICT, "ImportedDictionary").let { (recMan, bTree) ->
            importedDictRecMan = recMan
            importedDictBTree = bTree
        }
        // ユーザー辞書のロード（存在しない場合は新規作成）
        openOrCreateWritableDict(USER_DICT, "UserDictionary").let { (recMan, bTree) ->
            userDictRecMan = recMan
            userDictBTree = bTree
        }
    }

    private fun openOrCreateWritableDict(dictName: String, label: String): Pair<RecordManager?, BTree?> {
        return try {
            val recMan = RecordManagerFactory.createRecordManager("$filesDirPath/$dictName")
            val recId = recMan.getNamedObject(BTREE_NAME)
            val bTree = if (recId == 0L) {
                BTree.createInstance(recMan, StringComparator()).also {
                    recMan.setNamedObject(BTREE_NAME, it.recid)
                    recMan.commit()
                }
            } else {
                BTree.load(recMan, recId)
            }
            recMan to bTree
        } catch (e: IOException) {
            Log.e(TAG, "$label: ${e.message}")
            null to null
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
        val dbFile = File("$filesDirPath/$MAIN_DICT.db")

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
                input.copyTo(output, bufferSize = 16 * 1024)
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
        val list = mutableListOf<String>()
        val tuple = Tuple()
        try {
            val browser = bTree.browse(key)
            while (list.size < 5) {
                if (!browser.getNext(tuple)) break
                val str = tuple.key as String
                if (!str.startsWith(key)) break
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
        val nums = mutableListOf<String>()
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

        val list1 = mutableListOf<String>()
        val set1 = hashSetOf<String>()
        val lowerSearchKey = searchKey.lowercase(Locale.ENGLISH)

        // 1. インポート辞書の検索
        var cands2 = getCandidatesFromBTree(searchKey, importedDictBTree)
        if (cands2 == null && searchKey != lowerSearchKey) {
            cands2 = getCandidatesFromBTree(lowerSearchKey, importedDictBTree)
        }
        cands2?.forEach { c ->
            if (c.isNotEmpty() && set1.add(c)) {
                list1.add(c)
            }
        }

        // 2. システム辞書の検索
        var cands1 = getCandidatesFromBTree(searchKey, mainDictBTree)
        if (cands1 == null && searchKey != lowerSearchKey) {
            cands1 = getCandidatesFromBTree(lowerSearchKey, mainDictBTree)
        }
        cands1?.forEach { c ->
            if (c.isNotEmpty() && set1.add(c)) {
                list1.add(c)
            }
        }

        // 3. ユーザー辞書の検索
        var entry = getUserDictEntry(searchKey)
        if (entry == null && searchKey != lowerSearchKey) {
            entry = getUserDictEntry(lowerSearchKey)
        }
        val list2 = entry?.candidates
        val userCandsSet = hashSetOf<String>()

        if (list1.isEmpty() && list2 == null) {
            return emptyList()
        }

        // 学習内容（ユーザー辞書）の優先反映
        if (list2 != null && entry != null) {
            var idx = 0
            for (s in list2) {
                if (validateForOkuri(okurigana, s, entry)) {
                    userCandsSet.add(s)
                    list1.remove(s)
                    list1.add(idx++, s)
                }
            }
        }

        if (list1.isEmpty()) {
            return emptyList()
        }

        return list1.map { rawCand ->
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
            Candidate(rawCand, template, annotation, nums, userCandsSet.contains(rawCand))
        }
    }

    /**
     * 動的補完のために、指定された文字列で始まる見出し語を検索します。
     *
     * @param key 入力途中のプレフィックス
     * @return 前方一致する見出し語のリスト。システム・インポート・ユーザー辞書から取得されます。
     */
    fun findSuggestions(key: String): List<String> {
        val set = linkedSetOf<String>()
        val lowerKey = key.lowercase(Locale.ENGLISH)
        mainDictBTree?.let { mainDict ->
            set.addAll(findKeys(key, mainDict))
            if (key != lowerKey) {
                set.addAll(findKeys(lowerKey, mainDict))
            }
        }
        importedDictBTree?.let { importedDict ->
            set.addAll(findKeys(key, importedDict))
            if (key != lowerKey) {
                set.addAll(findKeys(lowerKey, importedDict))
            }
        }
        val list = ArrayList(set)

        userDictBTree?.let { userDict ->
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
     * ユーザー辞書の全内容を削除し、データベースを初期状態にリセットします。
     */
    @Synchronized
    fun clearUserDictionary() {
        oldKey = null
        oldValue = null
        val recMan = userDictRecMan ?: return
        try {
            val bTree = BTree.createInstance(recMan, StringComparator())
            userDictBTree = bTree
            recMan.setNamedObject(BTREE_NAME, bTree.recid)
            recMan.commit()
            Log.d(TAG, "Cleared all entries from user dictionary.")
        } catch (e: IOException) {
            Log.e(TAG, "Failed to clear user dictionary", e)
            throw RuntimeException("Failed to clear user dictionary", e)
        }
    }

    /**
     * ユーザー辞書のデータベースをディスクから再読み込みし、インメモリキャッシュをクリアします。
     * 設定画面や辞書ツールで学習辞書が変更・削除された後に呼び出されます。
     */
    @Synchronized
    fun reloadUserDictionary() {
        oldKey = null
        oldValue = null
        userDictRecMan?.let { oldRecMan ->
            try {
                oldRecMan.close()
            } catch (_: Exception) {
            }
            userDictRecMan = null
        }
        openOrCreateWritableDict(USER_DICT, "Failed to reload user dictionary").let { (recMan, bTree) ->
            userDictRecMan = recMan
            userDictBTree = bTree
        }
    }

    /**
     * インポート辞書のデータベースをディスクから再読み込みします。
     * 外部辞書の追加やクリアが行われた後に呼び出されます。
     */
    @Synchronized
    fun reloadImportedDictionary() {
        importedDictRecMan?.let { oldRecMan ->
            try {
                oldRecMan.close()
            } catch (_: Exception) {
            }
            importedDictRecMan = null
        }
        openOrCreateWritableDict(IMPORTED_DICT, "Failed to reload imported dictionary").let { (recMan, bTree) ->
            importedDictRecMan = recMan
            importedDictBTree = bTree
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
            mainDictBTree?.find(key) as? String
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
            userDictBTree?.find(key) as? String
        } catch (_: IOException) {
            return null
        } ?: return null

        val cd = mutableListOf<String>()
        for (str in PAT_SLASH.split(value.substring(1))) {
            if (str.isEmpty() || str.startsWith("[")) break
            cd.add(str)
        }

        val okr = mutableListOf<MutableList<String>>()
        if (value.contains("[") && value.contains("]")) {
            val bracketParts = PAT_BRACKETS.split(value)
            for (i in 1 until bracketParts.size) {
                if (bracketParts[i] == "/") continue
                val tmpOkr = PAT_SLASH.split(bracketParts[i]).filterTo(mutableListOf()) { it.isNotEmpty() }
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
        val list = mutableListOf<String>()
        val tuple = Tuple()
        try {
            userDictRecMan?.commit()
            val browser = userDictBTree?.browse() ?: return list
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
        val recMan = importedDictRecMan
        if (importedDictBTree == null || recMan == null) {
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
            if (listener?.isCancelled() == true) break

            if (line.startsWith(";;") || line.isBlank()) continue

            val idx = line.indexOfFirst { it == ' ' || it == '\t' }
            if (idx == -1) continue

            line = normalizeKana(line)!!
            val key = line.substring(0, idx).trim()
            val candidatesPart = line.substring(idx + 1).trim()

            if (key.isEmpty() || candidatesPart.isEmpty()) continue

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
        val bTree = importedDictBTree ?: return
        val existingValue: String? = try {
            bTree.find(key) as? String
        } catch (_: IOException) {
            null
        }

        val content = rawCandidatesPart.removePrefix("/").removeSuffix("/")

        if (existingValue == null) {
            val items = splitCandidates(content)
            if (items.isEmpty()) return

            val sb = StringBuilder("/")
            for (item in items) {
                if (item.isNotEmpty()) {
                    sb.append(item).append('/')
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
        val existingContent = existingValue.removePrefix("/").removeSuffix("/")
        val currentCands = splitCandidates(existingContent)
        val currentSet = HashSet(currentCands)

        var changed = false
        for (item in splitCandidates(content)) {
            if (item.isEmpty()) continue
            if (currentSet.add(item)) {
                currentCands.add(item)
                changed = true
            }
        }

        if (!changed) return

        val newVal = buildString {
            append('/')
            for (str in currentCands) {
                append(str).append('/')
            }
        }

        try {
            bTree.insert(key, newVal, true)
        } catch (_: IOException) {
        }
    }

    /**
     * インポート辞書の全内容を削除し、データベースをクリアします。
     */
    fun clearImportedDictionary() {
        val recMan = importedDictRecMan
        if (importedDictBTree == null || recMan == null) return
        try {
            val bTree = BTree.createInstance(recMan, StringComparator())
            importedDictBTree = bTree
            recMan.setNamedObject(BTREE_NAME, bTree.recid)
            recMan.commit()
            Log.d(TAG, "Cleared all entries from imported dictionary.")
        } catch (e: IOException) {
            Log.e(TAG, "Failed to clear imported dictionary", e)
        }
    }

    /**
     * テキスト形式の辞書データを、現在のユーザー辞書へ一括インポートします。
     *
     * @param entries 「キー 値」形式の文字列リスト
     */
    fun importUserDictionary(entries: List<String>) {
        val bTree = userDictBTree ?: return
        val recMan = userDictRecMan ?: return
        for (entry in entries) {
            val parts = PAT_SPACE.split(entry)
            if (parts.size != 2) continue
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
     * @param key    見出し語キー
     * @param valStr 確定された候補の生データ
     * @param okuri  送り仮名。存在しない場合は null。
     */
    fun addEntry(key: String, valStr: String, okuri: String?) {
        val bTree = userDictBTree
        val recMan = userDictRecMan
        if (bTree == null || recMan == null) {
            Log.e(TAG, "User dictionary is not available for addEntry")
            return
        }
        logI("addEntry: key=$key, val=$valStr, okuri=$okuri")

        oldKey = key
        val escapedVal = escape(valStr)!! // 保存前にエスケープを保証
        val entry = getUserDictEntry(key)

        val newVal = if (entry == null) {
            oldValue = null
            buildString {
                append('/').append(escapedVal).append('/')
                if (okuri != null) {
                    append('[').append(okuri).append('/').append(escapedVal).append("/]/")
                }
            }
        } else {
            val cands = entry.candidates
            cands.remove(escapedVal)
            cands.add(0, escapedVal) // 常に先頭に追加（学習）

            val okrs = entry.okuriBlocks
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
                    okrs.add(mutableListOf(okuri, escapedVal))
                }
            }

            try {
                oldValue = bTree.find(key) as? String
            } catch (_: IOException) {
            }

            formatEntry(cands, okrs)
        }

        try {
            bTree.insert(key, newVal, true)
            recMan.commit()
        } catch (_: IOException) {
        }
    }

    /**
     * ユーザー辞書から特定の見出し語に対応する特定の候補を削除します。
     * 削除の結果、エントリが空になった場合はエントリ自体を削除します。
     *
     * @param key    見出し語キー
     * @param valStr 削除する候補の生データ
     * @param okuri  送り仮名。送りなしの場合は null。
     */
    fun removeEntry(key: String, valStr: String, okuri: String?) {
        val escapedVal = escape(valStr)!! // 比較前にエスケープ形式に統一
        val entry = getUserDictEntry(key) ?: return

        // 送りなし候補リストから削除
        entry.candidates.remove(escapedVal)

        // 送りありブロックから削除
        if (okuri != null) {
            val it = entry.okuriBlocks.iterator()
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
        if (entry.candidates.isEmpty() && entry.okuriBlocks.isEmpty()) {
            deleteEntry(key)
        } else {
            val newVal = formatEntry(entry.candidates, entry.okuriBlocks)
            try {
                userDictBTree?.insert(key, newVal, true)
                userDictRecMan?.commit()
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
            userDictBTree?.remove(key)
            userDictRecMan?.commit()
        } catch (_: IOException) {
        }
        if (key == oldKey) {
            oldKey = null
            oldValue = null
        }
    }

    /**
     * 直前の [addEntry] 操作を取り消し、辞書の状態を 1 段階戻します。
     * 再変換（Re-conversion）時などに、学習による順序変更をキャンセルするために使用されます。
     */
    fun rollback() {
        val key = oldKey ?: return
        try {
            val value = oldValue
            if (value == null) {
                userDictBTree?.remove(key)
            } else {
                userDictBTree?.insert(key, value, true)
            }
            userDictRecMan?.commit()
        } catch (_: IOException) {
        }
        oldValue = null
        oldKey = null
    }

    /**
     * 現在までのデータベースの変更をディスクへ永続化（フラッシュ）します。
     */
    fun commitChanges() {
        try {
            userDictRecMan?.commit()
        } catch (_: Exception) {
        }
    }

    /**
     * データベースリソースをコミットして正常にクローズします。
     */
    @Synchronized
    fun close() {
        oldKey = null
        oldValue = null
        try {
            userDictRecMan?.let { recMan ->
                recMan.commit()
                recMan.close()
                userDictRecMan = null
                userDictBTree = null
            }
        } catch (_: Exception) {
        }
        try {
            importedDictRecMan?.let { recMan ->
                recMan.commit()
                recMan.close()
                importedDictRecMan = null
                importedDictBTree = null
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
        val candidates: MutableList<String>,
        /**
         * 送りあり（動詞・形容詞等）の候補ブロックリスト。
         * 各リストの 0 番目の要素が送り仮名、それ以降がその送りに対する候補です。
         */
        val okuriBlocks: MutableList<MutableList<String>>
    )

    companion object {
        private const val TAG = "Dictionary"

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

        private fun formatEntry(
            candidates: List<String>,
            okuriBlocks: List<List<String>>
        ): String = buildString {
            for (str in candidates) {
                append('/').append(str)
            }
            for (lst in okuriBlocks) {
                append("/[")
                for (str in lst) {
                    append(str).append('/')
                }
                append(']')
            }
            append('/')
        }

        /**
         * 指定された候補が、指定された送り仮名の制約を満たしているか検証します。
         *
         * @param okurigana 送り仮名（例: "い"）
         * @param s         検証対象の候補文字列（生データ）
         * @param entry     検索された辞書エントリ
         * @return 制約を満たしている（または制約がない）場合は true
         */
        private fun validateForOkuri(okurigana: String?, s: String, entry: Entry): Boolean {
            if (okurigana == null) return true
            return entry.okuriBlocks.any { it[0] == okurigana && it.contains(s) }
        }

        /**
         * 語句を SKK 辞書のエスケープ形式（concat）に変換します。
         * '/' や ';' が含まれる場合に必要です。
         *
         * @param valStr 変換対象の語句
         * @return エスケープ済みの語句
         */
        fun escape(valStr: String?): String? {
            if (valStr == null) return null
            // すでに concat 形式ならそのまま
            if (valStr.startsWith("(concat \"") && valStr.endsWith("\")")) {
                return valStr
            }
            // 特殊文字が含まれていなければそのまま
            if ('/' !in valStr && ';' !in valStr) {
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
                    when {
                        c == '(' -> nest++
                        c == ')' -> if (nest > 0) nest--
                        c == ';' && nest == 0 -> return i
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
        fun normalizeKana(s: String?): String? = s?.replace("う゛", "\u3094")

        /**
         * スラッシュ（/）区切りの候補文字列を分割します（Lisp括弧を考慮）。
         *
         * @param s 候補部分の文字列
         * @return 分割された各候補のリスト
         */
        fun splitCandidates(s: String): MutableList<String> {
            val res = mutableListOf<String>()
            var start = 0
            var nest = 0
            for (i in s.indices) {
                when (s[i]) {
                    '(' -> nest++
                    ')' -> nest--
                    '/' -> if (nest == 0) {
                        res.add(s.substring(start, i))
                        start = i + 1
                    }
                }
            }
            if (start < s.length) {
                res.add(s.substring(start))
            }
            return res
        }
    }
}
