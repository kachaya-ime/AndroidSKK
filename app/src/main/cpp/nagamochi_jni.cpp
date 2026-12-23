/**
 * @file nagamochi_jni.cpp
 * @brief RWKV-7 (Nagamochi) かな漢字変換モデル用の JNI ネイティブブリッジ実装です。
 */

#include <jni.h>
#include <string>
#include <vector>
#include <memory>
#include <mutex>
#include <cerrno>
#include <cstring>
#include <cstdio>
#include <exception>
#include <algorithm>
#include <android/log.h>
#include "llama.h"

static void nagamochi_llama_log_callback(enum ggml_log_level level, const char *text, void * /* user_data */) {
    if (!text || text[0] == '\0') {
        return;
    }
    if (strcmp(text, ".") == 0 || strcmp(text, ".\n") == 0 || strcmp(text, "\n") == 0) {
        return;
    }

    int android_level = ANDROID_LOG_INFO;
    if (level == GGML_LOG_LEVEL_ERROR) {
        android_level = ANDROID_LOG_ERROR;
    } else if (level == GGML_LOG_LEVEL_WARN) {
        android_level = ANDROID_LOG_WARN;
    } else if (level == GGML_LOG_LEVEL_DEBUG) {
        android_level = ANDROID_LOG_DEBUG;
    }

    __android_log_print(android_level, "NagamochiCPP", "%s", text);
}

struct NagamochiContext {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    std::mutex mtx;
};

static NagamochiContext g_nagamochi;

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    llama_backend_init();
    llama_log_set(nagamochi_llama_log_callback, nullptr);
    return JNI_VERSION_1_6;
}

JNIEXPORT void JNI_OnUnload(JavaVM *vm, void *reserved) {
    llama_backend_free();
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeInit(
        JNIEnv *env, jobject /* this */, jstring jmodelPath, jint nThreads, jint nCtx, jint nGpuLayers) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    try {
        if (g_nagamochi.ctx) {
            llama_free(g_nagamochi.ctx);
            g_nagamochi.ctx = nullptr;
        }
        if (g_nagamochi.model) {
            llama_model_free(g_nagamochi.model);
            g_nagamochi.model = nullptr;
        }
        if (!jmodelPath) {
            return JNI_FALSE;
        }

        const char *model_path = env->GetStringUTFChars(jmodelPath, nullptr);
        if (!model_path) {
            return JNI_FALSE;
        }

        FILE *f = fopen(model_path, "rb");
        if (!f) {
            env->ReleaseStringUTFChars(jmodelPath, model_path);
            return JNI_FALSE;
        }
        fclose(f);

        llama_model_params model_params = llama_model_default_params();
        model_params.n_gpu_layers = nGpuLayers;
        g_nagamochi.model = llama_model_load_from_file(model_path, model_params);
        env->ReleaseStringUTFChars(jmodelPath, model_path);

        if (!g_nagamochi.model) {
            return JNI_FALSE;
        }

        llama_context_params ctx_params = llama_context_default_params();
        ctx_params.n_ctx = nCtx > 0 ? nCtx : 512;
        ctx_params.n_threads = nThreads > 0 ? nThreads : 4;
        ctx_params.n_threads_batch = ctx_params.n_threads;

        g_nagamochi.ctx = llama_init_from_model(g_nagamochi.model, ctx_params);
        if (!g_nagamochi.ctx) {
            llama_model_free(g_nagamochi.model);
            g_nagamochi.model = nullptr;
            return JNI_FALSE;
        }
        return JNI_TRUE;
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeIsLoaded(JNIEnv *env, jobject /* this */) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    return (g_nagamochi.model != nullptr && g_nagamochi.ctx != nullptr) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeClose(JNIEnv *env, jobject /* this */) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (g_nagamochi.ctx) {
        llama_free(g_nagamochi.ctx);
        g_nagamochi.ctx = nullptr;
    }
    if (g_nagamochi.model) {
        llama_model_free(g_nagamochi.model);
        g_nagamochi.model = nullptr;
    }
}

JNIEXPORT jintArray JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeTokenize(
        JNIEnv *env, jobject /* this */, jstring jtext, jboolean parseSpecial) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (!g_nagamochi.model || !jtext) {
        return nullptr;
    }

    const char *text_str = env->GetStringUTFChars(jtext, nullptr);
    if (!text_str) {
        return nullptr;
    }
    std::string text(text_str);
    env->ReleaseStringUTFChars(jtext, text_str);

    if (text.empty()) {
        return env->NewIntArray(0);
    }

    const llama_vocab *vocab = llama_model_get_vocab(g_nagamochi.model);
    if (!vocab) {
        return env->NewIntArray(0);
    }

    int n_tokens = -llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.length()), nullptr, 0, false, parseSpecial);
    if (n_tokens <= 0) {
        return env->NewIntArray(0);
    }

    jintArray result = env->NewIntArray(n_tokens);
    if (!result) {
        return nullptr;
    }

    jint *java_tokens = env->GetIntArrayElements(result, nullptr);
    if (!java_tokens) {
        return nullptr;
    }

    llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.length()), reinterpret_cast<llama_token *>(java_tokens), n_tokens, false, parseSpecial);
    env->ReleaseIntArrayElements(result, java_tokens, 0);

    return result;
}

