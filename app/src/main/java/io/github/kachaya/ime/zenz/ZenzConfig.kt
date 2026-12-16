package io.github.kachaya.ime.zenz

import android.content.SharedPreferences

/**
 * Zenz かな漢字変換エンジンの動作パラメータや設定値を保持する不変設定クラスです。
 */
data class ZenzConfig(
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

    /**
     * ZenzConfig を構築するための Builder クラスです。
     */
    class Builder(copy: ZenzConfig? = null) {
        private var modelPath: String = copy?.modelPath ?: ""
        private var threads: Int = copy?.threads ?: 4
        private var ctxSize: Int = copy?.ctxSize ?: 512
        private var maxTokens: Int = copy?.maxTokens ?: 16
        private var maxCandidates: Int = copy?.maxCandidates ?: 3
        private var gpuLayers: Int = copy?.gpuLayers ?: 0
        private var temperature: Float = copy?.temperature ?: 0.0f
        private var topP: Float = copy?.topP ?: 0.90f
        private var topK: Int = copy?.topK ?: 50
        private var useContext: Boolean = copy?.useContext ?: false

        fun modelPath(modelPath: String?): Builder = apply {
            this.modelPath = modelPath ?: ""
        }

        fun threads(threads: Int): Builder = apply {
            this.threads = if (threads > 0) threads else 4
        }

        fun ctxSize(ctxSize: Int): Builder = apply {
            this.ctxSize = if (ctxSize > 0) ctxSize else 512
        }

        fun maxTokens(maxTokens: Int): Builder = apply {
            this.maxTokens = if (maxTokens > 0) maxTokens else 16
        }

        fun maxCandidates(maxCandidates: Int): Builder = apply {
            this.maxCandidates = if (maxCandidates > 0) maxCandidates else 3
        }

        fun gpuLayers(gpuLayers: Int): Builder = apply {
            this.gpuLayers = maxOf(0, gpuLayers)
        }

        fun temperature(temperature: Float): Builder = apply {
            this.temperature = maxOf(0.0f, temperature)
        }

        fun topP(topP: Float): Builder = apply {
            this.topP = topP
        }

        fun topK(topK: Int): Builder = apply {
            this.topK = topK
        }

        fun useContext(useContext: Boolean): Builder = apply {
            this.useContext = useContext
        }

        fun build(): ZenzConfig = ZenzConfig(
            modelPath = modelPath,
            threads = threads,
            ctxSize = ctxSize,
            maxTokens = maxTokens,
            maxCandidates = maxCandidates,
            gpuLayers = gpuLayers,
            temperature = temperature,
            topP = topP,
            topK = topK,
            useContext = useContext
        )
    }

    companion object {
        const val PREF_KEY_CONVERSION_ENGINE = "conversion_engine"
        const val ENGINE_VITERBI = "viterbi"
        const val ENGINE_ZENZ = "zenz"

        const val PREF_KEY_ZENZ_ENABLED = "zenz_enabled"
        const val PREF_KEY_ZENZ_MODEL_PATH = "zenz_model_path"
        const val PREF_KEY_ZENZ_THREADS = "zenz_threads"
        const val PREF_KEY_ZENZ_CTX_SIZE = "zenz_ctx_size"
        const val PREF_KEY_ZENZ_MAX_TOKENS = "zenz_max_tokens"
        const val PREF_KEY_ZENZ_MAX_CANDIDATES = "zenz_max_candidates"
        const val PREF_KEY_ZENZ_GPU_LAYERS = "zenz_gpu_layers"
        const val PREF_KEY_ZENZ_TEMPERATURE = "zenz_temperature"
        const val PREF_KEY_ZENZ_TOP_P = "zenz_top_p"
        const val PREF_KEY_ZENZ_TOP_K = "zenz_top_k"
        const val PREF_KEY_ZENZ_USE_CONTEXT = "zenz_use_context"

        const val DEFAULT_ASSET_MODEL_NAME = "zenz-v3.2-xsmall.gguf"

        /**
         * SharedPreferences からキーを読み込んで ZenzConfig インスタンスを構築します。
         *
         * @param prefs SharedPreferences オブジェクト
         * @return 読み込んだ設定値で構築された ZenzConfig
         */
        @JvmStatic
        fun fromPreferences(prefs: SharedPreferences?): ZenzConfig {
            if (prefs == null) {
                return Builder().build()
            }
            return Builder()
                .modelPath(prefs.getString(PREF_KEY_ZENZ_MODEL_PATH, ""))
                .threads(parseIntSafely(prefs.getString(PREF_KEY_ZENZ_THREADS, "4"), 4))
                .ctxSize(parseIntSafely(prefs.getString(PREF_KEY_ZENZ_CTX_SIZE, "512"), 512))
                .maxTokens(parseIntSafely(prefs.getString(PREF_KEY_ZENZ_MAX_TOKENS, "16"), 16))
                .maxCandidates(parseIntSafely(prefs.getString(PREF_KEY_ZENZ_MAX_CANDIDATES, "3"), 3))
                .gpuLayers(parseIntSafely(prefs.getString(PREF_KEY_ZENZ_GPU_LAYERS, "0"), 0))
                .temperature(parseFloatSafely(prefs.getString(PREF_KEY_ZENZ_TEMPERATURE, "0.0"), 0.0f))
                .topP(parseFloatSafely(prefs.getString(PREF_KEY_ZENZ_TOP_P, "0.90"), 0.90f))
                .topK(parseIntSafely(prefs.getString(PREF_KEY_ZENZ_TOP_K, "50"), 50))
                .useContext(prefs.getBoolean(PREF_KEY_ZENZ_USE_CONTEXT, false))
                .build()
        }

        private fun parseIntSafely(value: String?, defaultVal: Int): Int {
            return value?.toIntOrNull() ?: defaultVal
        }

        private fun parseFloatSafely(value: String?, defaultVal: Float): Float {
            return value?.toFloatOrNull() ?: defaultVal
        }
    }
}
