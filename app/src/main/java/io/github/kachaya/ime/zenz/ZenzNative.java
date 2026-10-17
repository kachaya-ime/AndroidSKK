package io.github.kachaya.ime.zenz;

import android.util.Log;

/**
 * llama.cpp (libzenz_engine.so) との JNI ネイティブインターフェースを提供するクラスです。
 */
public class ZenzNative {
    private static final String TAG = "ZenzNative";

    private static boolean sLibraryLoaded;

    static {
        try {
            System.loadLibrary("zenz_engine");
            sLibraryLoaded = true;
            Log.i(TAG, "libzenz_engine.so loaded successfully");
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "Failed to load native library zenz_engine", e);
            sLibraryLoaded = false;
        }
    }

    public static boolean isLibraryLoaded() {
        return sLibraryLoaded;
    }

    public native boolean nativeInit(String modelPath, int nThreads, int nCtx, int nGpuLayers);

    public native boolean nativeIsLoaded();

    public native void nativeClose();

    public native int[] nativeTokenize(String text, boolean parseSpecial);

    public native int nativeGetCtxSize();

    public native void nativeClearKvCache();

    public native void nativeClearKvCacheAfter(int pos);

    public native boolean nativeEvalTokens(int[] tokens, int startPos, int nTokens);

    public native int nativeSampleToken(float temperature, int topK, float topP);

    public native int[] nativeSampleTopKTokens(int k);

    public native byte[] nativeTokenToPiece(int token);

    public native int nativeGetEosToken();
}