JNIEXPORT jint JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeGetCtxSize(JNIEnv *env, jobject /* this */) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (g_nagamochi.ctx) {
        return static_cast<jint>(llama_n_ctx(g_nagamochi.ctx));
    }
    return 0;
}

JNIEXPORT void JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeClearKvCache(JNIEnv *env, jobject /* this */) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (g_nagamochi.ctx) {
        llama_memory_t mem = llama_get_memory(g_nagamochi.ctx);
        if (mem) {
            llama_memory_clear(mem, true);
        }
    }
}

JNIEXPORT void JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeClearKvCacheAfter(JNIEnv *env, jobject /* this */, jint pos) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (g_nagamochi.ctx) {
        llama_memory_t mem = llama_get_memory(g_nagamochi.ctx);
        if (mem) {
            llama_memory_seq_rm(mem, 0, pos, -1);
        }
    }
}

JNIEXPORT jboolean JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeEvalTokens(
        JNIEnv *env, jobject /* this */, jintArray jtokens, jint startPos, jint nTokens) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (!g_nagamochi.ctx || !jtokens || nTokens <= 0) {
        return JNI_FALSE;
    }

    jint *tokens = env->GetIntArrayElements(jtokens, nullptr);
    if (!tokens) {
        return JNI_FALSE;
    }

    llama_batch batch = llama_batch_init(nTokens, 0, 1);

    for (int i = 0; i < nTokens; ++i) {
        batch.token[i] = tokens[i];
        batch.pos[i] = startPos + i;
        batch.n_seq_id[i] = 1;

        if (batch.seq_id && batch.seq_id[i]) {
            batch.seq_id[i][0] = 0;
        }

        batch.logits[i] = (i == nTokens - 1);
    }
    batch.n_tokens = nTokens;

    int ret = llama_decode(g_nagamochi.ctx, batch);

    llama_batch_free(batch);
    env->ReleaseIntArrayElements(jtokens, tokens, JNI_ABORT);

    return ret == 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeSampleToken(
        JNIEnv *env, jobject /* this */, jfloat temperature, jint topK, jfloat topP) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (!g_nagamochi.ctx || !g_nagamochi.model) {
        return -1;
    }

    auto sparams = llama_sampler_chain_default_params();
    llama_sampler * chain = llama_sampler_chain_init(sparams);
    if (!chain) {
        return -1;
    }

    if (topK > 0) {
        llama_sampler_chain_add(chain, llama_sampler_init_top_k(topK));
    }
    if (temperature > 0.0f) {
        llama_sampler_chain_add(chain, llama_sampler_init_temp(temperature));
    }
    if (topP > 0.0f && topP < 1.0f) {
        llama_sampler_chain_add(chain, llama_sampler_init_top_p(topP, 1));
    }

    if (temperature <= 0.0f) {
        llama_sampler_chain_add(chain, llama_sampler_init_greedy());
    } else {
        static std::atomic<uint32_t> s_rng_counter(1337);
        uint32_t seed = s_rng_counter.fetch_add(1, std::memory_order_relaxed);
        llama_sampler_chain_add(chain, llama_sampler_init_dist(seed));
    }

    llama_token id = llama_sampler_sample(chain, g_nagamochi.ctx, -1);
    llama_sampler_free(chain);

    return id;
}

JNIEXPORT jintArray JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeSampleTopKTokens(JNIEnv *env, jobject /* this */, jint k) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (!g_nagamochi.ctx || !g_nagamochi.model || k <= 0) {
        return nullptr;
    }

    float *logits = llama_get_logits(g_nagamochi.ctx);
    if (!logits) {
        return nullptr;
    }

    const llama_vocab *vocab = llama_model_get_vocab(g_nagamochi.model);
    if (!vocab) {
        return nullptr;
    }

    int n_vocab = llama_vocab_n_tokens(vocab);
    std::vector<llama_token_data> candidates;
    candidates.reserve(n_vocab);
    for (int token_id = 0; token_id < n_vocab; token_id++) {
        candidates.push_back(llama_token_data{token_id, logits[token_id], 0.0f});
    }

    llama_token_data_array cur_p = {candidates.data(), candidates.size(), -1, false};

    llama_sampler * smpl_top_k = llama_sampler_init_top_k(k);
    if (!smpl_top_k) {
        return nullptr;
    }

    llama_sampler_apply(smpl_top_k, &cur_p);
    llama_sampler_free(smpl_top_k);

    int result_size = std::min(static_cast<int>(cur_p.size), static_cast<int>(k));
    jintArray result = env->NewIntArray(result_size);
    if (!result) {
        return nullptr;
    }

    jint *java_tokens = env->GetIntArrayElements(result, nullptr);
    if (!java_tokens) {
        return nullptr;
    }

    for (int i = 0; i < result_size; ++i) {
        java_tokens[i] = cur_p.data[i].id;
    }

    env->ReleaseIntArrayElements(result, java_tokens, 0);
    return result;
}

