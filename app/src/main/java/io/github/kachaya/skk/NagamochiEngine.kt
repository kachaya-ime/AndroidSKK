package io.github.kachaya.skk

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.Executors

data class NagamochiCandidate(
    val surface: String,
    val reading: String,
    val isPrimary: Boolean = false
)

data class NagamochiConfig(
    val modelPath: String = "",
    val threads: Int = 4,
    val ctxSize: Int = 512,
    val maxTokens: Int = 16,
    val maxCandidates: Int = 3,
    val gpuLayers: Int = 0,
    val temperature: Float = 0.0f,
    val topP: Float = 0.90f,
    val topK: Int = 50,
    val useContext: Boolean = false
) {
    companion object {
        const val PREF_KEY_CONVERSION_ENGINE = "conversion_engine"
        const val ENGINE_VITERBI = "viterbi"
        const val ENGINE_NAGAMOCHI = "nagamochi"

        const val PREF_KEY_NAGAMOCHI_ENABLED = "nagamochi_enabled"
        const val PREF_KEY_NAGAMOCHI_MODEL_PATH = "nagamochi_model_path"
        const val PREF_KEY_NAGAMOCHI_THREADS = "nagamochi_threads"
        const val PREF_KEY_NAGAMOCHI_CTX_SIZE = "nagamochi_ctx_size"
        const val PREF_KEY_NAGAMOCHI_MAX_TOKENS = "nagamochi_max_tokens"
        const val PREF_KEY_NAGAMOCHI_MAX_CANDIDATES = "nagamochi_max_candidates"
        const val PREF_KEY_NAGAMOCHI_GPU_LAYERS = "nagamochi_gpu_layers"
        const val PREF_KEY_NAGAMOCHI_TEMPERATURE = "nagamochi_temperature"
        const val PREF_KEY_NAGAMOCHI_TOP_P = "nagamochi_top_p"
        const val PREF_KEY_NAGAMOCHI_TOP_K = "nagamochi_top_k"
        const val PREF_KEY_NAGAMOCHI_USE_CONTEXT = "nagamochi_use_context"

        const val DEFAULT_ASSET_MODEL_NAME = "model-Q5_K_M.gguf"

        /** 学習状態ファイル名（filesDir 直下）。 */
        const val STATE_FILE_NAME = "nagamochi_state.bin"

        /** 設定画面が学習状態ファイルを変更した際に更新するトークン。変更を検知して状態を再読込する。 */
        const val PREF_KEY_NAGAMOCHI_STATE_TOKEN = "nagamochi_state_token"

        fun fromPreferences(prefs: SharedPreferences?): NagamochiConfig {
            if (prefs == null) return NagamochiConfig()
            return NagamochiConfig(
                modelPath = prefs.getString(PREF_KEY_NAGAMOCHI_MODEL_PATH, "") ?: "",
                threads = parsePositiveInt(prefs.getString(PREF_KEY_NAGAMOCHI_THREADS, "4"), 4),
                ctxSize = parsePositiveInt(prefs.getString(PREF_KEY_NAGAMOCHI_CTX_SIZE, "512"), 512),
                maxTokens = parsePositiveInt(prefs.getString(PREF_KEY_NAGAMOCHI_MAX_TOKENS, "16"), 16),
                maxCandidates = parsePositiveInt(prefs.getString(PREF_KEY_NAGAMOCHI_MAX_CANDIDATES, "3"), 3),
                gpuLayers = parseIntSafely(prefs.getString(PREF_KEY_NAGAMOCHI_GPU_LAYERS, "0"), 0).coerceAtLeast(0),
                temperature = parseFloatSafely(prefs.getString(PREF_KEY_NAGAMOCHI_TEMPERATURE, "0.0"), 0.0f).coerceIn(0.0f, 2.0f),
                topP = parseFloatSafely(prefs.getString(PREF_KEY_NAGAMOCHI_TOP_P, "0.90"), 0.90f).coerceIn(0.0f, 1.0f),
                topK = parsePositiveInt(prefs.getString(PREF_KEY_NAGAMOCHI_TOP_K, "50"), 50),
                useContext = prefs.getBoolean(PREF_KEY_NAGAMOCHI_USE_CONTEXT, false)
            )
        }

        private fun parsePositiveInt(valueStr: String?, defaultVal: Int): Int {
            return parseIntSafely(valueStr, defaultVal).coerceAtLeast(1)
        }

        private fun parseIntSafely(valueStr: String?, defaultVal: Int): Int {
            if (valueStr.isNullOrEmpty()) return defaultVal
            return try {
                valueStr.toInt()
            } catch (_: NumberFormatException) {
                defaultVal
            }
        }

        private fun parseFloatSafely(valueStr: String?, defaultVal: Float): Float {
            if (valueStr.isNullOrEmpty()) return defaultVal
            return try {
                valueStr.toFloat()
            } catch (_: NumberFormatException) {
                defaultVal
            }
        }
    }
}

