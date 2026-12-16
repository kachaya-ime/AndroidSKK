package io.github.kachaya.skk

/**
 * インポート進捗を通知・制御するためのリスナーインターフェースです。
 */
interface ImportProgressListener {
    fun onProgress(count: Int, currentKey: String)
    fun isCancelled(): Boolean
}
