package io.github.kachaya.ime.zenz;

/**
 * Zenz AI かな漢字変換エンジンの結果を非同期で受領するためのリスナーインターフェースです。
 */
public interface ZenzListener {
    /**
     * Zenz AI 候補が1つ生成されるたびに即座に呼び出されます（ストリーミング・リアルタイム表示用）。
     *
     * @param candidate 生成された変換候補オブジェクト
     */
    void onCandidateAvailable(ZenzCandidate candidate);

    /**
     * すべての AI 候補生成プロセスが完了したときに呼び出されます。
     */
    default void onConversionComplete() {
    }

    /**
     * 変換処理中にエラーが発生した場合に呼び出されます。
     *
     * @param t 発生した例外またはエラー
     */
    default void onError(Throwable t) {
    }
}
