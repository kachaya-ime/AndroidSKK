package io.github.kachaya.skk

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
