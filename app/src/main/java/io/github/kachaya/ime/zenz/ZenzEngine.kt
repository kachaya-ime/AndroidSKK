package io.github.kachaya.ime.zenz

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * llama.cpp と Zenz v3 (かな漢字変換LLM) を統合する変換エンジンクラスです。
 *
 * 高速ストリーミング変換、Prefix Caching による追従性向上、
 * および読みと表記の文節境界を自動判定するアライメント抽出機能を備えます。
 */
class ZenzEngine(private val context: Context?) {

    private val native = ZenzNative()
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var enabled = false
    var config: ZenzConfig = ZenzConfig.Builder().build()

    private var loadedModelPath = ""
    private var loadedThreads = -1
    private var loadedCtxSize = -1
    private var loadedGpuLayers = -1
    private var lastPromptTokens: IntArray? = null

    val isEnabled: Boolean
        get() = enabled && isLoaded

    val isUseContext: Boolean
        get() = config.useContext

    val isLoaded: Boolean
        get() {
            if (!ZenzNative.isLibraryLoaded) {
                return false
            }
            return try {
                native.nativeIsLoaded()
            } catch (e: Exception) {
                Log.e(TAG, "Error checking nativeIsLoaded", e)
                false
            }
        }

    /**
     * SharedPreferences から設定値を読み込み、エンジン設定を再反映します。
     *
     * @param prefs アプリ共有設定オブジェクト
     */
    fun reloadPreferences(prefs: SharedPreferences?) {
        if (prefs == null) {
            return
        }
        val engine = prefs.getString(ZenzConfig.PREF_KEY_CONVERSION_ENGINE, null)
        enabled = if (engine != null) {
            ZenzConfig.ENGINE_ZENZ == engine
        } else {
            prefs.getBoolean(ZenzConfig.PREF_KEY_ZENZ_ENABLED, true)
        }
        config = ZenzConfig.fromPreferences(prefs)

        if (enabled) {
            val modelPath = config.modelPath
            if (modelPath.isNotEmpty() && File(modelPath).exists()) {
                initAsync(modelPath, config.threads, config.ctxSize, config.gpuLayers, null)
            } else {
                initFromAssetsAsync(
                    context,
                    ZenzConfig.DEFAULT_ASSET_MODEL_NAME,
                    config.threads,
                    config.ctxSize,
                    config.gpuLayers,
                    null
                )
            }
        } else {
            closeAsync()
        }
    }

    /**
     * assets 内の GGUF モデルを初期化・ロードします。
     *
     * @param context       コンテキスト
     * @param assetFileName assets内のモデルファイル名
     * @param nThreads      CPUスレッド数
     * @param nCtx          コンテキスト長
     * @param nGpuLayers    GPUレイヤー数
     * @param onComplete    完了時コールバック
     */
    fun initFromAssetsAsync(
        context: Context?,
        assetFileName: String?,
        nThreads: Int,
        nCtx: Int,
        nGpuLayers: Int,
        onComplete: Runnable? = null
    ) {
        if (!ZenzNative.isLibraryLoaded || context == null) {
            return
        }

        executor.execute {
            val modelPath = prepareModelFileFromAssets(context, assetFileName)
            if (modelPath != null) {
                if (isLoaded &&
                    modelPath == loadedModelPath &&
                    nThreads == loadedThreads &&
                    nCtx == loadedCtxSize &&
                    nGpuLayers == loadedGpuLayers
                ) {
                    Log.d(TAG, "Model already loaded. Skipping.")
                    if (onComplete != null) {
                        mainHandler.post(onComplete)
                    }
                    return@execute
                }

                val success = native.nativeInit(modelPath, nThreads, nCtx, nGpuLayers)
                if (success) {
                    loadedModelPath = modelPath
                    loadedThreads = nThreads
                    loadedCtxSize = nCtx
                    loadedGpuLayers = nGpuLayers
                    Log.i(TAG, "Successfully loaded GGUF model: $modelPath")
                } else {
                    loadedModelPath = ""
                    loadedThreads = -1
                    loadedCtxSize = -1
                    loadedGpuLayers = -1
                    Log.e(TAG, "Failed to load GGUF model: $modelPath")
                }
            } else {
                Log.e(TAG, "Failed to prepare model file from assets: $assetFileName")
            }

            lastPromptTokens = null
            if (onComplete != null) {
                mainHandler.post(onComplete)
            }
        }
    }