class NagamochiEngine(private val context: Context?) {
    private val native = NagamochiNative()
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    var config: NagamochiConfig = NagamochiConfig()
    var isEnabled: Boolean = false
        private set

    private var loadedModelPath = ""
    private var loadedThreads = 0
    private var loadedCtxSize = 0
    private var loadedGpuLayers = -1

    private var lastPromptTokens: IntArray? = null
    private var lastStateToken: String? = null

    val isLoaded: Boolean
        get() = native.nativeIsLoaded()

    fun reloadPreferences(prefs: SharedPreferences?) {
        if (prefs == null) {
            isEnabled = false
            return
        }
        val engine = prefs.getString(NagamochiConfig.PREF_KEY_CONVERSION_ENGINE, null)
        val isSelected = NagamochiConfig.ENGINE_NAGAMOCHI == engine ||
                prefs.getBoolean(NagamochiConfig.PREF_KEY_NAGAMOCHI_ENABLED, true)

        isEnabled = isSelected
        config = NagamochiConfig.fromPreferences(prefs)

        if (isEnabled) {
            val modelPath = config.modelPath
            if (modelPath.isNotEmpty() && File(modelPath).exists()) {
                initAsync(modelPath, config.threads, config.ctxSize, config.gpuLayers)
            } else {
                initFromAssetsAsync(
                    context,
                    NagamochiConfig.DEFAULT_ASSET_MODEL_NAME,
                    config.threads,
                    config.ctxSize,
                    config.gpuLayers
                )
            }
        } else {
            closeAsync()
        }

        val token = prefs.getString(NagamochiConfig.PREF_KEY_NAGAMOCHI_STATE_TOKEN, "")
        val previous = lastStateToken
        lastStateToken = token
        if (isEnabled && previous != null && previous != token) {
            reloadStateAsync()
        }
    }

    /** 保存済みの学習状態を破棄し、ファイルから再読込します（ファイルが無ければ初期状態）。 */
    private fun reloadStateAsync() {
        if (!NagamochiNative.isLibraryLoaded) return
        executor.execute {
            if (!native.nativeIsLoaded()) return@execute
            native.nativeClearKvCache()
            loadStateInternal()
            lastPromptTokens = null
        }
    }

    fun initFromAssetsAsync(
        context: Context?,
        assetFileName: String?,
        nThreads: Int,
        nCtx: Int,
        nGpuLayers: Int,
        onComplete: Runnable? = null
    ) {
        if (!NagamochiNative.isLibraryLoaded || context == null) return
        Log.i(TAG, "initFromAssetsAsync called for asset: $assetFileName")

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
                    onComplete?.let(mainHandler::post)
                    return@execute
                }

