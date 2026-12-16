package io.github.kachaya.ime.zenz

import android.util.Log

/**
 * llama.cpp (libzenz_engine.so) との JNI ネイティブインターフェースを提供するクラスです。
 */
class ZenzNative {

    external fun nativeInit(modelPath: String, nThreads: Int, nCtx: Int, nGpuLayers: Int): Boolean

    external fun nativeIsLoaded(): Boolean

    external fun nativeClose()

    external fun nativeTokenize(text: String, parseSpecial: Boolean): IntArray?

    external fun nativeGetCtxSize(): Int

    external fun nativeClearKvCache()

    external fun nativeClearKvCacheAfter(pos: Int)

    external fun nativeEvalTokens(tokens: IntArray, startPos: Int, nTokens: Int): Boolean

    external fun nativeSampleToken(temperature: Float, topK: Int, topP: Float): Int

    external fun nativeSampleTopKTokens(k: Int): IntArray?

    external fun nativeTokenToPiece(token: Int): ByteArray?

    external fun nativeGetEosToken(): Int

    companion object {
        private const val TAG = "ZenzNative"

        @JvmStatic
        var isLibraryLoaded: Boolean = false
            private set

        init {
            try {
                System.loadLibrary("zenz_engine")
                isLibraryLoaded = true
                Log.i(TAG, "libzenz_engine.so loaded successfully")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load native library zenz_engine", e)
                isLibraryLoaded = false
            }
        }
    }
}
