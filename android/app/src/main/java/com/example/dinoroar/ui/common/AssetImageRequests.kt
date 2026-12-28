package com.example.dinoroar.ui.common

import android.content.Context
import coil.intercept.Interceptor
import coil.memory.MemoryCache
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.size.Scale
import com.example.dinoroar.DinoApplication
import com.example.dinoroar.R
import com.example.dinoroar.ui.main.getStickerLocalResource
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 贴纸、画布与公共资产统一 Coil 图片请求构建器与内外网主机无关缓存键底座。
 *
 * 核心原则：
 * 1. 贴纸列表与画布详情坚持原画质/原动图直出，不做降分辨率或静态缩略图替代；
 * 2. 画布列表卡片可通过 [buildCanvasThumbUrl] 请求 540px Retina 级懒生成缩略图并支持失败回退原图；
 * 3. 所有公共静态路径统一采用 `<serverScopeId>:<normalizedRelativePathAndQuery>` 作为内存与磁盘缓存键，
 *    确保同一服务器在家庭局域网 IP 与外网域名间自动切线时 100% 共享本地缓存。
 */
object AssetImageRequests {
    const val DEFAULT_CANVAS_THUMB_WIDTH = 540

    private const val STICKERS_UPLOAD_PREFIX = "/static/uploads/stickers/"
    private const val CANVASES_UPLOAD_PREFIX = "/static/uploads/canvases/"
    private const val COLLECTIONS_UPLOAD_PREFIX = "/static/uploads/collections/"
    private const val STATIC_IMAGES_PREFIX = "/static/images/"
    private const val STATIC_FONTS_PREFIX = "/static/fonts/"
    private const val CANVAS_THUMB_MARKER = "/api/canvases/instances/"

