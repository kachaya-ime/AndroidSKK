package io.github.kachaya.skk

import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PointF
import androidx.core.graphics.PathParser
import io.github.kachaya.keyboard.KeyConfig
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 手書きのジェスチャ（Path）を解析し、登録された辞書から最適な文字コードを特定する認識エンジンクラスです。
 *
 * 認識プロセスは以下のステップで行われます：
 * 1. Pathのリサンプリング: 入力された軌跡を固定数（デフォルト32点）の点列に変換し、サンプリング密度の影響を排除します。
 * 2. 座標の正規化: 座標を 0.0〜1.0 の範囲に収めます。極端な長方形の場合はアスペクト比を維持し、それ以外は正方形にスケーリングしてサイズや位置の変動を吸収します。
 * 3. 特徴抽出: 方向配列（16方向）、正規化空間での全長、移動距離（累積および変位）、始点終点間距離などの幾何学的特徴を抽出します。
 * 4. 類似度計算（スコアリング）: 辞書内の候補に対し、量子化された方向差の平均に基づき不一致スコアを算出します。
 *
 * @param dictionary このエンジンが認識対象とする辞書エントリのリスト
 */
class Stroke(private val dictionary: List<StrokeDictionaryEntry>) {

    /**
     * ジェスチャから抽出された幾何学的な特徴量を保持するクラスです。
     */
    class FeatureVector(
        /** 各区間の量子化された方向インデックス（0〜DIRECTION_COUNT-1） */
        var dir: IntArray = IntArray(0),
        /** 正規化された [0, 1] 空間での軌跡の全長 */
        var normalizedLength: Double = 0.0,
        /** 始点の移動方向インデックス */
        var startDir: Int = 0,
        /** 終点の移動方向インデックス */
        var endDir: Int = 0,
        /** 始点と終点の直線距離。閉じ具合の指標になります（'o'と'c'の区別など） */
        var startEndDist: Double = 0.0,
        /** X方向の総移動距離（絶対値の和）。往復運動の強さを示します（'c'と'e'の区別など） */
        var travelX: Double = 0.0,
        /** Y方向の総移動距離（絶対値の和） */
        var travelY: Double = 0.0
    )

    /**
     * ストローク辞書に含まれる一つのエントリ（文字コードと特徴量）を表すクラスです。
     */
    data class StrokeDictionaryEntry(
        /** 文字コード（UnicodeまたはKey定数） */
        val code: Int,
        /** その文字に対応するジェスチャの特徴量 */
        val fv: FeatureVector
    )

    /**
     * SVG 形式のジェスチャ辞書データをパースするための一時エントリ構造体です。
     */
    private data class StrokeRawEntry(
        val a: Int,
        val n: Int,
        val p: Int,
        val svg: String
    )

    /**
     * Path オブジェクトから座標を抽出し、点列に変換するためのクラスです。
     */
    private object StrokePathSampler {
        fun sample(path: Path): List<PointF> {
            val pm = PathMeasure(path, false)
            val interval = pm.length / (DEFAULT_SAMPLING_COUNT - 1)
            val pos = FloatArray(2)
            return List(DEFAULT_SAMPLING_COUNT) { i ->
                pm.getPosTan(i * interval, pos, null)
                PointF(pos[0], pos[1])
            }
        }
    }

    /**
     * 軌跡（点列）の前処理を行うクラスです。
     */
    private object StrokePreprocessor {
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

