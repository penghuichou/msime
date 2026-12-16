package io.github.penghuichou.msime.lite.engine

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * Unpacks bundled dictionary and helpcode assets into app-internal storage once per asset stamp.
 */
object AssetExtractor {
    private const val ASSET_DICT_ROOT = "msime-data"
    private const val ASSET_HELPCODE_ROOT = "helpcodes"
    private const val STAMP_FILE = ".msime_lite_stamp"
    const val CONTENT_ID = "dict-v2_1_2"

    data class RuntimeDirs(
        val resourcesDir: File,
        val userDataDir: File,
        val cacheDir: File,
    )

    fun ensureExtracted(context: Context): RuntimeDirs {
        val base = File(context.filesDir, "msime-lite")
        val resourcesDir = File(base, "resources")
        val userDataDir = File(base, "user")
        val cacheDir = File(context.cacheDir, "msime-lite-cache")

        val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val expectedStamp = "${pkgInfo.longVersionCode}_${CONTENT_ID}"
        val stampFile = File(resourcesDir, STAMP_FILE)

        val needsExtract = !stampFile.isFile ||
            runCatching { stampFile.readText().trim() }.getOrNull() != expectedStamp ||
            !File(resourcesDir, "msime-pinyin.db").isFile ||
            !File(resourcesDir, "helpcodes/xiaohe_helpcode.txt").isFile

        if (needsExtract) {
            resourcesDir.mkdirs()
            extractAssetFolder(context, ASSET_DICT_ROOT, resourcesDir)
            val helpcodeDest = File(resourcesDir, ASSET_HELPCODE_ROOT)
            helpcodeDest.mkdirs()
            extractAssetFolder(context, ASSET_HELPCODE_ROOT, helpcodeDest)
            stampFile.writeText(expectedStamp)
        }

        userDataDir.mkdirs()
        File(userDataDir, "helpcodes/custom").mkdirs()
        cacheDir.mkdirs()

        return RuntimeDirs(resourcesDir, userDataDir, cacheDir)
    }

    private fun extractAssetFolder(context: Context, assetPath: String, destDir: File) {
        val am = context.assets
        val entries = am.list(assetPath) ?: return
        for (name in entries) {
            val childAsset = "$assetPath/$name"
            val subEntries = am.list(childAsset)
            if (subEntries != null && subEntries.isNotEmpty()) {
                val subDir = File(destDir, name)
                subDir.mkdirs()
                extractAssetFolder(context, childAsset, subDir)
            } else {
                val outFile = File(destDir, name)
                val tmpFile = File(destDir, "$name.tmp")
                am.open(childAsset).use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                if (outFile.exists()) outFile.delete()
                tmpFile.renameTo(outFile)
            }
        }
    }
}