    /**
     * GGUF モデルを非同期スレッドでロード・初期化します。
     *
     * @param modelPath  GGUFモデルファイルの絶対パス
     * @param nThreads   CPUスレッド数
     * @param nCtx       コンテキスト長 (n_ctx)
     * @param nGpuLayers GPUオフロードレイヤー数
     * @param onComplete 完了時実行用Runnable
     */
    fun initAsync(
        modelPath: String,
        nThreads: Int,
        nCtx: Int,
        nGpuLayers: Int,
        onComplete: Runnable? = null
    ) {
        if (!ZenzNative.isLibraryLoaded) {
            return
        }
        executor.execute {
            if (isLoaded &&
                modelPath == loadedModelPath &&
                nThreads == loadedThreads &&
                nCtx == loadedCtxSize &&
                nGpuLayers == loadedGpuLayers
            ) {
                Log.d(TAG, "Model already loaded with same params. Skipping.")
                if (onComplete != null) {
                    mainHandler.post(onComplete)
                }
                return@execute
            }
            val file = File(modelPath)
            if (!file.exists() || !file.canRead()) {
                Log.e(TAG, "Model file inaccessible: $modelPath")
                if (onComplete != null) {
                    mainHandler.post(onComplete)
                }
                return@execute
            }
            val success = native.nativeInit(modelPath, nThreads, nCtx, nGpuLayers)
            if (success) {
                loadedModelPath = modelPath
                loadedThreads = nThreads
                loadedCtxSize = nCtx
                loadedGpuLayers = nGpuLayers
            } else {
                loadedModelPath = ""
                loadedThreads = -1
                loadedCtxSize = -1
                loadedGpuLayers = -1
            }
            lastPromptTokens = null
            if (onComplete != null) {
                mainHandler.post(onComplete)
            }
        }
    }

