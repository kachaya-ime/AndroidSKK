package io.github.kachaya.skk

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * アセットからシステム辞書（SQLite DB）を内部ストレージへ展開・検証するインストーラー。
 */
class AssetDictionaryInstaller(
    private val context: Context,
    private val filesDir: File = context.filesDir
) {
    companion object {
        private const val TAG = "AssetDictInstaller"
        const val MAIN_DICT_FILE = "skk_dict.db"
        const val MAIN_DICT_GZ_ASSET = "skk_dict.db.gz"
        const val MAIN_DICT_SHA256_FILE = "skk_dict.sha256.txt"
    }

    private fun logI(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.i(TAG, msg)
        }
    }

    /**
     * アセットの `skk_dict.db.gz` / `skk_dict.sha256.txt` からシステム辞書の SQLite DB を
     * 内部ストレージへ展開・検証します。
     *
     * 保存済みハッシュとアセットの SHA-256 が一致し、DB ファイルが存在する場合は展開をスキップします。
     *
     * @return 準備完了したシステム辞書の File
     */
    @Throws(IOException::class)
    fun installOrUpdate(): File {
        val dbFile = File(filesDir, MAIN_DICT_FILE)
        val savedHashFile = File(filesDir, MAIN_DICT_SHA256_FILE)

        val expectedHash = runCatching {
            context.assets.open(MAIN_DICT_SHA256_FILE).bufferedReader().use {
                it.readText().trim().lowercase(Locale.US)
            }
        }.onFailure { e ->
            Log.w(TAG, "failed to read $MAIN_DICT_SHA256_FILE: ${e.message}")
        }.getOrNull()?.takeIf { it.isNotEmpty() }

        logI(
            "installOrUpdate: expectedHash=$expectedHash, " +
                    "dbExists=${dbFile.exists()} (size=${dbFile.length()}), " +
                    "savedHashExists=${savedHashFile.exists()}"
        )

        if (expectedHash != null && dbFile.exists() && savedHashFile.exists()) {
            val savedHash = runCatching { savedHashFile.readText().trim().lowercase(Locale.US) }.getOrNull()
            if (expectedHash == savedHash) {
                logI("installOrUpdate: hash matched, skipping extraction")
                return dbFile
            }
            logI("installOrUpdate: hash mismatch (saved=$savedHash), re-extracting")
        }

        val tmpFile = File(filesDir, "$MAIN_DICT_FILE.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        val startMs = System.currentTimeMillis()

        try {
            // AGP の mergeAssets は assets/*.gz を自動で展開して .gz を除いたファイル名で格納する。
            // そのため skk_dict.db.gz が存在すれば gzip 展開し、なければ展開済みの skk_dict.db を直接読み込む。
            val (assetName, rawStream, isGzipped) = try {
                Triple(MAIN_DICT_GZ_ASSET, context.assets.open(MAIN_DICT_GZ_ASSET), true)
            } catch (_: IOException) {
                Triple(MAIN_DICT_FILE, context.assets.open(MAIN_DICT_FILE), false)
            }
            logI("installOrUpdate: copying $assetName (gzip=$isGzipped) -> ${tmpFile.absolutePath}")

            var copiedBytes = 0L
            rawStream.use { assetStream ->
                val dataStream: InputStream = if (isGzipped) {
                    GZIPInputStream(assetStream, 16 * 1024)
                } else {
                    assetStream
                }
                dataStream.use { source ->
                    DigestInputStream(source, digest).use { digestStream ->
                        FileOutputStream(tmpFile).use { output ->
                            copiedBytes = digestStream.copyTo(output, bufferSize = 16 * 1024)
                            output.flush()
                        }
                    }
                }
            }

            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            val elapsedMs = System.currentTimeMillis() - startMs
            logI("installOrUpdate: extracted $copiedBytes bytes in ${elapsedMs}ms, actualHash=$actualHash")

            if (expectedHash != null && actualHash != expectedHash) {
                tmpFile.delete()
                throw IOException("SHA-256 mismatch for $MAIN_DICT_FILE: expected=$expectedHash, actual=$actualHash")
            }

            if (dbFile.exists() && !tmpFile.renameTo(dbFile)) {
                dbFile.delete()
                if (!tmpFile.renameTo(dbFile)) {
                    throw IOException("Failed to rename ${tmpFile.name} to ${dbFile.name}")
                }
            } else if (!dbFile.exists() && !tmpFile.renameTo(dbFile)) {
                throw IOException("Failed to rename ${tmpFile.name} to ${dbFile.name}")
            }

            savedHashFile.writeText("$actualHash\n")
            logI("installOrUpdate: ready ${dbFile.absolutePath} (size=${dbFile.length()})")
            return dbFile
        } catch (e: IOException) {
            Log.e(TAG, "installOrUpdate failed: ${e.message}", e)
            tmpFile.delete()
            throw e
        }
    }
}
