package io.github.kachaya.skk.engine

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import io.github.kachaya.skk.BuildConfig
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.regex.Pattern
import java.util.zip.GZIPInputStream

/**
 * SKK の辞書データを管理・検索するクラスです。
 *
 * アセット（`skk_dict.db.gz`）から展開される読み取り専用の「システム辞書」、
 * 外部 SKK 辞書から取り込む「インポート辞書」、およびユーザーの登録・学習内容を保持する
 * 書き込み可能な「ユーザー辞書」の 3 つを SQLite 3 データベースで管理します。
 */
class Dictionary(context: Context) {

    /** アプリの内部ファイルディレクトリの絶対パス。 */
    private val filesDirPath: String = context.filesDir.absolutePath

    /** システム辞書（読み取り専用）の SQLiteDatabase。 */
    private var mainDictDb: SQLiteDatabase? = null

    /** インポート辞書（読み書き可能）の SQLiteDatabase。 */
    private var importedDictDb: SQLiteDatabase? = null

    /** ユーザー辞書（読み書き可能）の SQLiteDatabase。 */
    private var userDictDb: SQLiteDatabase? = null

    /** ロールバック（Undo）機能のための前回操作キー。 */
    private var oldKey: String? = null

    /** ロールバック（Undo）機能のための前回操作時の値。 */
    private var oldValue: String? = null

    /** ユーザー辞書のベース名。 */
    val userDictionaryName: String
        get() = USER_DICT