    /**
     * 点列から幾何学的な特徴を抽出するクラスです。
     */
    private object StrokeFeatureExtractor {
        fun extract(pts: List<PointF>): FeatureVector {
            val n = pts.size - 1
            val bucketSize = 360.0 / DIRECTION_COUNT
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

    /**
     * 入力された Path を解析し、最適な文字コードを特定します。
     *
     * @param path 入力された手書きの軌跡
     * @return 最も一致する文字コード（UnicodeまたはKey定数）。一致するものがない場合や軌跡が短すぎる場合は 0
     */
    fun recognize(path: Path): Int {
        // 1. Path → 固定数の点列にリサンプリング
        val pts = StrokePathSampler.sample(path)
        if (pts.size < 2 || dictionary.isEmpty()) return 0

        // 2. 前処理（座標の正規化）
        val norm = StrokePreprocessor.normalize(pts)

        // 3. 特徴抽出
        val fv = StrokeFeatureExtractor.extract(norm)

        // 4. 辞書検索とスコアリング（不一致度が最小の候補を選択）
        val bestEntry = dictionary.minByOrNull { entry ->
            val n = min(fv.dir.size, entry.fv.dir.size)
            if (n <= 0) {
                0.0
            } else {
                var dirDiffSum = 0.0
                for (i in 0 until n) {
                    dirDiffSum += dirDist(fv.dir[i], entry.fv.dir[i])
                }
                dirDiffSum / n
            }
        }

        return bestEntry?.code ?: 0
    }

    companion object {
        /** 方向の量子化分割数。360度をこの数で分割します（現在は16方向、22.5度刻み）。 */
        const val DIRECTION_COUNT = 16

        /** デフォルトのサンプリング点数。複雑なジェスチャも十分に表現可能な値です。 */
        const val DEFAULT_SAMPLING_COUNT = 32

        /** アルファベット辞書のリスト */
        val ALPHABET_DIC: MutableList<StrokeDictionaryEntry> = mutableListOf()

        /** 数字辞書のリスト */
        val NUMERIC_DIC: MutableList<StrokeDictionaryEntry> = mutableListOf()

        /** 記号辞書のリスト */
        val PUNCTUATION_DIC: MutableList<StrokeDictionaryEntry> = mutableListOf()

        init {
            val source = listOf(
                StrokeRawEntry('i'.code, '1'.code, '\''.code, "m 6,1 v 10"),
                StrokeRawEntry(KeyConfig.CODE_SHIFT, 0, '!'.code, "m 6,11 v -10"),
                StrokeRawEntry(KeyConfig.CODE_SPACE, KeyConfig.CODE_SPACE, '-'.code, "m 1,6 h 10"),
                StrokeRawEntry(KeyConfig.CODE_BACKSPACE, KeyConfig.CODE_BACKSPACE, KeyConfig.CODE_BACKSPACE, "m 11,6 h -10"),
                StrokeRawEntry(KeyConfig.CODE_ENTER, KeyConfig.CODE_ENTER, ','.code, "m 10,2 -8,8"),
                StrokeRawEntry(KeyConfig.CODE_CTRL, KeyConfig.CODE_CTRL, '/'.code, "m 2,10 8,-8"),
                StrokeRawEntry(KeyConfig.CODE_SYM, KeyConfig.CODE_SYM, '\\'.code, "m 2,2 8,8"),
                StrokeRawEntry(KeyConfig.CODE_CANCEL, KeyConfig.CODE_CANCEL, KeyConfig.CODE_CANCEL, "m 10,10 -8,-8"),
                StrokeRawEntry(KeyConfig.CODE_DOWN, KeyConfig.CODE_DOWN, ':'.code, "m 6,1 v 10 -10"),
                StrokeRawEntry(KeyConfig.CODE_UP, KeyConfig.CODE_UP, '|'.code, "m 6,11 v -10 10"),
                StrokeRawEntry(KeyConfig.CODE_RIGHT, KeyConfig.CODE_RIGHT, '_'.code, "m 1,6 h 10 -10"),
                StrokeRawEntry(KeyConfig.CODE_LEFT, KeyConfig.CODE_LEFT, 0, "m 11,6 h -10 10"),
                StrokeRawEntry(0, '8'.code, ';'.code, "m 10,2 -8,8 8,-8"),
                StrokeRawEntry(KeyConfig.CODE_8_2_8, KeyConfig.CODE_8_2_8, KeyConfig.CODE_8_2_8, "m 2,10 8,-8 -8,8"),
                StrokeRawEntry(KeyConfig.CODE_10_4_10, KeyConfig.CODE_10_4_10, KeyConfig.CODE_10_4_10, "m 2,2 8,8 -8,-8"),
                StrokeRawEntry(0, 0, '`'.code, "m 10,10 -8,-8 8,8"),
                StrokeRawEntry(KeyConfig.CODE_SHORTCUT, KeyConfig.CODE_SHORTCUT, 0, "m 3,11 c 0,0 5,-4 5,-7 0,-3 -2,-3 -2,-3 0,0 -2,0 -2,3 0,3 5,7 5,7"),
                StrokeRawEntry('a'.code, '1'.code, '^'.code, "m 2,11 c 0,0 3,-10 4,-10 1,0 4,10 4,10"),
                StrokeRawEntry('b'.code, 0, 0, "m 3,11 v -7 c 0,0 0,-3 3,-3 3,0 3,2 3,2 0,3 -5,3 -5,3 7,0 6,5 2,5 -1,0 -2,-1 -2,-1"),
                StrokeRawEntry('b'.code, 0, 0, "m 3,1 v 8 c 0,0 0,-8 3,-8 3,0 3,2 3,2 0,3 -5,3 -5,3 7,0 6,5 2,5 -2,0 -3,-1 -3,-1"),
                StrokeRawEntry('c'.code, 0, '('.code, "m 9,3 c 0,0 -1,-2 -3,-2 -4,0 -4,5 -4,5 0,0 0,5 4,5 2,0 3,-2 3,-2"),
                StrokeRawEntry('c'.code, 0, '('.code, "m 8,1 c 0,0 -4,1 -4,5 0,4 4,5 4,5"),
                StrokeRawEntry('d'.code, 0, 0, "m 3,1 v 8 c 0,0 0,-8 3,-8 4,0 4,5 4,5 0,0 0,5 -4,5 -2,0 -3,-1 -3,-1"),
                StrokeRawEntry('d'.code, 0, 0, "m 3,11 v -8 c 0,0 0,-2 2,-2 5,0 5,5 5,5 0,0 0,5 -6,5"),
                StrokeRawEntry('e'.code, 0, '{'.code, "m 8,2 c 0,0 -5,0 -5,4 0,4 5,0 5,0 -5,0 -5,4 0,4"),
                StrokeRawEntry('f'.code, 0, 0, "m 9,1 h -4 c -1,0 -2,1 -2,2 v 8"),
                StrokeRawEntry('f'.code, 0, KeyConfig.CODE_TAB, "m 3,11 v -8 c 0,-1 1,-2 2,-2 h 4"),
                StrokeRawEntry('g'.code, 0, 0, "m 9,2 c 0,0 -1,-1 -3,-1 -4,0 -4,5 -4,5 0,0 0,5 4,5 3,0 3,-3 3,-3 0,-2 -3,-2 -3,-2 h 4"),
                StrokeRawEntry('g'.code, '6'.code, 0, "m 8,1 c 0,0 -5,0 -5,6 0,4 3,4 3,4 0,0 3,0 3,-3 0,-2 -2,-2 -2,-2 -2,0 -3,1 -3,1"),
                StrokeRawEntry('h'.code, '9'.code, '#'.code, "m 3,1 v 10 c 0,0 0,-6 3,-6 3,0 3,6 3,6"),
                StrokeRawEntry('h'.code, '9'.code, '#'.code, "m 2,1 v 9 c 0,1 1,1 2,0 l 4,-8 c 1,-1 2,-1 2,0 v 9"),
                StrokeRawEntry('j'.code, 0, ','.code, "m 9,1 v 8 c 0,1 -1,2 -2,2 h -4"),
                StrokeRawEntry('k'.code, 0, '+'.code, "m 10,1 c 0,0 -3,7 -6,7 -2,0 -2,-2 -2,-2 0,0 0,-2 2,-2 3,0 6,7 6,7"),
                StrokeRawEntry('k'.code, 0, '+'.code, "m 11,3 c 0,0 -4,5 -7,5 -4,0 -4,-4 0,-4 3,0 7,5 7,5"),
                StrokeRawEntry('l'.code, '4'.code, '('.code, "m 2,1 v 8 c 0,1 1,2 2,2 h 6"),
                StrokeRawEntry('m'.code, 0, 0, "m 2,11 c 0,0 0,-10 2,-10 2,0 2,6 2,6 0,0 0,-6 2,-6 2,0 2,10 2,10"),
                StrokeRawEntry('m'.code, 0, 0, "m 2,1 v 10 c 0,0 0,-10 2,-10 2,0 2,6 2,6 0,0 0,-6 2,-6 2,0 2,10 2,10"),
                StrokeRawEntry('n'.code, 0, '"'.code, "m 2,11 v -9 c 0,-1 1,-1 2,0 l 4,8 c 1,1 2,1 2,0 l 0,-9"),
                StrokeRawEntry('o'.code, '0'.code, '@'.code, "m 5,1 c 0,0 -3,1 -3,5 0,5  4,5  4,5 0,0  4,0  4,-5 0,-4 -3,-5 -3,-5"),
                StrokeRawEntry('o'.code, '0'.code, '@'.code, "m 7,1 c 0,0  3,1  3,5 0,5 -4,5 -4,5 0,0 -4,0 -4,-5 0,-4  3,-5  3,-5"),
                StrokeRawEntry('p'.code, 0, 0, "m 3,1 v 10 c 0,0 0,-10 3,-10 3,0 3,2 3,2 0,3 -5,3 -5,3"),
                StrokeRawEntry('p'.code, 0, 0, "m 3,11 v -7 c 0,0 0,-3 3,-3 3,0 3,2 3,2 0,3 -5,3 -5,3"),
                StrokeRawEntry('q'.code, 0, 0, "m 4,2 c 0,0 -2,1 -2,5 0,4 3,4 3,4 0,0 4,0 4,-5 0,-4 -3,-5 -3,-5 h 4"),
                StrokeRawEntry('r'.code, 0, 0, "m 3,1 v 10 c 0,0 0,-10 3,-10 3,0 3,2 3,2 0,3 -5,3 -5,3 4,0 5,5 5,5"),
                StrokeRawEntry('r'.code, 0, 0, "m 3,11 v -7 c 0,0 0,-3 3,-3 3,0 3,2 3,2 0,3 -5,3 -5,3 4,0 5,5 5,5"),
                StrokeRawEntry('s'.code, '5'.code, '$'.code, "m 9,3 c 0,0 -1,-2 -3,-2 0,0 -3,0 -3,3 0,3 6,1 6,4 0,3 -3,3 -3,3 -2,0 -3,-2 -3,-2"),
                StrokeRawEntry('s'.code, '5'.code, '$'.code, "m 9,1 c 0,0 -4,0 -5,1 -1,1 -1,4 -1,4 0,0 7,-3 7,2 0,3 -4,3 -4,3 -2,0 -3,-1 -3,-1"),
                StrokeRawEntry('t'.code, '7'.code, '?'.code, "m 3,1 h 4 c 2,0 2,1 2,2 v 8"),
                StrokeRawEntry('t'.code, '7'.code, '?'.code, "m 3,1 h 5 c 1,0 1,1 0,4 l -2,6"),
                StrokeRawEntry('u'.code, '0'.code, 0, "m 2,1 v 6 c 0,0 0,4 4,4 4,0 4,-4 4,-4 v -6"),
                StrokeRawEntry('v'.code, '0'.code, 0, "m 10,1 c 0,0 -3,10 -4,10 -1,0 -4,-10 -4,-10"),
                StrokeRawEntry('v'.code, 0, 0, "m 2,1 c 0,0 2,10 3,10 1,0 2,-9 2,-9 0,-1 1,-1 2,-1 h 1"),
                StrokeRawEntry('w'.code, 0, 0, "m 2,1 c 0,0 0,10 2,10 2,0 2,-6 2,-6 0,0 0,6 2,6 2,0 2,-10 2,-10"),
                StrokeRawEntry('x'.code, '6'.code, '*'.code, "m 2,1 c 0,0 4,7 6,7 2,0 2,-2 2,-2 0,0 0,-2 -2,-2 -2,0 -6,7 -6,7"),
                StrokeRawEntry('x'.code, '6'.code, '*'.code, "m 1,3 c 0,0 4,5 7,5 4,0 4,-4 0,-4 -3,0 -7,5 -7,5"),
                StrokeRawEntry('y'.code, '8'.code, '&'.code, "m 3,1 v 2 c 0,0 0,2 2,2 2,0 3,-4 3,-4 0,0 -1,10 -3,10 -1,0 -2,-1 -1,-3 1,-2 6,-4 6,-4"),
                StrokeRawEntry('y'.code, '8'.code, '&'.code, "m 3,1 c 0,0 5,4 5,7 0,3 -2,3 -2,3 0,0 -2,0 -2,-3 0,-3 5,-7 5,-7"),
                StrokeRawEntry('z'.code, '2'.code, '='.code, "m 2,1 h 7 c 1,0 1,1 0,2 l -6,6 c -1,1 -1,2 0,2 h 7"),
                StrokeRawEntry('z'.code, '2'.code, '='.code, "m 3,4 c 0,0 0,-3 3,-3 3,0 3,3 3,3 0,2 -6,7 -6,7 h 6"),
                StrokeRawEntry('b'.code, '3'.code, '}'.code, "m 4,2 c 0,0 1,-1 2,-1 4,0 4,5 0,5 4,0 4,5 0,5 -2,0 -3,-2 -3,-2"),
                StrokeRawEntry('s'.code, '5'.code, '$'.code, "m 4,1 -1,5 c 0,0 7,-3 7,2 0,3 -4,3 -4,3 -2,0 -3,-1 -3,-1"),
                StrokeRawEntry(0, '8'.code, '&'.code, "m 4,1 c 0,0 5,0 5,2 0,2 -6,2 -6,5 0,3 3,3 3,3 0,0 3,0 3,-3 0,-3 -6,-5 -6,-5"),
                StrokeRawEntry(0, '8'.code, '&'.code, "m 9,1 c 0,0 -5,4 -5,7 0,3 2,3 2,3 0,0 2,0 2,-3 0,-3 -5,-7 -5,-7"),
                StrokeRawEntry('s'.code, '9'.code, 0, "m 8,1 c 0,0 -5,0 -5,3 0,3 5,2 6,-1 l -2,8"),
                StrokeRawEntry(0, 0, '?'.code, "m 3,6 c 0,0 1,-2 3,-2 0,0 3,0 3,2 0,3 -3,3 -3,8"),
                StrokeRawEntry(0, 0, ')'.code, "m 4,1 c 0,0 4,1 4,5 0,4 -4,5 -4,5"),
                StrokeRawEntry(0, 0, '<'.code, "m 11,10 c 0,0 -10,-3 -10,-4 0,-1 10,-4 10,-4"),
                StrokeRawEntry(0, 0, '>'.code, "m 1,10 c 0,0 10,-3 10,-4 0,-1 -10,-4 -10,-4"),
                StrokeRawEntry(0, 0, '['.code, "m 9,9 c 0,0 -1,2 -3,2 -4,0 -4,-5 0,-5 -4,0 -4,-5 0,-5 1,0 2,1 2,1"),
                StrokeRawEntry(0, 0, ']'.code, "m 3,9 c 0,0 1,2 3,2 4,0 4,-5 0,-5 4,0 4,-5 0,-5 -1,0 -2,1 -2,1"),
                StrokeRawEntry(0, 0, '%'.code, "m 1,1 c 0,0 4,4 4,7 0,4 -3,4 -3,0 0,-3 3,-5 4,-5 1,0 4,2 4,5 0,4 -3,4 -3,0 0,-3.5 4,-7 4,-7"),
                StrokeRawEntry(0, 0, '~'.code, "m 9,1 v 9 c 0,2 -1,0 -3,-4 -2,-4 -3,-6 -3,-4 v 9")
            )

            for (re in source) {
                try {
                    val path = PathParser.createPathFromPathData(re.svg)
                    val pts = StrokePathSampler.sample(path)
                    if (pts.size >= 2) {
                        val fv = StrokeFeatureExtractor.extract(StrokePreprocessor.normalize(pts))
                        if (re.a != 0) ALPHABET_DIC.add(StrokeDictionaryEntry(re.a, fv))
                        if (re.n != 0) NUMERIC_DIC.add(StrokeDictionaryEntry(re.n, fv))
                        if (re.p != 0) PUNCTUATION_DIC.add(StrokeDictionaryEntry(re.p, fv))
                    }
                } catch (_: Exception) {
                }
            }
        }

        /** 方向インデックス間の円環的な距離（最小の角度差）を計算します */
        private fun dirDist(a: Int, b: Int): Int {
            val d = abs(a - b)
            return min(d, DIRECTION_COUNT - d)
        }
    }
}
