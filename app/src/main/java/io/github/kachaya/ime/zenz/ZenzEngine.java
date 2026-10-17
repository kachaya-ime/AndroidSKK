package io.github.kachaya.ime.zenz;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.kachaya.ime.zenz.ZenzCandidate.AlignmentPair;

/**
 * llama.cpp と Zenz v3 (かな漢字変換LLM) を統合する変換エンジンクラスです。
 * <p>
 * 高速ストリーミング変換、Prefix Caching による追従性向上、
 * および読みと表記の文節境界を自動判定するアライメント抽出機能を備えます。
 * </p>
 */
public class ZenzEngine {
    private static final String TAG = "ZenzEngine";

    private final ZenzNative mNative = new ZenzNative();

    private Context mContext;
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    private boolean mEnabled = false;
    private ZenzConfig mConfig = new ZenzConfig.Builder().build();

    private String mLoadedModelPath = "";
    private int mLoadedThreads = -1;
    private int mLoadedCtxSize = -1;
    private int mLoadedGpuLayers = -1;
    private int[] mLastPromptTokens = null;

    public ZenzEngine(Context context) {
        mContext = context;
    }

    public static boolean isLibraryLoaded() {
        return ZenzNative.isLibraryLoaded();
    }

    public boolean isEnabled() {
        return mEnabled && isLoaded();
    }

    public boolean isUseContext() {
        return mConfig.isUseContext();
    }

    public ZenzConfig getConfig() {
        return mConfig;
    }

    public void setConfig(ZenzConfig config) {
        if (config != null) {
            this.mConfig = config;
        }
    }

    public boolean isLoaded() {
        if (!ZenzNative.isLibraryLoaded()) {
            return false;
        }
        try {
            return mNative.nativeIsLoaded();
        } catch (Exception e) {
            Log.e(TAG, "Error checking nativeIsLoaded", e);
            return false;
        }
    }

    /**
     * SharedPreferences から設定値を読み込み、エンジン設定を再反映します。
     *
     * @param prefs アプリ共有設定オブジェクト
     */
    public void reloadPreferences(SharedPreferences prefs) {
        if (prefs == null) {
            return;
        }
        String engine = prefs.getString(ZenzConfig.PREF_KEY_CONVERSION_ENGINE, null);
        if (engine != null) {
            mEnabled = ZenzConfig.ENGINE_ZENZ.equals(engine);
        } else {
            mEnabled = prefs.getBoolean(ZenzConfig.PREF_KEY_ZENZ_ENABLED, true);
        }
        mConfig = ZenzConfig.fromPreferences(prefs);

        if (mEnabled) {
            String modelPath = mConfig.getModelPath();
            if (!modelPath.isEmpty() && new File(modelPath).exists()) {
                initAsync(modelPath, mConfig.getThreads(), mConfig.getCtxSize(), mConfig.getGpuLayers(), null);
            } else {
                initFromAssetsAsync(mContext, ZenzConfig.DEFAULT_ASSET_MODEL_NAME, mConfig.getThreads(), mConfig.getCtxSize(), mConfig.getGpuLayers(), null);
            }
        } else {
            closeAsync();
        }
    }

