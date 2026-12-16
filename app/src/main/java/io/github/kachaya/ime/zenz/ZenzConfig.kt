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
        fun fromPreferences(prefs: SharedPreferences?): ZenzConfig {
            if (prefs == null) return ZenzConfig()
            return ZenzConfig(
                modelPath = prefs.getString(PREF_KEY_ZENZ_MODEL_PATH, "") ?: "",
                threads = parsePositiveInt(prefs.getString(PREF_KEY_ZENZ_THREADS, "4"), 4),
                ctxSize = parsePositiveInt(prefs.getString(PREF_KEY_ZENZ_CTX_SIZE, "512"), 512),
                maxTokens = parsePositiveInt(prefs.getString(PREF_KEY_ZENZ_MAX_TOKENS, "16"), 16),
                maxCandidates = parsePositiveInt(prefs.getString(PREF_KEY_ZENZ_MAX_CANDIDATES, "3"), 3),
                gpuLayers = parseIntSafely(prefs.getString(PREF_KEY_ZENZ_GPU_LAYERS, "0"), 0).coerceAtLeast(0),
                temperature = parseFloatSafely(prefs.getString(PREF_KEY_ZENZ_TEMPERATURE, "0.0"), 0.0f).coerceAtLeast(0.0f),
                topP = parseFloatSafely(prefs.getString(PREF_KEY_ZENZ_TOP_P, "0.90"), 0.90f),
                topK = parseIntSafely(prefs.getString(PREF_KEY_ZENZ_TOP_K, "50"), 50),
                useContext = prefs.getBoolean(PREF_KEY_ZENZ_USE_CONTEXT, false)
            )
        }

        private fun parsePositiveInt(value: String?, defaultVal: Int): Int =
            parseIntSafely(value, defaultVal).takeIf { it > 0 } ?: defaultVal

        private fun parseIntSafely(value: String?, defaultVal: Int): Int =
            value?.toIntOrNull() ?: defaultVal

        private fun parseFloatSafely(value: String?, defaultVal: Float): Float =
            value?.toFloatOrNull() ?: defaultVal
    }
}
