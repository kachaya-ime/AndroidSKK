package io.github.kachaya.ime.zenz;

import android.content.SharedPreferences;

import java.util.Objects;

/**
 * Zenz かな漢字変換エンジンの動作パラメータや設定値を保持する不変設定クラスです。
 */
public class ZenzConfig {
    public static final String PREF_KEY_CONVERSION_ENGINE = "conversion_engine";
    public static final String ENGINE_VITERBI = "viterbi";
    public static final String ENGINE_ZENZ = "zenz";

    public static final String PREF_KEY_ZENZ_ENABLED = "zenz_enabled";
    public static final String PREF_KEY_ZENZ_MODEL_PATH = "zenz_model_path";
    public static final String PREF_KEY_ZENZ_THREADS = "zenz_threads";
    public static final String PREF_KEY_ZENZ_CTX_SIZE = "zenz_ctx_size";
    public static final String PREF_KEY_ZENZ_MAX_TOKENS = "zenz_max_tokens";
    public static final String PREF_KEY_ZENZ_MAX_CANDIDATES = "zenz_max_candidates";
    public static final String PREF_KEY_ZENZ_GPU_LAYERS = "zenz_gpu_layers";
    public static final String PREF_KEY_ZENZ_TEMPERATURE = "zenz_temperature";
    public static final String PREF_KEY_ZENZ_TOP_P = "zenz_top_p";
    public static final String PREF_KEY_ZENZ_TOP_K = "zenz_top_k";
    public static final String PREF_KEY_ZENZ_USE_CONTEXT = "zenz_use_context";

    public static final String DEFAULT_ASSET_MODEL_NAME = "zenz-v3.2-xsmall.gguf";

    private final String modelPath;
    private final int threads;
    private final int ctxSize;
    private final int maxTokens;
    private final int maxCandidates;
    private final int gpuLayers;
    private final float temperature;
    private final float topP;
    private final int topK;
    private final boolean useContext;

    private ZenzConfig(Builder builder) {
        this.modelPath = builder.modelPath;
        this.threads = builder.threads;
        this.ctxSize = builder.ctxSize;
        this.maxTokens = builder.maxTokens;
        this.maxCandidates = builder.maxCandidates;
        this.gpuLayers = builder.gpuLayers;
        this.temperature = builder.temperature;
        this.topP = builder.topP;
        this.topK = builder.topK;
        this.useContext = builder.useContext;
    }

    public String getModelPath() {
        return modelPath;
    }

    public int getThreads() {
        return threads;
    }

    public int getCtxSize() {
        return ctxSize;
    }

    public int getMaxTokens() {
        return maxTokens;
    }

    public int getMaxCandidates() {
        return maxCandidates;
    }

    public int getGpuLayers() {
        return gpuLayers;
    }

    public float getTemperature() {
        return temperature;
    }

    public float getTopP() {
        return topP;
    }

    public int getTopK() {
        return topK;
    }

    public boolean isUseContext() {
        return useContext;
    }

    /**
     * SharedPreferences からキーを読み込んで ZenzConfig インスタンスを構築します。
     *
     * @param prefs SharedPreferences オブジェクト
     * @return 読み込んだ設定値で構築された ZenzConfig
     */
    public static ZenzConfig fromPreferences(SharedPreferences prefs) {
        if (prefs == null) {
            return new Builder().build();
        }
        Builder builder = new Builder();
        builder.modelPath(prefs.getString(PREF_KEY_ZENZ_MODEL_PATH, ""));
        builder.threads(parseIntSafely(prefs.getString(PREF_KEY_ZENZ_THREADS, "4"), 4));
        builder.ctxSize(parseIntSafely(prefs.getString(PREF_KEY_ZENZ_CTX_SIZE, "512"), 512));
        builder.maxTokens(parseIntSafely(prefs.getString(PREF_KEY_ZENZ_MAX_TOKENS, "16"), 16));
        builder.maxCandidates(parseIntSafely(prefs.getString(PREF_KEY_ZENZ_MAX_CANDIDATES, "3"), 3));
        builder.gpuLayers(parseIntSafely(prefs.getString(PREF_KEY_ZENZ_GPU_LAYERS, "0"), 0));
        builder.temperature(parseFloatSafely(prefs.getString(PREF_KEY_ZENZ_TEMPERATURE, "0.0"), 0.0f));
        builder.topP(parseFloatSafely(prefs.getString(PREF_KEY_ZENZ_TOP_P, "0.90"), 0.90f));
        builder.topK(parseIntSafely(prefs.getString(PREF_KEY_ZENZ_TOP_K, "50"), 50));
        builder.useContext(prefs.getBoolean(PREF_KEY_ZENZ_USE_CONTEXT, false));
        return builder.build();
    }