    /**
     * assets に同梱されたモデルファイルを内部ストレージに抽出・準備（初回のみ実行）します。
     *
     * @param context       コンテキスト
     * @param assetFileName assets内のモデルファイル名
     * @return 抽出準備されたモデルファイルの絶対パス (失敗時 null)
     */
    public static String prepareModelFileFromAssets(Context context, String assetFileName) {
        if (context == null || assetFileName == null || assetFileName.isEmpty()) {
            return null;
        }

        File targetFile = new File(context.getFilesDir(), assetFileName);
        if (targetFile.exists() && targetFile.length() > 0) {
            return targetFile.getAbsolutePath();
        }

        try (java.io.InputStream in = context.getAssets().open(assetFileName);
             java.io.FileOutputStream out = new java.io.FileOutputStream(targetFile)) {

            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            out.flush();
            Log.i(TAG, "Successfully extracted asset model " + assetFileName + " to " + targetFile.getAbsolutePath());
            return targetFile.getAbsolutePath();
        } catch (Exception e) {
            Log.e(TAG, "Error extracting asset model: " + assetFileName, e);
            if (targetFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                targetFile.delete();
            }
            return null;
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
    public void initFromAssetsAsync(Context context, String assetFileName, int nThreads, int nCtx, int nGpuLayers, Runnable onComplete) {
        if (!ZenzNative.isLibraryLoaded() || context == null) {
            return;
        }

        mExecutor.execute(() -> {
            String modelPath = prepareModelFileFromAssets(context, assetFileName);
            if (modelPath != null) {
                if (isLoaded() && modelPath.equals(mLoadedModelPath) && nThreads == mLoadedThreads && nCtx == mLoadedCtxSize && nGpuLayers == mLoadedGpuLayers) {
                    Log.d(TAG, "Model already loaded. Skipping.");
                    if (onComplete != null) {
                        mMainHandler.post(onComplete);
                    }
                    return;
                }

                boolean success = mNative.nativeInit(modelPath, nThreads, nCtx, nGpuLayers);
                if (success) {
                    mLoadedModelPath = modelPath;
                    mLoadedThreads = nThreads;
                    mLoadedCtxSize = nCtx;
                    mLoadedGpuLayers = nGpuLayers;
                    Log.i(TAG, "Successfully loaded GGUF model: " + modelPath);
                } else {
                    mLoadedModelPath = "";
                    mLoadedThreads = -1;
                    mLoadedCtxSize = -1;
                    mLoadedGpuLayers = -1;
                    Log.e(TAG, "Failed to load GGUF model: " + modelPath);
                }
            } else {
                Log.e(TAG, "Failed to prepare model file from assets: " + assetFileName);
            }

            mLastPromptTokens = null;
            if (onComplete != null) {
                mMainHandler.post(onComplete);
            }
        });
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
    public void initAsync(String modelPath, int nThreads, int nCtx, int nGpuLayers, Runnable onComplete) {
        if (!ZenzNative.isLibraryLoaded()) {
            return;
        }
        mExecutor.execute(() -> {
            if (isLoaded() && modelPath.equals(mLoadedModelPath) && nThreads == mLoadedThreads && nCtx == mLoadedCtxSize && nGpuLayers == mLoadedGpuLayers) {
                Log.d(TAG, "Model already loaded with same params. Skipping.");
                if (onComplete != null) {
                    mMainHandler.post(onComplete);
                }
                return;
            }
            File file = new File(modelPath);
            if (!file.exists() || !file.canRead()) {
                Log.e(TAG, "Model file inaccessible: " + modelPath);
                if (onComplete != null) {
                    mMainHandler.post(onComplete);
                }
                return;
            }
            boolean success = mNative.nativeInit(modelPath, nThreads, nCtx, nGpuLayers);
            if (success) {
                mLoadedModelPath = modelPath;
                mLoadedThreads = nThreads;
                mLoadedCtxSize = nCtx;
                mLoadedGpuLayers = nGpuLayers;
            } else {
                mLoadedModelPath = "";
                mLoadedThreads = -1;
                mLoadedCtxSize = -1;
                mLoadedGpuLayers = -1;
            }
            mLastPromptTokens = null;
            if (onComplete != null) {
                mMainHandler.post(onComplete);
            }
        });
    }

    /**
     * モデルおよびネイティブリソースを非同期でクローズ・解放します。
     */
    public void closeAsync() {
        if (!ZenzNative.isLibraryLoaded()) {
            return;
        }
        mExecutor.execute(() -> {
            try {
                if (mNative.nativeIsLoaded()) {
                    mNative.nativeClose();
                }
            } catch (Exception e) {
                Log.e(TAG, "Error closing native context", e);
            } finally {
                mLoadedModelPath = "";
                mLoadedThreads = -1;
                mLoadedCtxSize = -1;
                mLoadedGpuLayers = -1;
                mLastPromptTokens = null;
            }
        });
    }

    /**
     * Zenz v3 特殊タグフォーマットに準拠したプロンプト文字列を生成します。
     *
     * @param reading      カタカナ変換前の入力読み
     * @param contextLeft  カーソル直前のテキスト（左文脈）
     * @param contextRight カーソル直後のテキスト（右文脈）
     * @return 成形されたプロンプト文字列
     */
    public String formatZenzV3Prompt(String reading, String contextLeft, String contextRight) {
        String katakana = toWideKatakana(reading);
        String cleanContext = "";
        if (contextLeft != null && !contextLeft.trim().isEmpty()) {
            cleanContext = contextLeft.replaceAll("[\\r\\n\\t]", "").replaceAll("^[a-zA-Z]+", "").trim();
        }
        StringBuilder sb = new StringBuilder();

        if (!cleanContext.isEmpty()) {
            sb.append("\uEE02").append(cleanContext);
        }
        if (contextRight != null && !contextRight.trim().isEmpty()) {
            String cleanRight = contextRight.replaceAll("[\\r\\n\\t]", "").trim();
            if (!cleanRight.isEmpty()) {
                sb.append("\uEE07").append(cleanRight);
            }
        }
        sb.append("\uEE00").append(katakana);
        return sb.toString();
    }

    /**
     * 現在の設定（文脈使用フラグ）に合わせてプロンプトを成形します。
     *
     * @param reading     入力読み
     * @param contextLeft 左文脈
     * @return プロンプト文字列
     */
    public String formatPrompt(String reading, String contextLeft) {
        return mConfig.isUseContext() ? formatZenzV3Prompt(reading, contextLeft, "") : formatZenzV3Prompt(reading, "", "");
    }

    /**
     * バックグラウンドスレッドで非同期にかな漢字変換を実行します。
     *
     * @param reading     入力読み
     * @param contextLeft 左文脈
     * @param listener    結果受領用リスナー
     */
    public void convertAsync(String reading, String contextLeft, ZenzListener listener) {
        if (!isEnabled() || reading == null || reading.isEmpty()) {
            if (listener != null) {
                listener.onConversionComplete();
            }
            return;
        }

        mExecutor.execute(() -> convertSyncInternal(reading, contextLeft, listener));
    }

    /**
     * プロンプトやレスポンスに含まれるUnicode文字コード 0xEE00 〜 0xEEFF (Private Use Area) を
     * 16進数値の可視テキストタグ文字列（例: <U+EE00>, <U+EE01> 等）に変換します。
     *
     * @param text 変換対象テキスト
     * @return 可視タグ化された文字列
     */
    public static String formatVisibleText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }

        StringBuilder sb = new StringBuilder();
        int len = text.length();

        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c >= 0xEE00 && c <= 0xEEFF) {
                sb.append(String.format(Locale.US, "<U+%04X>", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * 生成された文字列から特殊タグ（0xEE00〜0xEEFF）、置換文字(\uFFFD)、制御文字を完全に除去・無害化します。
     *
     * @param text クリーニング対象テキスト
     * @return 無害化されたクリーンな文字列
     */
    public static String sanitizeText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }

        StringBuilder sb = new StringBuilder();
        int len = text.length();

        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);

            // Zenz特殊タグ (0xEE00〜0xEEFF) を除外
            if (c >= 0xEE00 && c <= 0xEEFF) {
                continue;
            }

            // \uFFFD (文字化け/置換文字) を除外
            if (c == '\uFFFD') {
                continue;
            }

            // 非標準制御文字 (改行・タブ以外の0x00〜0x1F) を除外
            if (c < 0x20 && c != '\t' && c != '\n' && c != '\r') {
                continue;
            }

            sb.append(c);
        }

        return sb.toString().trim();
    }

