package io.github.kachaya.skk

import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * 点列から幾何学的な特徴を抽出するクラスです。
 */
object StrokeFeatureExtractor {
    /**
     * 正規化された点列から各幾何学的特徴を抽出します。
     *
     * @param pts 正規化済みの点列
     * @return 抽出された特徴ベクトル
     */
    fun extract(pts: List<PointF>): FeatureVector {
        val n = pts.size - 1
        val bucketSize = 360.0 / Stroke.DIRECTION_COUNT
        val dir = IntArray(n) { i ->
            val angle = atan2((pts[i + 1].y - pts[i].y).toDouble(), (pts[i + 1].x - pts[i].x).toDouble())
            val deg = (Math.toDegrees(angle) + 360) % 360
            (((deg + bucketSize / 2.0) % 360) / bucketSize).toInt()
        }
        var normalizedLength = 0.0
        var travelX = 0.0
        var travelY = 0.0
        for (i in 0 until n) {
            val dx = pts[i + 1].x - pts[i].x
            val dy = pts[i + 1].y - pts[i].y
            normalizedLength += hypot(dx.toDouble(), dy.toDouble())
            travelX += abs(dx)
            travelY += abs(dy)
        }
        return FeatureVector(
            dir = dir,
            normalizedLength = normalizedLength,
            startDir = dir.firstOrNull() ?: 0,
            endDir = dir.lastOrNull() ?: 0,
            startEndDist = hypot((pts[0].x - pts[n].x).toDouble(), (pts[0].y - pts[n].y).toDouble()),
            travelX = travelX,
            travelY = travelY
        )
    }
}