    private static int parseIntSafely(String val, int defaultVal) {
        try {
            return Integer.parseInt(val);
        } catch (Exception e) {
            return defaultVal;
        }
    }

    private static float parseFloatSafely(String val, float defaultVal) {
        try {
            return Float.parseFloat(val);
        } catch (Exception e) {
            return defaultVal;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ZenzConfig that = (ZenzConfig) o;
        return threads == that.threads &&
               ctxSize == that.ctxSize &&
               maxTokens == that.maxTokens &&
               maxCandidates == that.maxCandidates &&
               gpuLayers == that.gpuLayers &&
               Float.compare(that.temperature, temperature) == 0 &&
               Float.compare(that.topP, topP) == 0 &&
               topK == that.topK &&
               useContext == that.useContext &&
               Objects.equals(modelPath, that.modelPath);
    }

    @Override
    public int hashCode() {
        return Objects.hash(modelPath, threads, ctxSize, maxTokens, maxCandidates, gpuLayers, temperature, topP, topK, useContext);
    }

    @Override
    public String toString() {
        return "ZenzConfig{" +
               "modelPath='" + modelPath + '\'' +
               ", threads=" + threads +
               ", ctxSize=" + ctxSize +
               ", maxTokens=" + maxTokens +
               ", maxCandidates=" + maxCandidates +
               ", gpuLayers=" + gpuLayers +
               ", temperature=" + temperature +
               ", topP=" + topP +
               ", topK=" + topK +
               ", useContext=" + useContext +
               '}';
    }

    /**
     * ZenzConfig を構築するための Builder クラスです。
     */
    public static class Builder {
        private String modelPath = "";
        private int threads = 4;
        private int ctxSize = 512;
        private int maxTokens = 16;
        private int maxCandidates = 3;
        private int gpuLayers = 0;
        private float temperature = 0.0f;
        private float topP = 0.90f;
        private int topK = 50;
        private boolean useContext = false;

        public Builder() {
        }

        public Builder(ZenzConfig copy) {
            if (copy != null) {
                this.modelPath = copy.modelPath;
                this.threads = copy.threads;
                this.ctxSize = copy.ctxSize;
                this.maxTokens = copy.maxTokens;
                this.maxCandidates = copy.maxCandidates;
                this.gpuLayers = copy.gpuLayers;
                this.temperature = copy.temperature;
                this.topP = copy.topP;
                this.topK = copy.topK;
                this.useContext = copy.useContext;
            }
        }

        public Builder modelPath(String modelPath) {
            this.modelPath = modelPath != null ? modelPath : "";
            return this;
        }

        public Builder threads(int threads) {
            this.threads = threads > 0 ? threads : 4;
            return this;
        }

        public Builder ctxSize(int ctxSize) {
            this.ctxSize = ctxSize > 0 ? ctxSize : 512;
            return this;
        }

        public Builder maxTokens(int maxTokens) {
            this.maxTokens = maxTokens > 0 ? maxTokens : 16;
            return this;
        }

        public Builder maxCandidates(int maxCandidates) {
            this.maxCandidates = maxCandidates > 0 ? maxCandidates : 3;
            return this;
        }

        public Builder gpuLayers(int gpuLayers) {
            this.gpuLayers = Math.max(0, gpuLayers);
            return this;
        }

        public Builder temperature(float temperature) {
            this.temperature = Math.max(0.0f, temperature);
            return this;
        }

        public Builder topP(float topP) {
            this.topP = topP;
            return this;
        }

        public Builder topK(int topK) {
            this.topK = topK;
            return this;
        }

        public Builder useContext(boolean useContext) {
            this.useContext = useContext;
            return this;
        }

        public ZenzConfig build() {
            return new ZenzConfig(this);
        }
    }
}