JNIEXPORT jbyteArray JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeTokenToPiece(JNIEnv *env, jobject /* this */, jint token) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (!g_nagamochi.model) {
        return nullptr;
    }

    const llama_vocab *vocab = llama_model_get_vocab(g_nagamochi.model);
    if (!vocab) {
        return nullptr;
    }

    std::vector<char> result(32);
    int n_tokens = llama_token_to_piece(vocab, token, result.data(), result.size(), 0, false);
    if (n_tokens < 0) {
        result.resize(-n_tokens);
        n_tokens = llama_token_to_piece(vocab, token, result.data(), result.size(), 0, false);
    }

    if (n_tokens <= 0) {
        return env->NewByteArray(0);
    }

    jbyteArray jbytes = env->NewByteArray(n_tokens);
    if (!jbytes) {
        return nullptr;
    }

    env->SetByteArrayRegion(jbytes, 0, n_tokens, reinterpret_cast<const jbyte *>(result.data()));
    return jbytes;
}

JNIEXPORT jint JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeGetEosToken(JNIEnv *env, jobject /* this */) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (!g_nagamochi.model) {
        return -1;
    }
    const llama_vocab *vocab = llama_model_get_vocab(g_nagamochi.model);
    if (!vocab) {
        return -1;
    }
    return static_cast<jint>(llama_vocab_eos(vocab));
}

JNIEXPORT jboolean JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeSaveState(JNIEnv *env, jobject /* this */, jstring jpath) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (!g_nagamochi.ctx || !jpath) return JNI_FALSE;

    const char *path = env->GetStringUTFChars(jpath, nullptr);
    if (!path) return JNI_FALSE;

    bool ok = (llama_state_save_file(g_nagamochi.ctx, path, nullptr, 0) > 0);
    env->ReleaseStringUTFChars(jpath, path);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeLoadState(JNIEnv *env, jobject /* this */, jstring jpath) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (!g_nagamochi.ctx || !jpath) return JNI_FALSE;

    const char *path = env->GetStringUTFChars(jpath, nullptr);
    if (!path) return JNI_FALSE;

    size_t n_out = 0;
    bool ok = (llama_state_load_file(g_nagamochi.ctx, path, nullptr, 0, &n_out) > 0);
    env->ReleaseStringUTFChars(jpath, path);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_io_github_kachaya_skk_NagamochiNative_nativeCommitText(JNIEnv *env, jobject /* this */, jstring jtext) {
    std::lock_guard<std::mutex> lock(g_nagamochi.mtx);
    if (!g_nagamochi.ctx || !g_nagamochi.model || !jtext) return JNI_FALSE;

    const char *text_utf = env->GetStringUTFChars(jtext, nullptr);
    if (!text_utf) return JNI_FALSE;

    std::string text(text_utf);
    env->ReleaseStringUTFChars(jtext, text_utf);

    if (text.empty()) return JNI_TRUE;

    const llama_vocab *vocab = llama_model_get_vocab(g_nagamochi.model);
    if (!vocab) return JNI_FALSE;

    llama_memory_t mem = llama_get_memory(g_nagamochi.ctx);
    if (mem) {
        llama_memory_clear(mem, true);
    }

    int n_tokens = -llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.length()), nullptr, 0, false, false);
    if (n_tokens <= 0) return JNI_TRUE;

    std::vector<llama_token> tokens(n_tokens);
    llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.length()), tokens.data(), n_tokens, false, false);

    llama_batch batch = llama_batch_init(n_tokens, 0, 1);
    for (int i = 0; i < n_tokens; ++i) {
        batch.token[i] = tokens[i];
        batch.pos[i] = i;
        batch.n_seq_id[i] = 1;
        if (batch.seq_id && batch.seq_id[i]) {
            batch.seq_id[i][0] = 0;
        }
        batch.logits[i] = (i == n_tokens - 1);
    }
    batch.n_tokens = n_tokens;

    int ret = llama_decode(g_nagamochi.ctx, batch);
    llama_batch_free(batch);

    return (ret == 0) ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
