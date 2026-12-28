package com.example.dinoroar.data.local

import android.content.Context
import java.io.File

/**
 * Android 端三层物理存储目录与清理统一入口。
 *
 * 严格遵循 ADR-0003 三层存储隔离规范：
 * - L1（设备级永久区）：`filesDir/stt_models/`、`filesDir/logs/` —— 退登/换号/切服 100% 保留。
 * - L2（服务器公共素材缓存）：`cacheDir/server_scoped/` —— 同服换号复用，切服或断连整目录清空。
 * - L3（会话用户临时媒体缓存）：`cacheDir/user_scoped/` —— 退登/换号/切服全量清空，并兼容清理历史根目录散落文件。
 */
object StorageDirs {
    const val STT_MODELS_DIR_NAME = "stt_models"
    const val LOGS_DIR_NAME = "logs"
    const val SERVER_SCOPED_DIR_NAME = "server_scoped"
    const val USER_SCOPED_DIR_NAME = "user_scoped"
    const val COLLECTION_COVERS_ASSET_TYPE = "collections"
    const val APP_UPDATES_ASSET_TYPE = "app_updates"
    const val IMAGE_CACHE_ASSET_TYPE = "image_cache"

    private val LEGACY_USER_MEDIA_PREFIXES = listOf(
        "REC_",
        "VID_",
        "temp_VID_",
        "IMG_",
        "CAP_",
        "imported_",
        "share_tmp_"
    )

    private val LEGACY_USER_MEDIA_SUFFIXES = listOf(
        "_image.png",
        "_video.mp4",
        ".m4a"
    )

    private val UUID_MEDIA_REGEX = Regex(
        "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\.(jpg|jpeg|png|webp|mp4|m4a|mov)$"
    )

    /**
     * L1：离线语音模型根目录（`filesDir/stt_models`）。
     */
    fun sttModelsDir(filesDir: File): File = ensureDir(File(filesDir, STT_MODELS_DIR_NAME))

    fun sttModelsDir(context: Context): File = sttModelsDir(context.filesDir)

    /**
     * L1：设备级环形诊断日志根目录（`filesDir/logs`），退登/换号/切服 100% 保留。
     */
    fun logsDir(filesDir: File): File = ensureDir(File(filesDir, LOGS_DIR_NAME))

    fun logsDir(context: Context): File = logsDir(context.filesDir)

    /**
     * L2：当前服务器公共素材物理文件缓存根目录（`cacheDir/server_scoped`）。
     */
    fun serverCacheDir(cacheDir: File): File = ensureDir(File(cacheDir, SERVER_SCOPED_DIR_NAME))

    fun serverCacheDir(context: Context): File = serverCacheDir(context.cacheDir)

    /**
     * L2 按素材类型划分子目录，供画布、贴纸、背景音乐、页面装饰等公共资源复用。
     */
    fun serverAssetSubDir(cacheDir: File, assetType: String): File {
        val sanitized = assetType.trim().lowercase().ifBlank { "misc" }
        return ensureDir(File(serverCacheDir(cacheDir), sanitized))
    }

    fun serverAssetSubDir(context: Context, assetType: String): File =
        serverAssetSubDir(context.cacheDir, assetType)

    /**
     * L2：当前服务器主题合集 4:3 封面图缓存目录（`cacheDir/server_scoped/collections/`）。
     */
    fun collectionCoversCacheDir(cacheDir: File): File =
        serverAssetSubDir(cacheDir, COLLECTION_COVERS_ASSET_TYPE)

    fun collectionCoversCacheDir(context: Context): File =
        collectionCoversCacheDir(context.cacheDir)

    /**
     * L2：当前服务器 Android 自更新安装包缓存目录（`cacheDir/server_scoped/app_updates/`）。
     * 同服换号复用，切服或断连随 L2 整目录清空。
     */
    fun appUpdatesCacheDir(cacheDir: File): File =
        serverAssetSubDir(cacheDir, APP_UPDATES_ASSET_TYPE)

    fun appUpdatesCacheDir(context: Context): File =
        appUpdatesCacheDir(context.cacheDir)

