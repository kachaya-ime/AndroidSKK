package io.github.kachaya.skk

import android.graphics.PointF
import kotlin.math.max
import kotlin.math.min

/**
 * 軌跡（点列）の前処理を行うクラスです。
 */
object StrokePreprocessor {
    /**
     * 点列を正規化し、位置とサイズを一定に揃えます。
     * 基本的に [0, 1] の正方形に収まるようスケーリングしますが、
     * アスペクト比が極端な場合（一辺が他方の1/3以下）は、
     * 長辺側に合わせたスケーリングを行い、直線的な形状が歪みすぎるのを防ぎます。
     *
     * @param pts 元の点列
     * @return 正規化された点列
     */
    fun normalize(pts: List<PointF>): List<PointF> {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (p in pts) {
            minX = min(minX, p.x)
            minY = min(minY, p.y)
            maxX = max(maxX, p.x)
            maxY = max(maxY, p.y)
        }
        val w = maxX - minX
        val h = maxY - minY
        val scaleX: Float
        val scaleY: Float
        when {
            w < h / 3.0f -> {
                scaleX = 1.0f / max(h, 1e-9f)
                scaleY = scaleX
            }
            h < w / 3.0f -> {
                scaleX = 1.0f / max(w, 1e-9f)
                scaleY = scaleX
            }
            else -> {
                scaleX = 1.0f / max(w, 1e-9f)
                scaleY = 1.0f / max(h, 1e-9f)
            }
        }
        return pts.map { p -> PointF((p.x - minX) * scaleX, (p.y - minY) * scaleY) }
    }
}