    /**
     * 剥离任意 `http(s)://host:port` 前缀，保留以 `/` 开头的规范相对路径与查询参数。
     */
    fun extractNormalizedRelativePath(urlOrPath: String): String {
        val trimmed = urlOrPath.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            val parsed = trimmed.toHttpUrlOrNull()
            if (parsed != null) {
                val query = parsed.encodedQuery?.let { "?$it" }.orEmpty()
                return "${parsed.encodedPath}$query"
            }
            val afterScheme = trimmed.substringAfter("://")
            val slashIdx = afterScheme.indexOf('/')
            return if (slashIdx >= 0) afterScheme.substring(slashIdx) else "/"
        }
        return if (trimmed.startsWith('/')) trimmed else "/$trimmed"
    }

    /**
     * 判断相对路径是否属于可按 serverScope 跨内外网共享缓存的服务端公共素材路径。
     */
    fun isCacheableServerAssetPath(relativePath: String): Boolean {
        val clean = relativePath.substringBefore('#')
        return clean.startsWith("/static/") ||
            (clean.startsWith(CANVAS_THUMB_MARKER) && clean.substringBefore('?').endsWith("/thumb"))
    }

    /**
     * 生成与主机协议/IP/域名无关的统一缓存键；非服务端公共静态资源返回 null（交给 Coil 默认规则）。
     */
    fun buildAssetCacheKey(serverScopeId: String?, urlOrPath: String): String? {
        val relPath = extractNormalizedRelativePath(urlOrPath)
        if (!isCacheableServerAssetPath(relPath)) return null
        val scope = serverScopeId?.trim()?.takeIf { it.isNotEmpty() } ?: "default"
        return "$scope:$relPath"
    }

    /**
     * 将服务端相对路径解析为完整请求 URL（兼容已带 http(s):// 前缀的绝对地址）。
     */
    fun resolveRemoteAssetUrl(rawPathOrUrl: String, serverBaseUrl: String): String {
        val trimmed = rawPathOrUrl.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        val base = serverBaseUrl.trim().trimEnd('/')
        val path = if (trimmed.startsWith('/')) trimmed else "/$trimmed"
        return if (base.isEmpty()) path else "$base$path"
    }

    /**
     * 拼接画布列表 Retina 级懒生成缩略图 URL。
     */
    fun buildCanvasThumbUrl(
        serverBaseUrl: String,
        instanceId: Int,
        width: Int = DEFAULT_CANVAS_THUMB_WIDTH
    ): String {
        val base = serverBaseUrl.trim().trimEnd('/')
        val path = "/api/canvases/instances/$instanceId/thumb?w=$width"
        return if (base.isEmpty()) path else "$base$path"
    }

    /**
     * 仅当服务端未下发 Cache-Control 响应头时按路径特征提供客户端兜底缓存策略。
     */
    fun resolveFallbackCacheControl(encodedPath: String): String? = when {
        encodedPath.startsWith(STICKERS_UPLOAD_PREFIX) -> "public, max-age=2592000, immutable"
        encodedPath.startsWith(CANVASES_UPLOAD_PREFIX) ||
            encodedPath.startsWith(COLLECTIONS_UPLOAD_PREFIX) ||
            (encodedPath.startsWith(CANVAS_THUMB_MARKER) && encodedPath.endsWith("/thumb")) ->
            "public, max-age=86400"
        encodedPath.startsWith(STATIC_IMAGES_PREFIX) ||
            encodedPath.startsWith(STATIC_FONTS_PREFIX) ->
            "public, max-age=604800"
        else -> null
    }

    /**
     * 解析当前活跃服务器隔离标识（优先服务端指纹 server_id，未就绪时退化到基地址）。
     */
    fun resolveServerScopeId(context: Context, serverBaseUrl: String): String {
        val prefs = (context.applicationContext as? DinoApplication)?.securePrefs
        val serverId = prefs?.activeServerId?.trim()?.takeIf { it.isNotEmpty() }
            ?: prefs?.cachedAnchorServerId?.trim()?.takeIf { it.isNotEmpty() }
        return serverId ?: serverBaseUrl.trim().trimEnd('/').ifEmpty { "default" }
    }

    /**
     * 构建贴纸图片请求（列表与画布均直出原图与多帧动图，保持完整清晰度）。
     */
    fun buildStickerImageRequest(
        context: Context,
        imageUrl: String,
        serverBaseUrl: String,
        errorResId: Int? = R.drawable.sticker_fallback_logo,
        scale: Scale? = null,
        crossfade: Boolean = true,
        serverScopeId: String? = null
    ): ImageRequest {
        val localRes = getStickerLocalResource(imageUrl)
        val builder = ImageRequest.Builder(context)
            .crossfade(crossfade)
        if (errorResId != null) {
            builder.error(errorResId)
        }
        if (scale != null) {
            builder.scale(scale)
        }
        if (localRes != null) {
            return builder.data(localRes).build()
        }
        val normalizedUrl = when {
            imageUrl.startsWith("/static/") -> resolveRemoteAssetUrl(imageUrl, serverBaseUrl)
            imageUrl.startsWith("http://", ignoreCase = true) ||
                imageUrl.startsWith("https://", ignoreCase = true) -> imageUrl
            else -> resolveRemoteAssetUrl("/static/images/dinosaurs/$imageUrl", serverBaseUrl)
        }
        val scope = serverScopeId ?: resolveServerScopeId(context, serverBaseUrl)
        val cacheKey = buildAssetCacheKey(scope, normalizedUrl)
        builder.data(normalizedUrl)
        if (cacheKey != null) {
            builder.memoryCacheKey(cacheKey)
            builder.diskCacheKey(cacheKey)
        }
        return builder.build()
    }

    /**
     * 构建画布图片请求：
     * - 传入 [thumbInstanceId]（>0）时优先请求 Retina 级 `w=540` 缩略图；
     * - 传 `null` 时请求完整 1440px 原图（全屏预览、日记底图或缩略图 404 回退场景）。
     */
    fun buildCanvasImageRequest(
        context: Context,
        imageUrl: String,
        serverBaseUrl: String,
        thumbInstanceId: Int? = null,
        thumbWidth: Int = DEFAULT_CANVAS_THUMB_WIDTH,
        errorResId: Int? = null,
        crossfade: Boolean = true,
        serverScopeId: String? = null
    ): ImageRequest {
        val targetUrl = if (thumbInstanceId != null && thumbInstanceId > 0) {
            buildCanvasThumbUrl(serverBaseUrl, thumbInstanceId, thumbWidth)
        } else {
            resolveRemoteAssetUrl(imageUrl, serverBaseUrl)
        }
        val scope = serverScopeId ?: resolveServerScopeId(context, serverBaseUrl)
        val cacheKey = buildAssetCacheKey(scope, targetUrl)
        val builder = ImageRequest.Builder(context)
            .data(targetUrl)
            .crossfade(crossfade)
        if (errorResId != null) {
            builder.error(errorResId)
        }
        if (cacheKey != null) {
            builder.memoryCacheKey(cacheKey)
            builder.diskCacheKey(cacheKey)
        }
        return builder.build()
    }

    /**
     * 构建通用公共静态资产（如蛋能量账本缩略图、交易凭证图、合集封面等）图片请求。
     */
    fun buildPublicAssetImageRequest(
        context: Context,
        rawUrl: String,
        serverBaseUrl: String,
        errorResId: Int? = null,
        crossfade: Boolean = true,
        serverScopeId: String? = null
    ): ImageRequest {
        val targetUrl = resolveRemoteAssetUrl(rawUrl, serverBaseUrl)
        val scope = serverScopeId ?: resolveServerScopeId(context, serverBaseUrl)
        val cacheKey = buildAssetCacheKey(scope, targetUrl)
        val builder = ImageRequest.Builder(context)
            .data(targetUrl)
            .crossfade(crossfade)
        if (errorResId != null) {
            builder.error(errorResId)
        }
        if (cacheKey != null) {
            builder.memoryCacheKey(cacheKey)
            builder.diskCacheKey(cacheKey)
        }
        return builder.build()
    }
}

/**
 * Coil 全局兜底拦截器：确保任意漏传自定义 Key 的服务端公共静态 URL 请求同样使用主机无关缓存键。
 */
class AssetCacheKeyInterceptor(
    private val scopeIdProvider: () -> String?
) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val rawData = request.data as? String
        if (rawData != null && (request.memoryCacheKey == null || request.diskCacheKey == null)) {
            val cacheKey = AssetImageRequests.buildAssetCacheKey(scopeIdProvider(), rawData)
            if (cacheKey != null) {
                val updated = request.newBuilder()
                    .memoryCacheKey(request.memoryCacheKey ?: MemoryCache.Key(cacheKey))
                    .diskCacheKey(request.diskCacheKey ?: cacheKey)
                    .build()
                return chain.proceed(updated)
            }
        }
        return chain.proceed(request)
    }
}