    /**
     * L2：当前服务器 Coil 公共图片磁盘缓存目录（`cacheDir/server_scoped/image_cache/`）。
     * 仅承载贴纸、画布、合集封面等公共素材；同服换号复用，切服或断连随 L2 整目录清空。
     */
    fun imageCacheDir(cacheDir: File): File =
        serverAssetSubDir(cacheDir, IMAGE_CACHE_ASSET_TYPE)

    fun imageCacheDir(context: Context): File =
        imageCacheDir(context.cacheDir)

    /**
     * L3：用户隐私媒体缓存与临时采集目录（`cacheDir/user_scoped`）。
     */
    fun userMediaCacheDir(cacheDir: File): File = ensureDir(File(cacheDir, USER_SCOPED_DIR_NAME))

    fun userMediaCacheDir(context: Context): File = userMediaCacheDir(context.cacheDir)

    /**
     * 解析用户媒体文件路径（兼容新目录 `user_scoped` 与升级前历史根目录缓存）。
     *
     * 优先级：已存在的 `localFilePath` -> `user_scoped/fileName` -> 历史根目录 `cacheDir/fileName` -> 默认落盘目标 `user_scoped/fileName`。
     */
    fun resolveUserMediaFile(
        baseOrScopedCacheDir: File,
        localFilePath: String?,
        fileName: String
    ): File {
        val explicitFile = localFilePath?.takeIf { it.isNotBlank() }?.let(::File)
        if (explicitFile != null && explicitFile.exists()) {
            return explicitFile
        }

        val (legacyRootDir, scopedDir) = if (baseOrScopedCacheDir.name == USER_SCOPED_DIR_NAME) {
            (baseOrScopedCacheDir.parentFile ?: baseOrScopedCacheDir) to ensureDir(baseOrScopedCacheDir)
        } else {
            baseOrScopedCacheDir to userMediaCacheDir(baseOrScopedCacheDir)
        }

        val scopedFile = File(scopedDir, fileName)
        if (scopedFile.exists()) {
            return scopedFile
        }

        val legacyFile = File(legacyRootDir, fileName)
        if (legacyFile.exists()) {
            return legacyFile
        }

        return scopedFile
    }

    fun resolveUserMediaFile(context: Context, localFilePath: String?, fileName: String): File =
        resolveUserMediaFile(context.cacheDir, localFilePath, fileName)

    /**
     * 清理 L3 用户隐私媒体缓存（整目录清空 `user_scoped` + 扫尾历史散落于 `cacheDir` 根目录的用户媒体文件）。
     * 严禁触碰 `filesDir/stt_models/` 与 `cacheDir/server_scoped/`。
     */
    fun clearUserScopedMedia(cacheDir: File) {
        val scopedDir = File(cacheDir, USER_SCOPED_DIR_NAME)
        if (scopedDir.exists()) {
            scopedDir.deleteRecursively()
        }
        sweepLegacyRootMediaFiles(cacheDir)
    }

    fun clearUserScopedMedia(context: Context) {
        clearUserScopedMedia(context.cacheDir)
    }

    /**
     * 清理 L2 服务器级公共素材大文件缓存（仅切服或断连时调用；同服换号时保留）。
     */
    fun clearServerScopedCache(cacheDir: File) {
        val serverDir = File(cacheDir, SERVER_SCOPED_DIR_NAME)
        if (serverDir.exists()) {
            serverDir.deleteRecursively()
        }
    }

    fun clearServerScopedCache(context: Context) {
        clearServerScopedCache(context.cacheDir)
    }

    private fun sweepLegacyRootMediaFiles(cacheDir: File) {
        val children = cacheDir.listFiles() ?: return
        children.forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name
            val matchesPrefix = LEGACY_USER_MEDIA_PREFIXES.any { name.startsWith(it) }
            val matchesSuffix = LEGACY_USER_MEDIA_SUFFIXES.any { name.endsWith(it) }
            val matchesUuid = UUID_MEDIA_REGEX.matches(name)
            if (matchesPrefix || matchesSuffix || matchesUuid) {
                runCatching { file.delete() }
            }
        }
    }

    private fun ensureDir(dir: File): File {
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }
}