    private boolean containsStopToken(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if ((c >= 0xEE00 && c <= 0xEEFF) || c == '\uFFFD') {
                return true;
            }
        }
        return false;
    }

    private String trimStopToken(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if ((c >= 0xEE00 && c <= 0xEEFF) || c == '\uFFFD') {
                return text.substring(0, i);
            }
        }
        return text;
    }

    /**
     * バックグラウンドスレッドで実行されるストリーミング版・同期変換ロジックです。
     */
    private void convertSyncInternal(String reading, String contextLeft, ZenzListener listener) {
        try {
            String prompt = formatPrompt(reading, contextLeft);
            logPrompt(prompt);

            int maxTokens = mConfig.getMaxTokens();
            int[] promptTokens = preparePromptTokens(prompt, maxTokens);
            if (promptTokens == null) {
                return;
            }

            if (!evaluatePromptWithPrefixCache(promptTokens)) {
                return;
            }

            int genStartPos = prepareGenerationStartPos(promptTokens.length);
            Set<String> addedSurfaces = generateBranchCandidates(reading, genStartPos, maxTokens, listener);

            mNative.nativeClearKvCacheAfter(promptTokens.length);

            // 最後にフォールバックの読み(ひらがな)とカタカナをリアルタイム送信
            emitFallbackCandidates(reading, addedSurfaces, listener);

        } catch (Exception e) {
            Log.e(TAG, "Error during Zenz conversion", e);
            if (listener != null) {
                mMainHandler.post(() -> listener.onError(e));
            }
        } finally {
            Log.i(TAG, "[ZENZ COMPLETE]");
            Log.i(TAG, "============================================================");
            if (listener != null) {
                mMainHandler.post(listener::onConversionComplete);
            }
        }
    }

    private void logPrompt(String prompt) {
        String visiblePrompt = formatVisibleText(prompt);
        Log.i(TAG, "==================== [ZENZ LLM TEXT SEND/RECV] ====================");
        Log.i(TAG, "[ZENZ PROMPT PROCESSED]:\n" + visiblePrompt + "<U+EE01>");
        Log.i(TAG, "------------------------------------------------------------------");
    }

    private int[] preparePromptTokens(String prompt, int maxTokens) {
        int[] promptTokens = mNative.nativeTokenize(prompt, true);
        if (promptTokens == null || promptTokens.length == 0) {
            mLastPromptTokens = null;
            return null;
        }

        int nCtx = mNative.nativeGetCtxSize();
        if (promptTokens.length > nCtx - maxTokens - 1) {
            int newLen = Math.max(1, nCtx - maxTokens - 1);
            int[] truncated = new int[newLen];
            System.arraycopy(promptTokens, 0, truncated, 0, newLen);
            return truncated;
        }
        return promptTokens;
    }

    private boolean evaluatePromptWithPrefixCache(int[] promptTokens) {
        int commonPrefixLen = 0;
        if (mLastPromptTokens != null) {
            int maxLen = Math.min(mLastPromptTokens.length, promptTokens.length);
            while (commonPrefixLen < maxLen && mLastPromptTokens[commonPrefixLen] == promptTokens[commonPrefixLen]) {
                commonPrefixLen++;
            }
        }

        if (commonPrefixLen > 0) {
            mNative.nativeClearKvCacheAfter(commonPrefixLen);
            int diffLen = promptTokens.length - commonPrefixLen;
            if (diffLen > 0) {
                int[] diffTokens = new int[diffLen];
                System.arraycopy(promptTokens, commonPrefixLen, diffTokens, 0, diffLen);
                if (!mNative.nativeEvalTokens(diffTokens, commonPrefixLen, diffLen)) {
                    mLastPromptTokens = null;
                    mNative.nativeClearKvCache();
                    if (!mNative.nativeEvalTokens(promptTokens, 0, promptTokens.length)) {
                        return false;
                    }
                }
            }
        } else {
            mNative.nativeClearKvCache();
            if (!mNative.nativeEvalTokens(promptTokens, 0, promptTokens.length)) {
                mLastPromptTokens = null;
                return false;
            }
        }

        mLastPromptTokens = promptTokens;
        return true;
    }

    private int prepareGenerationStartPos(int promptLen) {
        int[] outputStartTokens = mNative.nativeTokenize("\uEE01", false);
        if (outputStartTokens == null || outputStartTokens.length == 0) {
            outputStartTokens = mNative.nativeTokenize("\uEE01", true);
        }

        int outputStartLen = 0;
        if (outputStartTokens != null && outputStartTokens.length > 0) {
            if (mNative.nativeEvalTokens(outputStartTokens, promptLen, outputStartTokens.length)) {
                outputStartLen = outputStartTokens.length;
            }
        }

        return promptLen + outputStartLen;
    }

    private Set<String> generateBranchCandidates(String reading, int genStartPos, int maxTokens, ZenzListener listener) {
        Set<String> addedSurfaces = new HashSet<>();
        int maxCandidates = mConfig.getMaxCandidates();
        int[] topTokens = mNative.nativeSampleTopKTokens(maxCandidates);
        if (topTokens == null || topTokens.length == 0) {
            return addedSurfaces;
        }

        int eosToken = mNative.nativeGetEosToken();
        for (int branch = 0; branch < topTokens.length; branch++) {
            int firstToken = topTokens[branch];
            if (firstToken < 0 || firstToken == eosToken) {
                continue;
            }

            if (branch > 0) {
                mNative.nativeClearKvCacheAfter(genStartPos);
            }

            String rawText = generateSingleBranchText(firstToken, genStartPos, maxTokens, eosToken);
            String surfaceResult = sanitizeText(trimStopToken(rawText));
            if (surfaceResult.isEmpty()) {
                continue;
            }

            if (addedSurfaces.add(surfaceResult)) {
                final ZenzCandidate zenzCandidate = new ZenzCandidate(reading, surfaceResult);
                Log.i(TAG, "[ZENZ RECV RAW BRANCH " + branch + "]: " + formatVisibleText(rawText) + " => [SURFACE]: " + surfaceResult);
                Log.i(TAG, "[ZENZ ALIGNMENT BRANCH " + branch + "]: " + zenzCandidate.getAlignments());

                postCandidate(listener, zenzCandidate);
            }
        }
        return addedSurfaces;
    }

    private void emitFallbackCandidates(String reading, Set<String> addedSurfaces, ZenzListener listener) {
        if (reading == null || reading.isEmpty()) {
            return;
        }

        if (addedSurfaces.add(reading)) {
            postCandidate(listener, new ZenzCandidate(reading, reading));
        }

        String katakana = toWideKatakana(reading);
        if (addedSurfaces.add(katakana)) {
            postCandidate(listener, new ZenzCandidate(katakana, katakana));
        }
    }

    private void postCandidate(ZenzListener listener, ZenzCandidate candidate) {
        if (listener != null) {
            mMainHandler.post(() -> listener.onCandidateAvailable(candidate));
        }
    }



    private String generateSingleBranchText(int firstToken, int genStartPos, int maxTokens, int eosToken) {
        java.io.ByteArrayOutputStream outputStream = new java.io.ByteArrayOutputStream();

        byte[] firstBytes = mNative.nativeTokenToPiece(firstToken);
        if (firstBytes != null && firstBytes.length > 0) {
            outputStream.write(firstBytes, 0, firstBytes.length);
        }

        int currPos = genStartPos;
        if (!mNative.nativeEvalTokens(new int[]{firstToken}, currPos++, 1)) {
            return "";
        }

        int topK = mConfig.getTopK();
        float topP = mConfig.getTopP();
        float temp = mConfig.getTemperature();

        for (int i = 1; i < maxTokens; i++) {
            int currToken = mNative.nativeSampleToken(temp, topK, topP);
            if (currToken < 0 || currToken == eosToken) {
                break;
            }

            byte[] pieceBytes = mNative.nativeTokenToPiece(currToken);
            if (pieceBytes != null && pieceBytes.length > 0) {
                outputStream.write(pieceBytes, 0, pieceBytes.length);

                String currentStr = outputStream.toString();
                if (containsStopToken(currentStr)) {
                    break;
                }
            }
            if (!mNative.nativeEvalTokens(new int[]{currToken}, currPos++, 1)) {
                break;
            }
        }

        return outputStream.toString();
    }

    public void release() {
        if (ZenzNative.isLibraryLoaded()) {
            try {
                if (mNative.nativeIsLoaded()) {
                    mNative.nativeClose();
                }
            } catch (Exception e) {
                Log.e(TAG, "Error closing", e);
            } finally {
                mLoadedModelPath = "";
                mLoadedThreads = -1;
                mLoadedCtxSize = -1;
                mLoadedGpuLayers = -1;
                mLastPromptTokens = null;
            }
        }
    }

    /**
     * ひらがなを対応する全角カタカナに変換します。
     *
     * @param ch 変換対象のひらがな
     * @return 対応するカタカナ。範囲外なら元の文字。
     */
    private static char toWideKatakana(char ch) {
        if (ch >= 'ぁ' && ch <= 'ゖ') {
            return (char) (ch - 'ぁ' + 'ァ');
        }
        return ch;
    }

    /**
     * 文字列内のすべてのひらがなをカタカナに変換します。
     *
     * @param cs 変換対象の文字列
     * @return カタカナ変換後の文字列
     */
    private static String toWideKatakana(CharSequence cs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cs.length(); i++) {
            sb.append(toWideKatakana(cs.charAt(i)));
        }
        return sb.toString();
    }

}