    private fun logI(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.i(javaClass.simpleName, msg)
        }
    }

    init {
        logI("init: filesDirPath=$filesDirPath")
        // システム辞書の展開・ロード（読み取り専用）
        mainDictDb = try {
            val dbFile = prepareSystemDict(context)
            logI("MainDictionary: opening ${dbFile.absolutePath} (size=${dbFile.length()} bytes)")
            SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            ).also { db ->
                val totalEntries = runCatching {
                    db.rawQuery("SELECT \"value\" FROM meta WHERE \"key\" = 'total_entries'", null).use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull()
                logI("MainDictionary: opened successfully (version=${db.version}, total_entries=$totalEntries)")
            }
        } catch (e: Exception) {
            Log.e(TAG, "MainDictionary init failed: ${e.javaClass.simpleName}: ${e.message}", e)
            null
        }

        // インポート辞書のロード（存在しない場合は新規作成）
        importedDictDb = openOrCreateWritableDict(IMPORTED_DICT_FILE, "ImportedDictionary")

        // ユーザー辞書のロード（存在しない場合は新規作成）
        userDictDb = openOrCreateWritableDict(USER_DICT_FILE, "UserDictionary")
    }

    private fun openOrCreateWritableDict(fileName: String, label: String): SQLiteDatabase? {
        return try {
            val dbFile = File(filesDirPath, fileName)
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).apply {
                enableWriteAheadLogging()
                execSQL(CREATE_ENTRIES_TABLE_SQL)
            }.also { db ->
                logI("$label: opened ${dbFile.absolutePath} (isOpen=${db.isOpen})")
            }
        } catch (e: Exception) {
            Log.e(TAG, "$label init failed: ${e.javaClass.simpleName}: ${e.message}", e)
            null
        }
    }

    /**
     * アセットの `skk_dict.db.gz` / `skk_dict.sha256.txt` から、システム辞書の SQLite DB を
     * 内部ストレージへ展開・検証します。
     *
     * 保存済みハッシュとアセットの SHA-256 が一致し、DB ファイルが存在する場合は展開をスキップします。
     */
    @Throws(IOException::class)
    private fun prepareSystemDict(context: Context): File {
        val dbFile = File(filesDirPath, MAIN_DICT_FILE)
        val savedHashFile = File(filesDirPath, MAIN_DICT_SHA256_FILE)

        val expectedHash = runCatching {
            context.assets.open(MAIN_DICT_SHA256_FILE).bufferedReader().use { it.readText().trim().lowercase(Locale.US) }
        }.onFailure { e ->
            Log.w(TAG, "prepareSystemDict: failed to read $MAIN_DICT_SHA256_FILE: ${e.message}")
        }.getOrNull()?.takeIf { it.isNotEmpty() }

        logI(
            "prepareSystemDict: expectedHash=$expectedHash, " +
                "dbExists=${dbFile.exists()} (size=${dbFile.length()}), " +
                "savedHashExists=${savedHashFile.exists()}"
        )

        if (expectedHash != null && dbFile.exists() && savedHashFile.exists()) {
            val savedHash = runCatching { savedHashFile.readText().trim().lowercase(Locale.US) }.getOrNull()
            if (expectedHash == savedHash) {
                logI("prepareSystemDict: hash matched, skipping extraction")
                return dbFile
            }
            logI("prepareSystemDict: hash mismatch (saved=$savedHash), re-extracting")
        }

        val tmpFile = File(filesDirPath, "$MAIN_DICT_FILE.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        val startMs = System.currentTimeMillis()

        try {
            // AGP の mergeAssets は assets/*.gz を自動で展開して .gz を除いたファイル名で格納する。
            // そのため skk_dict.db.gz が存在すれば gzip 展開し、なければ展開済みの skk_dict.db を直接読み込む。
            val (assetName, rawStream, isGzipped) = try {
                Triple(MAIN_DICT_GZ_ASSET, context.assets.open(MAIN_DICT_GZ_ASSET), true)
            } catch (_: IOException) {
                Triple(MAIN_DICT_FILE, context.assets.open(MAIN_DICT_FILE), false)
            }
            logI("prepareSystemDict: copying $assetName (gzip=$isGzipped) -> ${tmpFile.absolutePath}")

            var copiedBytes = 0L
            rawStream.use { assetStream ->
                val dataStream: InputStream = if (isGzipped) {
                    GZIPInputStream(assetStream, 16 * 1024)
                } else {
                    assetStream
                }
                dataStream.use { source ->
                    DigestInputStream(source, digest).use { digestStream ->
                        FileOutputStream(tmpFile).use { output ->
                            copiedBytes = digestStream.copyTo(output, bufferSize = 16 * 1024)
                            output.flush()
                        }
                    }
                }
            }

            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            val elapsedMs = System.currentTimeMillis() - startMs
            logI("prepareSystemDict: extracted $copiedBytes bytes in ${elapsedMs}ms, actualHash=$actualHash")

            if (expectedHash != null && actualHash != expectedHash) {
                tmpFile.delete()
                throw IOException("SHA-256 mismatch for $MAIN_DICT_FILE: expected=$expectedHash, actual=$actualHash")
            }

            if (dbFile.exists() && !tmpFile.renameTo(dbFile)) {
                dbFile.delete()
                if (!tmpFile.renameTo(dbFile)) {
                    throw IOException("Failed to rename ${tmpFile.name} to ${dbFile.name}")
                }
            } else if (!dbFile.exists() && !tmpFile.renameTo(dbFile)) {
                throw IOException("Failed to rename ${tmpFile.name} to ${dbFile.name}")
            }

            savedHashFile.writeText("$actualHash\n")
            logI("prepareSystemDict: ready ${dbFile.absolutePath} (size=${dbFile.length()})")
            return dbFile
        } catch (e: IOException) {
            Log.e(TAG, "prepareSystemDict failed: ${e.message}", e)
            tmpFile.delete()
            throw e
        }
    }

    /**
     * 指定された SQLite DB から、指定された見出し語の生データ（value）を検索します。
     */
    private fun findValue(db: SQLiteDatabase?, key: String): String? {
        if (db == null || !db.isOpen) {
            logI("findValue: db is null or closed (db=$db, key='$key')")
            return null
        }
        return try {
            db.rawQuery(SQL_SELECT_VALUE, arrayOf(key)).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (e: Exception) {
            Log.e(TAG, "findValue failed for key='$key': ${e.message}", e)
            null
        }
    }

    /**
     * 指定された SQLite DB に見出し語と値を登録・更新します。
     */
    private fun putValue(db: SQLiteDatabase?, key: String, value: String) {
        if (db == null || !db.isOpen) return
        try {
            val values = ContentValues(2).apply {
                put(COL_KEY, key)
                put(COL_VALUE, value)
            }
            db.insertWithOnConflict(TABLE_ENTRIES, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (e: Exception) {
            Log.e(TAG, "putValue failed for key=$key: ${e.message}")
        }
    }

    /**
     * 指定された SQLite DB から、指定された文字列で始まるキーを前方一致で検索します。
     * 検索結果は最大 5 件に制限されます。
     */
    private fun findKeys(key: String, db: SQLiteDatabase): MutableList<String> {
        val list = mutableListOf<String>()
        if (key.isEmpty() || !db.isOpen) return list

        val upperBound = prefixUpperBound(key)
        val sql = if (upperBound != null) SQL_PREFIX_KEYS_RANGE else SQL_PREFIX_KEYS_OPEN
        val args = if (upperBound != null) arrayOf(key, upperBound) else arrayOf(key)

        try {
            db.rawQuery(sql, args).use { cursor ->
                while (list.size < 5 && cursor.moveToNext()) {
                    val str = cursor.getString(0)
                    if (!str.startsWith(key)) break
                    // 送りありエントリは（ここでは）飛ばす
                    if (RomajiConverter.isAlphabet(str.last().code) && !RomajiConverter.isAlphabet(str.first().code)) {
                        continue
                    }
                    list.add(str)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "findKeys failed for key=$key: ${e.message}")
        }
        return list
    }

    /**
     * 指定された SQLite DB から、指定された見出し語に対応する候補群（生データ）を抽出します。
     */
    private fun getCandidatesFromDb(key: String, db: SQLiteDatabase?): Array<String>? {
        val value = findValue(db, key) ?: return null
        val content = if (value.startsWith('/')) value.substring(1) else value
        return PAT_SLASH.split(content)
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

        logI(
            "findCandidates: key='$key', searchKey='$searchKey', okurigana=$okurigana, " +
                "mainOpen=${mainDictDb?.isOpen}, importedOpen=${importedDictDb?.isOpen}, userOpen=${userDictDb?.isOpen}"
        )

        // 1. インポート辞書の検索
        var cands2 = getCandidatesFromDb(searchKey, importedDictDb)
        if (cands2 == null && searchKey != lowerSearchKey) {
            cands2 = getCandidatesFromDb(lowerSearchKey, importedDictDb)
        }
        cands2?.forEach { c ->
            if (c.isNotEmpty() && set1.add(c)) {
                list1.add(c)
            }
        }

        // 2. システム辞書の検索
        var cands1 = getCandidatesFromDb(searchKey, mainDictDb)
        if (cands1 == null && searchKey != lowerSearchKey) {
            cands1 = getCandidatesFromDb(lowerSearchKey, mainDictDb)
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

        logI(
            "findCandidates hits: imported=${cands2?.size ?: 0}, " +
                "main=${cands1?.size ?: 0}, user=${list2?.size ?: 0}"
        )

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
        mainDictDb?.let { mainDict ->
            set.addAll(findKeys(key, mainDict))
            if (key != lowerKey) {
                set.addAll(findKeys(lowerKey, mainDict))
            }
        }
        importedDictDb?.let { importedDict ->
            set.addAll(findKeys(key, importedDict))
            if (key != lowerKey) {
                set.addAll(findKeys(lowerKey, importedDict))
            }
        }
        val list = ArrayList(set)

        userDictDb?.let { userDict ->
            val list2 = findKeys(key, userDict)
            var idx = 0
            for (s in list2) {
                list.remove(s)
                list.add(idx++, s)
            }
        }
        logI("findSuggestions: key='$key' -> ${list.size} hits ($list)")
        return list
    }

    /**
     * ユーザー辞書の全内容を削除し、データベースを初期状態にリセットします。
     */
    @Synchronized
    fun clearUserDictionary() {
        oldKey = null
        oldValue = null
        val db = userDictDb ?: return
        try {
            db.delete(TABLE_ENTRIES, null, null)
            Log.d(TAG, "Cleared all entries from user dictionary.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear user dictionary", e)
            throw RuntimeException("Failed to clear user dictionary", e)
        }
    }

    /**
     * ユーザー辞書のデータベースを再接続します。
     * 設定画面や辞書ツールで学習辞書が変更・削除された後に呼び出されます。
     */
    @Synchronized
    fun reloadUserDictionary() {
        oldKey = null
        oldValue = null
        userDictDb?.let { oldDb ->
            runCatching { oldDb.close() }
            userDictDb = null
        }
        userDictDb = openOrCreateWritableDict(USER_DICT_FILE, "UserDictionary (reload)")
    }

    /**
     * インポート辞書のデータベースを再接続します。
     * 外部辞書の追加やクリアが行われた後に呼び出されます。
     */
    @Synchronized
    fun reloadImportedDictionary() {
        importedDictDb?.let { oldDb ->
            runCatching { oldDb.close() }
            importedDictDb = null
        }
        importedDictDb = openOrCreateWritableDict(IMPORTED_DICT_FILE, "ImportedDictionary (reload)")
    }

    /**
     * システム辞書から、指定された見出し語に対応する候補群（生データ）を抽出します。
     *
     * @param key 見出し語
     * @return スラッシュで区切られた候補の配列。存在しない場合は null。
     */
    fun getMainDictCandidates(key: String): Array<String>? = getCandidatesFromDb(key, mainDictDb)

    /**
     * ユーザー辞書から指定された見出し語に対応するエントリを読み込み、構造化します。
     */
    private fun getUserDictEntry(key: String): Entry? {
        val value = findValue(userDictDb, key) ?: return null
        val content = if (value.startsWith('/')) value.substring(1) else value

        val cd = mutableListOf<String>()
        for (str in PAT_SLASH.split(content)) {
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
        val db = userDictDb ?: return list
        if (!db.isOpen) return list
        try {
            db.rawQuery(SQL_SELECT_ALL, null).use { cursor ->
                while (cursor.moveToNext()) {
                    list.add("${cursor.getString(0)} ${cursor.getString(1)}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "exportUserDictionary failed: ${e.message}")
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
        val db = importedDictDb ?: return 0
        if (!db.isOpen) return 0

        val charset = Charset.forName(charsetName)
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)

        val br = BufferedReader(InputStreamReader(inputStream, decoder))
        var count = 0
        var batch = 0

        db.beginTransaction()
        try {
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

                mergeImportedEntry(db, key, candidatesPart)

                count++
                batch++

                if (batch >= 2000) {
                    db.setTransactionSuccessful()
                    db.endTransaction()
                    db.beginTransaction()
                    batch = 0
                    listener?.onProgress(count, key)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        return count
    }

    /**
     * インポートした見出し語と候補群をインポート辞書にマージします。
     */
    private fun mergeImportedEntry(db: SQLiteDatabase, key: String, rawCandidatesPart: String) {
        val existingValue = findValue(db, key)
        val content = rawCandidatesPart.removePrefix("/").removeSuffix("/")

        if (existingValue == null) {
            val items = splitCandidates(content).filter { it.isNotEmpty() }
            if (items.isEmpty()) return

            val formatted = buildString {
                append('/')
                items.forEach { append(it).append('/') }
            }
            putValue(db, key, formatted)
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
            currentCands.forEach { append(it).append('/') }
        }
        putValue(db, key, newVal)
    }

    /**
     * インポート辞書の全内容を削除し、データベースをクリアします。
     */
    fun clearImportedDictionary() {
        val db = importedDictDb ?: return
        try {
            db.delete(TABLE_ENTRIES, null, null)
            Log.d(TAG, "Cleared all entries from imported dictionary.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear imported dictionary", e)
        }
    }

    /**
     * テキスト形式の辞書データを、現在のユーザー辞書へ一括インポートします。
     *
     * @param entries 「キー 値」形式の文字列リスト
     */
    fun importUserDictionary(entries: List<String>) {
        val db = userDictDb ?: return
        if (!db.isOpen) return
        db.beginTransaction()
        try {
            for (entry in entries) {
                val parts = PAT_SPACE.split(entry)
                if (parts.size != 2) continue
                putValue(db, parts[0], parts[1])
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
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
        val db = userDictDb
        if (db == null || !db.isOpen) {
            Log.e(TAG, "User dictionary is not available for addEntry")
            return
        }
        logI("addEntry: key=$key, val=$valStr, okuri=$okuri")

        oldKey = key
        val escapedVal = escape(valStr)!!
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
            cands.add(0, escapedVal)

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

            oldValue = findValue(db, key)
            formatEntry(cands, okrs)
        }

        putValue(db, key, newVal)
    }

    /**
     * ユーザー辞書から特定の見出し語に対応する特定の候補を削除します。
     * 削除の結果、エントリが空になった場合はエントリ自体を削除します。
     */
    fun removeEntry(key: String, valStr: String, okuri: String?) {
        val escapedVal = escape(valStr)!!
        val entry = getUserDictEntry(key) ?: return

        entry.candidates.remove(escapedVal)

        if (okuri != null) {
            val it = entry.okuriBlocks.iterator()
            while (it.hasNext()) {
                val lst = it.next()
                if (lst[0] == okuri) {
                    lst.remove(escapedVal)
                    if (lst.size <= 1) {
                        it.remove()
                    }
                }
            }
        }

        if (entry.candidates.isEmpty() && entry.okuriBlocks.isEmpty()) {
            deleteEntry(key)
        } else {
            putValue(userDictDb, key, formatEntry(entry.candidates, entry.okuriBlocks))
        }
    }

    /**
     * ユーザー辞書から特定のキーに対応するエントリを完全に削除します。
     */
    fun deleteEntry(key: String) {
        userDictDb?.takeIf { it.isOpen }?.let { db ->
            runCatching { db.delete(TABLE_ENTRIES, "$COL_KEY = ?", arrayOf(key)) }
        }
        if (key == oldKey) {
            oldKey = null
            oldValue = null
        }
    }

    /**
     * 直前の [addEntry] 操作を取り消し、辞書の状態を 1 段階戻します。
     */
    fun rollback() {
        val key = oldKey ?: return
        val value = oldValue
        if (value == null) {
            userDictDb?.takeIf { it.isOpen }?.let { db ->
                runCatching { db.delete(TABLE_ENTRIES, "$COL_KEY = ?", arrayOf(key)) }
            }
        } else {
            putValue(userDictDb, key, value)
        }
        oldValue = null
        oldKey = null
    }

    /**
     * 現在までのデータベースの変更をディスクへ永続化します。
     * （SQLite は単発書き込みごとに自動コミットされるため no-op です）
     */
    fun commitChanges() {
        // SQLite auto-commits individual statements
    }

    /**
     * データベースリソースを正常にクローズします。
     */
    @Synchronized
    fun close() {
        logI("close() called")
        oldKey = null
        oldValue = null
        mainDictDb?.let { db ->
            runCatching { db.close() }
            mainDictDb = null
        }
        userDictDb?.let { db ->
            runCatching { db.close() }
            userDictDb = null
        }
        importedDictDb?.let { db ->
            runCatching { db.close() }
            importedDictDb = null
        }
    }

    /**
     * ユーザー辞書の 1 つのエントリを構造化した内部クラスです。
     */
    class Entry(
        val candidates: MutableList<String>,
        val okuriBlocks: MutableList<MutableList<String>>
    )

    companion object {
        private const val TAG = "Dictionary"

        /** システム辞書の展開後 SQLite ファイル名。 */
        private const val MAIN_DICT_FILE = "skk_dict.db"

        /** アセット内の gzip 圧縮システム辞書ファイル名。 */
        private const val MAIN_DICT_GZ_ASSET = "skk_dict.db.gz"

        /** システム辞書の SHA-256 ハッシュファイル名。 */
        private const val MAIN_DICT_SHA256_FILE = "skk_dict.sha256.txt"

        /** インポート辞書の SQLite ファイル名。 */
        private const val IMPORTED_DICT_FILE = "skk_imported_dict.sqlite"

        /** ユーザー辞書のベース名。 */
        private const val USER_DICT = "skk_user_dict"

        /** ユーザー辞書の SQLite ファイル名。 */
        private const val USER_DICT_FILE = "$USER_DICT.sqlite"

        private const val TABLE_ENTRIES = "skk_entries"
        private const val COL_KEY = "key"
        private const val COL_VALUE = "value"

        private const val CREATE_ENTRIES_TABLE_SQL =
            "CREATE TABLE IF NOT EXISTS $TABLE_ENTRIES (" +
                "\"$COL_KEY\" TEXT PRIMARY KEY, " +
                "\"$COL_VALUE\" TEXT NOT NULL" +
                ") WITHOUT ROWID"

        private const val SQL_SELECT_VALUE =
            "SELECT \"$COL_VALUE\" FROM $TABLE_ENTRIES WHERE \"$COL_KEY\" = ?"

        private const val SQL_SELECT_ALL =
            "SELECT \"$COL_KEY\", \"$COL_VALUE\" FROM $TABLE_ENTRIES ORDER BY \"$COL_KEY\""

        private const val SQL_PREFIX_KEYS_RANGE =
            "SELECT \"$COL_KEY\" FROM $TABLE_ENTRIES WHERE \"$COL_KEY\" >= ? AND \"$COL_KEY\" < ? ORDER BY \"$COL_KEY\""

        private const val SQL_PREFIX_KEYS_OPEN =
            "SELECT \"$COL_KEY\" FROM $TABLE_ENTRIES WHERE \"$COL_KEY\" >= ? ORDER BY \"$COL_KEY\""

        /** 見出し語内の数値を抽出・置換するための正規表現パターン。 */
        private val PAT_NUM_IN_KEY: Pattern = Pattern.compile("[0-9]+")

        /** スラッシュ区切り分割用パターン（Java String.split("/") 互換）。 */
        private val PAT_SLASH: Pattern = Pattern.compile("/")

        /** 角括弧分割用パターン（Java String.split("[\\[\\]]") 互換）。 */
        private val PAT_BRACKETS: Pattern = Pattern.compile("[\\[\\]]")

        /** スペース分割用パターン（Java String.split(" ") 互換）。 */
        private val PAT_SPACE: Pattern = Pattern.compile(" ")

        /**
         * 前方一致レンジスキャン（`key >= prefix AND key < upperBound`）用の上限文字列を計算します。
         * 末尾の Unicode コードポイントを +1 した文字列を返します。
         */
        private fun prefixUpperBound(prefix: String): String? {
            if (prefix.isEmpty()) return null
            val lastIndex = prefix.offsetByCodePoints(prefix.length, -1)
            val lastCp = prefix.codePointAt(lastIndex)
            if (lastCp == Character.MAX_CODE_POINT) return null
            return buildString {
                append(prefix, 0, lastIndex)
                appendCodePoint(lastCp + 1)
            }
        }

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

        private fun validateForOkuri(okurigana: String?, s: String, entry: Entry): Boolean {
            if (okurigana == null) return true
            return entry.okuriBlocks.any { it[0] == okurigana && it.contains(s) }
        }

        fun escape(valStr: String?): String? {
            if (valStr == null) return null
            if (valStr.startsWith("(concat \"") && valStr.endsWith("\")")) {
                return valStr
            }
            if ('/' !in valStr && ';' !in valStr) {
                return valStr
            }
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

        fun normalizeKana(s: String?): String? = s?.replace("う゛", "\u3094")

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