                Log.i(TAG, "Calling nativeInit for $modelPath (threads=$nThreads, ctx=$nCtx, gpu=$nGpuLayers)")
                if (native.nativeInit(modelPath, nThreads, nCtx, nGpuLayers)) {
                    loadedModelPath = modelPath
                    loadedThreads = nThreads
                    loadedCtxSize = nCtx
                    loadedGpuLayers = nGpuLayers
                    Log.i(TAG, "Successfully loaded Nagamochi RWKV-7 GGUF model: $modelPath")
                    loadStateInternal()
                } else {
                    resetLoadedState()
                    Log.e(TAG, "Failed to load Nagamochi GGUF model: $modelPath")
                }
            } else {
                Log.e(TAG, "Failed to prepare model file from assets: $assetFileName")
            }

            lastPromptTokens = null
            onComplete?.let(mainHandler::post)
        }
    }

    fun initAsync(
        modelPath: String,
        nThreads: Int,
        nCtx: Int,
        nGpuLayers: Int,
        onComplete: Runnable? = null
    ) {
        if (!NagamochiNative.isLibraryLoaded || modelPath.isEmpty()) return

        executor.execute {
            if (isLoaded &&
                modelPath == loadedModelPath &&
                nThreads == loadedThreads &&
                nCtx == loadedCtxSize &&
                nGpuLayers == loadedGpuLayers
            ) {
                Log.d(TAG, "Model already loaded. Skipping.")
                onComplete?.let(mainHandler::post)
                return@execute
            }

            if (native.nativeInit(modelPath, nThreads, nCtx, nGpuLayers)) {
                loadedModelPath = modelPath
                loadedThreads = nThreads
                loadedCtxSize = nCtx
                loadedGpuLayers = nGpuLayers
                Log.i(TAG, "Successfully loaded Nagamochi model: $modelPath")
            } else {
                resetLoadedState()
                Log.e(TAG, "Failed to load Nagamochi model: $modelPath")
            }
            lastPromptTokens = null
            onComplete?.let(mainHandler::post)
        }
    }

    fun closeAsync() {
        if (!NagamochiNative.isLibraryLoaded) return
        executor.execute {
            try {
                if (native.nativeIsLoaded()) {
                    native.nativeClose()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error closing native context", e)
            } finally {
                resetLoadedState()
                lastPromptTokens = null
            }
        }
    }

    private fun resetLoadedState() {
        loadedModelPath = ""
        loadedThreads = 0
        loadedCtxSize = 0
        loadedGpuLayers = -1
    }

    /**
     * ユーザーが確定したテキストを Nagamochi AI の Recurrent State (RS) に学習（記憶）させます。
     */
    fun commitTextAsync(text: String, onComplete: Runnable? = null) {
        if (!isEnabled || !isLoaded || text.isBlank()) {
            onComplete?.let { cb -> mainHandler.post(cb) }
            return
        }

        executor.execute {
            try {
                Log.i(TAG, "Learning confirmed text into Nagamochi State: '$text'")
                native.nativeCommitText(text)
                saveStateInternal()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to commit text into Nagamochi State", e)
            } finally {
                onComplete?.let { cb -> mainHandler.post(cb) }
            }
        }
    }

    private fun saveStateInternal() {
        context?.let { ctx ->
            val stateFile = File(ctx.filesDir, NagamochiConfig.STATE_FILE_NAME)
            native.nativeSaveState(stateFile.absolutePath)
        }
    }

    private fun loadStateInternal() {
        context?.let { ctx ->
            val stateFile = File(ctx.filesDir, NagamochiConfig.STATE_FILE_NAME)
            if (stateFile.exists() && stateFile.length() > 0) {
                if (native.nativeLoadState(stateFile.absolutePath)) {
                    Log.i(TAG, "Successfully loaded Nagamochi Recurrent State from ${stateFile.name}")
                }
            }
        }
    }

    fun startConversionAsync(
        reading: String,
        contextLeft: String?,
        contextRight: String? = null,
        onCandidateAvailable: ((NagamochiCandidate) -> Unit)? = null,
        onConversionComplete: (() -> Unit)? = null,
        onError: ((Throwable) -> Unit)? = null
    ) {
        if (!isEnabled || !isLoaded || reading.isEmpty()) {
            onConversionComplete?.let { cb -> mainHandler.post { cb() } }
            return
        }

        executor.execute {
            convertInternal(reading, contextLeft, contextRight, onCandidateAvailable, onConversionComplete, onError)
        }
    }

    private fun convertInternal(
        reading: String,
        contextLeft: String?,
        contextRight: String?,
        onCandidateAvailable: ((NagamochiCandidate) -> Unit)?,
        onConversionComplete: (() -> Unit)?,
        onError: ((Throwable) -> Unit)?
    ) {
        val startTime = SystemClock.uptimeMillis()
        try {
            val prompt = formatPrompt(reading, contextLeft, contextRight)
            logPrompt(prompt)

            val maxTokens = config.maxTokens
            val promptTokens = preparePromptTokens(prompt, maxTokens) ?: return

            val addedSurfaces = generateCandidates(reading, promptTokens, maxTokens, onCandidateAvailable)

            emitFallbackCandidates(reading, addedSurfaces, onCandidateAvailable)
            Log.i(TAG, "[NAGAMOCHI CANDIDATES] reading='$reading', candidates=${addedSurfaces.toList()}")
        } catch (e: Exception) {
            Log.e(TAG, "Error during Nagamochi conversion", e)
            onError?.let { cb -> mainHandler.post { cb(e) } }
        } finally {
            val elapsed = SystemClock.uptimeMillis() - startTime
            Log.i(TAG, "[NAGAMOCHI COMPLETE] (took ${elapsed} ms)")
            onConversionComplete?.let { cb -> mainHandler.post { cb() } }
        }
    }

    fun formatPrompt(reading: String, contextLeft: String?, contextRight: String? = null): String {
        val katakana = toWideKatakana(reading)
        val cleanContext = if (!contextLeft.isNullOrBlank()) {
            contextLeft
                .replace(CONTROL_WHITESPACE_REGEX, "")
                .replace(LEADING_ASCII_REGEX, "")
                .trim()
        } else {
            ""
        }

        return buildString {
            if (cleanContext.isNotEmpty()) {
                append("\uEE02").append(cleanContext)
            }
            if (!contextRight.isNullOrBlank()) {
                val cleanRight = contextRight.replace(CONTROL_WHITESPACE_REGEX, "").trim()
                if (cleanRight.isNotEmpty()) {
                    append("\uEE07").append(cleanRight)
                }
            }
            append("\uEE00").append(katakana).append("\uEE01")
        }
    }

    private fun logPrompt(prompt: String) {
        val visiblePrompt = formatVisibleText(prompt)
        Log.i(TAG, "[NAGAMOCHI PROMPT]: $visiblePrompt")
    }

    private fun preparePromptTokens(prompt: String, maxTokens: Int): IntArray? {
        val promptTokens = native.nativeTokenize(prompt, true)
        if (promptTokens == null || promptTokens.isEmpty()) {
            lastPromptTokens = null
            return null
        }

        val nCtx = native.nativeGetCtxSize()
        if (promptTokens.size > nCtx - maxTokens - 1) {
            val newLen = (nCtx - maxTokens - 1).coerceAtLeast(1)
            return promptTokens.copyOf(newLen)
        }
        return promptTokens
    }

    private fun generateCandidates(
        reading: String,
        promptTokens: IntArray,
        maxTokens: Int,
        onCandidateAvailable: ((NagamochiCandidate) -> Unit)?
    ): MutableSet<String> {
        val addedSurfaces = mutableSetOf<String>()
        val eosToken = native.nativeGetEosToken()

        native.nativeClearKvCache()
        if (native.nativeEvalTokens(promptTokens, 0, promptTokens.size)) {
            val genStartPos = promptTokens.size
            val primarySurface = generateCandidateBranch(genStartPos, maxTokens, eosToken, config.temperature)

            if (primarySurface.isNotEmpty()) {
                addedSurfaces.add(primarySurface)
                val candidate = NagamochiCandidate(primarySurface, reading, isPrimary = true)
                onCandidateAvailable?.let { cb -> mainHandler.post { cb(candidate) } }
            }
        }

        return addedSurfaces
    }

    private fun generateCandidateBranch(
        startPos: Int,
        maxTokens: Int,
        eosToken: Int,
        temperature: Float
    ): String {
        val bytes = mutableListOf<Byte>()

        for (step in 0 until maxTokens) {
            val nextToken = native.nativeSampleToken(temperature, config.topK, config.topP)
            if (nextToken < 0 || nextToken == eosToken) break

            val piece = native.nativeTokenToPiece(nextToken)
            if (piece != null && piece.isNotEmpty()) {
                for (b in piece) bytes.add(b)
            }

            if (!native.nativeEvalTokens(intArrayOf(nextToken), startPos + step, 1)) {
                break
            }
        }

        val rawGeneratedText = String(bytes.toByteArray(), StandardCharsets.UTF_8)
        val sanitized = sanitizeText(rawGeneratedText)
        Log.i(TAG, "Generated AI candidate (temp=$temperature): '$sanitized' (raw: '$rawGeneratedText')")
        return sanitized
    }

    private fun emitFallbackCandidates(
        reading: String,
        addedSurfaces: MutableSet<String>,
        onCandidateAvailable: ((NagamochiCandidate) -> Unit)?
    ) {
        if (!addedSurfaces.contains(reading)) {
            addedSurfaces.add(reading)
            val hiraganaCand = NagamochiCandidate(reading, reading, isPrimary = false)
            onCandidateAvailable?.let { cb -> mainHandler.post { cb(hiraganaCand) } }
        }

        val katakana = toWideKatakana(reading)
        if (!addedSurfaces.contains(katakana)) {
            addedSurfaces.add(katakana)
            val katakanaCand = NagamochiCandidate(katakana, reading, isPrimary = false)
            onCandidateAvailable?.let { cb -> mainHandler.post { cb(katakanaCand) } }
        }
    }

    companion object {
        private const val TAG = "NagamochiEngine"
        private val CONTROL_WHITESPACE_REGEX = Regex("[\\r\\n\\t]")
        private val LEADING_ASCII_REGEX = Regex("^[a-zA-Z]+")

        fun prepareModelFileFromAssets(context: Context?, assetFileName: String?): String? {
            if (context == null || assetFileName.isNullOrEmpty()) return null

            val targetFile = File(context.filesDir, assetFileName)
            if (targetFile.exists() && targetFile.length() > 0) {
                return targetFile.absolutePath
            }

            return try {
                context.assets.open(assetFileName).use { input ->
                    FileOutputStream(targetFile).use { output ->
                        input.copyTo(output, bufferSize = 8192)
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

        fun formatVisibleText(text: String?): String {
            if (text.isNullOrEmpty()) return ""
            return buildString {
                for (c in text) {
                    if (c in '\uEE00'..'\uEEFF') {
                        append(String.format(Locale.US, "<U+%04X>", c.code))
                    } else {
                        append(c)
                    }
                }
            }
        }

        fun sanitizeText(text: String?): String {
            if (text.isNullOrEmpty()) return ""
            return buildString {
                for (c in text) {
                    if (c in '\uEE00'..'\uEEFF') continue
                    if (c == '\uFFFD') continue
                    if (c.code < 0x20 && c != '\t' && c != '\n' && c != '\r') continue
                    append(c)
                }
            }.trim()
        }

        private fun toWideKatakana(ch: Char): Char =
            if (ch in 'ぁ'..'ゖ') (ch.code - 'ぁ'.code + 'ァ'.code).toChar() else ch

        private fun toWideKatakana(cs: CharSequence): String = buildString(cs.length) {
            for (c in cs) {
                append(toWideKatakana(c))
            }
        }
    }
}

class NagamochiCoordinator(
    private val context: Context?,
    private val onCandidateReceived: (Candidate) -> Unit,
    private val onConversionCompleted: () -> Unit
) {
    val nagamochiEngine: NagamochiEngine = NagamochiEngine(context)

    fun reloadPreferences(prefs: SharedPreferences?) {
        nagamochiEngine.reloadPreferences(prefs)
    }

    fun commitText(text: String) {
        nagamochiEngine.commitTextAsync(text)
    }

    fun startConversion(reading: String, leftContext: String?) {
        if (!nagamochiEngine.isEnabled || !nagamochiEngine.isLoaded) {
            onConversionCompleted()
            return
        }

        nagamochiEngine.startConversionAsync(
            reading = reading,
            contextLeft = leftContext,
            onCandidateAvailable = { nagamochiCand ->
                val cand = Candidate(
                    rawCandidate = nagamochiCand.reading,
                    candidate = nagamochiCand.surface,
                    annotation = "AI"
                )
                onCandidateReceived(cand)
            },
            onConversionComplete = {
                onConversionCompleted()
            }
        )
    }
}
