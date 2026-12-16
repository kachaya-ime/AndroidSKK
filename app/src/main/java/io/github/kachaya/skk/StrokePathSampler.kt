package io.github.kachaya.skk

import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PointF

/**
 * Path オブジェクトから座標を抽出し、点列に変換するためのクラスです。
 */
object StrokePathSampler {
    /**
     * Path を均等にサンプリングして固定数の点列に変換します。
     * サンプリング点数は [Stroke.DEFAULT_SAMPLING_COUNT] が使用されます。
     *
     * @param path 入力された軌跡
     * @return PointF のリスト
     */
    fun sample(path: Path): List<PointF> {
        val pm = PathMeasure(path, false)
        val interval = pm.length / (Stroke.DEFAULT_SAMPLING_COUNT - 1)
        val pos = FloatArray(2)
        return List(Stroke.DEFAULT_SAMPLING_COUNT) { i ->
            pm.getPosTan(i * interval, pos, null)
            PointF(pos[0], pos[1])
        }
    }
}
