package io.github.kachaya.skk

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper

/**
 * Zenz AI かな漢字変換エンジンとの非同期連携・コールバック管理を担当するクラス。
 *
 * @param context Android コンテキスト
 * @param onCandidateReceived 非同期に Zenz 候補が生成されたときのコールバック（メインスレッド実行）
 * @param onConversionCompleted 非同期変換が完了したときのコールバック（メインスレッド実行）
 */
class ZenzCoordinator(
    context: Context?,
    private val onCandidateReceived: (Candidate) -> Unit,
    private val onConversionCompleted: () -> Unit
) {
    /** 内部の ZenzEngine インスタンス。 */
    var zenzEngine: ZenzEngine? = if (context != null) ZenzEngine(context) else null
        private set

    private val mainHandler = Handler(Looper.getMainLooper())

    /** Zenz エンジンが有効化されているかどうか。 */
    val isEnabled: Boolean
        get() = zenzEngine?.isEnabled == true

    /**
     * 設定の変更を ZenzEngine に再読み込みさせます。
     */
    fun reloadPreferences(prefs: SharedPreferences) {
        zenzEngine?.reloadPreferences(prefs)
    }

    /**
     * Zenz AI かな漢字変換エンジンに非同期リクエストを送信します。
     *
     * @param reading 読み仮名
     * @param leftContext カーソル直前の確定テキスト（文脈）
     */
    fun startConversion(reading: String, leftContext: String) {
        val zenz = zenzEngine
        if (zenz == null || !zenz.isEnabled) return

        zenz.convertAsync(reading, leftContext, object : ZenzListener {
            override fun onCandidateAvailable(candidate: ZenzCandidate) {
                val cand = Candidate(candidate.reading, candidate.surface, "Zenz AI")
                mainHandler.post { onCandidateReceived(cand) }
            }

            override fun onConversionComplete() {
                mainHandler.post { onConversionCompleted() }
            }
        })
    }
}
