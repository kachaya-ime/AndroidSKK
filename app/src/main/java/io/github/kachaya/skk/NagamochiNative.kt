package io.github.kachaya.skk

import android.util.Log

/**
 * Nagamochi (RWKV-7 かな漢字変換LLM) 用のネイティブ (JNI) ブリッジクラスです。
 */
class NagamochiNative {

    external fun nativeInit(
        modelPath: String,
        nThreads: Int,
        nCtx: Int,
        nGpuLayers: Int
    ): Boolean

    external fun nativeIsLoaded(): Boolean

    external fun nativeClose()

    external fun nativeTokenize(
        text: String,
        parseSpecial: Boolean
    ): IntArray?

    external fun nativeGetCtxSize(): Int

    external fun nativeClearKvCache()

    external fun nativeClearKvCacheAfter(pos: Int)

    external fun nativeEvalTokens(
        tokens: IntArray,
        startPos: Int,
        nTokens: Int
    ): Boolean

    external fun nativeSampleToken(
        temperature: Float,
        topK: Int,
        topP: Float
    ): Int

    external fun nativeSampleTopKTokens(k: Int): IntArray?

    external fun nativeTokenToPiece(token: Int): ByteArray?

    external fun nativeGetEosToken(): Int

    external fun nativeSaveState(path: String): Boolean

    external fun nativeLoadState(path: String): Boolean

    external fun nativeCommitText(text: String): Boolean

    companion object {
        private const val TAG = "NagamochiNative"

        var isLibraryLoaded: Boolean = false
            private set

        init {
            try {
                System.loadLibrary("nagamochi_engine")
                isLibraryLoaded = true
                Log.i(TAG, "libnagamochi_engine.so loaded successfully")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load libnagamochi_engine.so", e)
                isLibraryLoaded = false
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected error loading libnagamochi_engine.so", e)
                isLibraryLoaded = false
            }
        }
    }
}