    /**
     * モデルおよびネイティブリソースを非同期でクローズ・解放します。
     */
    fun closeAsync() {
        if (!ZenzNative.isLibraryLoaded) {
            return
        }
        executor.execute {
            try {
                if (native.nativeIsLoaded()) {
                    native.nativeClose()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error closing native context", e)
            } finally {
                loadedModelPath = ""
                loadedThreads = -1
                loadedCtxSize = -1
                loadedGpuLayers = -1
                lastPromptTokens = null
            }
        }
    }

    /**
     * Zenz v3 特殊タグフォーマットに準拠したプロンプト文字列を生成します。
     *
     * @param reading      カタカナ変換前の入力読み
     * @param contextLeft  カーソル直前のテキスト（左文脈）
     * @param contextRight カーソル直後のテキスト（右文脈）
     * @return 成形されたプロンプト文字列
     */
    fun formatZenzV3Prompt(reading: String, contextLeft: String?, contextRight: String?): String {
        val katakana = toWideKatakana(reading)
        var cleanContext = ""
        if (!contextLeft.isNullOrBlank()) {
            cleanContext = contextLeft
                .replace(Regex("[\\r\\n\\t]"), "")
                .replace(Regex("^[a-zA-Z]+"), "")
                .trim()
        }
        val sb = StringBuilder()

        if (cleanContext.isNotEmpty()) {
            sb.append("\uEE02").append(cleanContext)
        }
        if (!contextRight.isNullOrBlank()) {
            val cleanRight = contextRight.replace(Regex("[\\r\\n\\t]"), "").trim()
            if (cleanRight.isNotEmpty()) {
                sb.append("\uEE07").append(cleanRight)
            }
        }
        sb.append("\uEE00").append(katakana)
        return sb.toString()
    }

    /**
     * 現在の設定（文脈使用フラグ）に合わせてプロンプトを成形します。
     *
     * @param reading     入力読み
     * @param contextLeft 左文脈
     * @return プロンプト文字列
     */
    fun formatPrompt(reading: String, contextLeft: String?): String {
        return if (config.useContext) {
            formatZenzV3Prompt(reading, contextLeft, "")
        } else {
            formatZenzV3Prompt(reading, "", "")
        }
    }

    /**
     * バックグラウンドスレッドで非同期にかな漢字変換を実行します。
     *
     * @param reading     入力読み
     * @param contextLeft 左文脈
     * @param listener    結果受領用リスナー
     */
    fun convertAsync(reading: String?, contextLeft: String?, listener: ZenzListener?) {
        if (!isEnabled || reading.isNullOrEmpty()) {
            listener?.onConversionComplete()
            return
        }

        executor.execute { convertSyncInternal(reading, contextLeft, listener) }
    }

    private fun containsStopToken(text: String?): Boolean {
        if (text.isNullOrEmpty()) {
            return false
        }
        for (c in text) {
            if (c in '\uEE00'..'\uEEFF' || c == '\uFFFD') {
                return true
            }
        }
        return false
    }

    private fun trimStopToken(text: String?): String {
        if (text.isNullOrEmpty()) {
            return ""
        }
        for (i in text.indices) {
            val c = text[i]
            if (c in '\uEE00'..'\uEEFF' || c == '\uFFFD') {
                return text.substring(0, i)
            }
        }
        return text
    }

    /**
     * バックグラウンドスレッドで実行されるストリーミング版・同期変換ロジックです。
     */
    private fun convertSyncInternal(reading: String, contextLeft: String?, listener: ZenzListener?) {
        try {
            val prompt = formatPrompt(reading, contextLeft)
            logPrompt(prompt)

            val maxTokens = config.maxTokens
            val promptTokens = preparePromptTokens(prompt, maxTokens) ?: return

            if (!evaluatePromptWithPrefixCache(promptTokens)) {
                return
            }

            val genStartPos = prepareGenerationStartPos(promptTokens.size)
            val addedSurfaces = generateBranchCandidates(reading, genStartPos, maxTokens, listener)

            native.nativeClearKvCacheAfter(promptTokens.size)

            // 最後にフォールバックの読み(ひらがな)とカタカナをリアルタイム送信
            emitFallbackCandidates(reading, addedSurfaces, listener)
        } catch (e: Exception) {
            Log.e(TAG, "Error during Zenz conversion", e)
            if (listener != null) {
                mainHandler.post { listener.onError(e) }
            }
        } finally {
            Log.i(TAG, "[ZENZ COMPLETE]")
            Log.i(TAG, "============================================================")
            if (listener != null) {
                mainHandler.post { listener.onConversionComplete() }
            }
        }
    }

    private fun logPrompt(prompt: String) {
        val visiblePrompt = formatVisibleText(prompt)
        Log.i(TAG, "==================== [ZENZ LLM TEXT SEND/RECV] ====================")
        Log.i(TAG, "[ZENZ PROMPT PROCESSED]:\n$visiblePrompt<U+EE01>")
        Log.i(TAG, "------------------------------------------------------------------")
    }

    private fun preparePromptTokens(prompt: String, maxTokens: Int): IntArray? {
        val promptTokens = native.nativeTokenize(prompt, true)
        if (promptTokens == null || promptTokens.isEmpty()) {
            lastPromptTokens = null
            return null
        }

        val nCtx = native.nativeGetCtxSize()
        if (promptTokens.size > nCtx - maxTokens - 1) {
            val newLen = maxOf(1, nCtx - maxTokens - 1)
            return promptTokens.copyOf(newLen)
        }
        return promptTokens
    }

    private fun evaluatePromptWithPrefixCache(promptTokens: IntArray): Boolean {
        var commonPrefixLen = 0
        val prevTokens = lastPromptTokens
        if (prevTokens != null) {
            val maxLen = minOf(prevTokens.size, promptTokens.size)
            while (commonPrefixLen < maxLen && prevTokens[commonPrefixLen] == promptTokens[commonPrefixLen]) {
                commonPrefixLen++
            }
        }

        if (commonPrefixLen > 0) {
            native.nativeClearKvCacheAfter(commonPrefixLen)
            val diffLen = promptTokens.size - commonPrefixLen
            if (diffLen > 0) {
                val diffTokens = promptTokens.copyOfRange(commonPrefixLen, promptTokens.size)
                if (!native.nativeEvalTokens(diffTokens, commonPrefixLen, diffLen)) {
                    lastPromptTokens = null
                    native.nativeClearKvCache()
                    if (!native.nativeEvalTokens(promptTokens, 0, promptTokens.size)) {
                        return false
                    }
                }
            }
        } else {
            native.nativeClearKvCache()
            if (!native.nativeEvalTokens(promptTokens, 0, promptTokens.size)) {
                lastPromptTokens = null
                return false
            }
        }

        lastPromptTokens = promptTokens
        return true
    }

    private fun prepareGenerationStartPos(promptLen: Int): Int {
        var outputStartTokens = native.nativeTokenize("\uEE01", false)
        if (outputStartTokens == null || outputStartTokens.isEmpty()) {
            outputStartTokens = native.nativeTokenize("\uEE01", true)
        }

        var outputStartLen = 0
        if (outputStartTokens != null && outputStartTokens.isNotEmpty()) {
            if (native.nativeEvalTokens(outputStartTokens, promptLen, outputStartTokens.size)) {
                outputStartLen = outputStartTokens.size
            }
        }

        return promptLen + outputStartLen
    }

    private fun generateBranchCandidates(
        reading: String,
        genStartPos: Int,
        maxTokens: Int,
        listener: ZenzListener?
    ): MutableSet<String> {
        val addedSurfaces = HashSet<String>()
        val maxCandidates = config.maxCandidates
        val topTokens = native.nativeSampleTopKTokens(maxCandidates)
        if (topTokens == null || topTokens.isEmpty()) {
            return addedSurfaces
        }

        val eosToken = native.nativeGetEosToken()
        for (branch in topTokens.indices) {
            val firstToken = topTokens[branch]
            if (firstToken < 0 || firstToken == eosToken) {
                continue
            }

            if (branch > 0) {
                native.nativeClearKvCacheAfter(genStartPos)
            }

            val rawText = generateSingleBranchText(firstToken, genStartPos, maxTokens, eosToken)
            val surfaceResult = sanitizeText(trimStopToken(rawText))
            if (surfaceResult.isEmpty()) {
                continue
            }

            if (addedSurfaces.add(surfaceResult)) {
                val zenzCandidate = ZenzCandidate(reading, surfaceResult)
                Log.i(TAG, "[ZENZ RECV RAW BRANCH $branch]: ${formatVisibleText(rawText)} => [SURFACE]: $surfaceResult")
                Log.i(TAG, "[ZENZ ALIGNMENT BRANCH $branch]: ${zenzCandidate.alignments}")

                postCandidate(listener, zenzCandidate)
            }
        }
        return addedSurfaces
    }

    private fun emitFallbackCandidates(
        reading: String?,
        addedSurfaces: MutableSet<String>,
        listener: ZenzListener?
    ) {
        if (reading.isNullOrEmpty()) {
            return
        }

        if (addedSurfaces.add(reading)) {
            postCandidate(listener, ZenzCandidate(reading, reading))
        }

        val katakana = toWideKatakana(reading)
        if (addedSurfaces.add(katakana)) {
            postCandidate(listener, ZenzCandidate(katakana, katakana))
        }
    }

    private fun postCandidate(listener: ZenzListener?, candidate: ZenzCandidate) {
        if (listener != null) {
            mainHandler.post { listener.onCandidateAvailable(candidate) }
        }
    }

    private fun generateSingleBranchText(
        firstToken: Int,
        genStartPos: Int,
        maxTokens: Int,
        eosToken: Int
    ): String {
        val outputStream = ByteArrayOutputStream()

        val firstBytes = native.nativeTokenToPiece(firstToken)
        if (firstBytes != null && firstBytes.isNotEmpty()) {
            outputStream.write(firstBytes, 0, firstBytes.size)
        }

        var currPos = genStartPos
        if (!native.nativeEvalTokens(intArrayOf(firstToken), currPos++, 1)) {
            return ""
        }

        val topK = config.topK
        val topP = config.topP
        val temp = config.temperature

        for (i in 1 until maxTokens) {
            val currToken = native.nativeSampleToken(temp, topK, topP)
            if (currToken < 0 || currToken == eosToken) {
                break
            }

            val pieceBytes = native.nativeTokenToPiece(currToken)
            if (pieceBytes != null && pieceBytes.isNotEmpty()) {
                outputStream.write(pieceBytes, 0, pieceBytes.size)

                val currentStr = outputStream.toString()
                if (containsStopToken(currentStr)) {
                    break
                }
            }
            if (!native.nativeEvalTokens(intArrayOf(currToken), currPos++, 1)) {
                break
            }
        }

        return outputStream.toString()
    }

    fun release() {
        if (ZenzNative.isLibraryLoaded) {
            try {
                if (native.nativeIsLoaded()) {
                    native.nativeClose()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error closing", e)
            } finally {
                loadedModelPath = ""
                loadedThreads = -1
                loadedCtxSize = -1
                loadedGpuLayers = -1
                lastPromptTokens = null
            }
        }
    }

    companion object {
        private const val TAG = "ZenzEngine"

        @JvmStatic
        val isLibraryLoaded: Boolean
            get() = ZenzNative.isLibraryLoaded

        /**
         * assets に同梱されたモデルファイルを内部ストレージに抽出・準備（初回のみ実行）します。
         *
         * @param context       コンテキスト
         * @param assetFileName assets内のモデルファイル名
         * @return 抽出準備されたモデルファイルの絶対パス (失敗時 null)
         */
        @JvmStatic
        fun prepareModelFileFromAssets(context: Context?, assetFileName: String?): String? {
            if (context == null || assetFileName.isNullOrEmpty()) {
                return null
            }

            val targetFile = File(context.filesDir, assetFileName)
            if (targetFile.exists() && targetFile.length() > 0) {
                return targetFile.absolutePath
            }

            return try {
                context.assets.open(assetFileName).use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(8192)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
                Log.i(TAG, "Successfully extracted asset model $assetFileName to ${targetFile.absolutePath}")
                targetFile.absolutePath
            } catch (e: Exception) {
                Log.e(TAG, "Error extracting asset model: $assetFileName", e)
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                null
            }
        }

        /**
         * プロンプトやレスポンスに含まれるUnicode文字コード 0xEE00 〜 0xEEFF (Private Use Area) を
         * 16進数値の可視テキストタグ文字列（例: <U+EE00>, <U+EE01> 等）に変換します。
         *
         * @param text 変換対象テキスト
         * @return 可視タグ化された文字列
         */
        @JvmStatic
        fun formatVisibleText(text: String?): String {
            if (text.isNullOrEmpty()) {
                return ""
            }

            val sb = StringBuilder()
            for (c in text) {
                if (c in '\uEE00'..'\uEEFF') {
                    sb.append(String.format(Locale.US, "<U+%04X>", c.code))
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        /**
         * 生成された文字列から特殊タグ（0xEE00〜0xEEFF）、置換文字(\uFFFD)、制御文字を完全に除去・無害化します。
         *
         * @param text クリーニング対象テキスト
         * @return 無害化されたクリーンな文字列
         */
        @JvmStatic
        fun sanitizeText(text: String?): String {
            if (text.isNullOrEmpty()) {
                return ""
            }

            val sb = StringBuilder()
            for (c in text) {
                // Zenz特殊タグ (0xEE00〜0xEEFF) を除外
                if (c in '\uEE00'..'\uEEFF') {
                    continue
                }

                // \uFFFD (文字化け/置換文字) を除外
                if (c == '\uFFFD') {
                    continue
                }

                // 非標準制御文字 (改行・タブ以外の0x00〜0x1F) を除外
                if (c.code < 0x20 && c != '\t' && c != '\n' && c != '\r') {
                    continue
                }

                sb.append(c)
            }

            return sb.toString().trim()
        }

        /**
         * ひらがなを対応する全角カタカナに変換します。
         *
         * @param ch 変換対象のひらがな
         * @return 対応するカタカナ。範囲外なら元の文字。
         */
        private fun toWideKatakana(ch: Char): Char {
            return if (ch in 'ぁ'..'ゖ') {
                (ch.code - 'ぁ'.code + 'ァ'.code).toChar()
            } else {
                ch
            }
        }

        /**
         * 文字列内のすべてのひらがなをカタカナに変換します。
         *
         * @param cs 変換対象の文字列
         * @return カタカナ変換後の文字列
         */
        private fun toWideKatakana(cs: CharSequence): String {
            val sb = StringBuilder(cs.length)
            for (i in 0 until cs.length) {
                sb.append(toWideKatakana(cs[i]))
            }
            return sb.toString()
        }
    }
}
