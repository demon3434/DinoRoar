package com.example.dinoroar.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Collections

/**
 * 贴纸配置内存缓存与通用映射解析器。
 *
 * 在保持原有同步读写方法兼容的基础上暴露响应式 [stickersFlow]，
 * 并提供正确兼容带冒号 URL（如 `http://...`）的 `id:image_url` 解析工具。
 */
object StickerConfigCache {
    private val cachedStickers = Collections.synchronizedList(mutableListOf<StickerConfigDto>())
    private val _stickersFlow = MutableStateFlow<List<StickerConfigDto>>(emptyList())
    val stickersFlow: StateFlow<List<StickerConfigDto>> = _stickersFlow.asStateFlow()

    fun get(): List<StickerConfigDto> {
        return synchronized(cachedStickers) {
            cachedStickers.toList()
        }
    }

    fun set(stickers: List<StickerConfigDto>) {
        val snapshot = stickers.toList()
        synchronized(cachedStickers) {
            cachedStickers.clear()
            cachedStickers.addAll(snapshot)
        }
        _stickersFlow.value = snapshot
    }

    fun isEmpty(): Boolean {
        return synchronized(cachedStickers) {
            cachedStickers.isEmpty()
        }
    }

    fun clear() {
        synchronized(cachedStickers) {
            cachedStickers.clear()
        }
        _stickersFlow.value = emptyList()
    }

    /**
     * 解析持久化 `id:image_url,...` 字符串为 String Key 映射，按首个冒号拆分以兼容 `http://` 等完整 URL。
     */
    fun parseStickerConfigMap(cacheStr: String): Map<String, String> {
        if (cacheStr.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        cacheStr.split(",").forEach { rawItem ->
            val item = rawItem.trim()
            if (item.isEmpty()) return@forEach
            val sepIdx = item.indexOf(':')
            if (sepIdx <= 0 || sepIdx >= item.length - 1) return@forEach
            val id = item.substring(0, sepIdx).trim()
            val url = item.substring(sepIdx + 1).trim()
            if (id.isNotEmpty() && url.isNotEmpty()) {
                map[id] = url
            }
        }
        return map
    }

    /**
     * 解析持久化 `id:image_url,...` 字符串为 Int Key 映射。
     */
    fun parseStickerConfigIntMap(cacheStr: String): Map<Int, String> {
        val rawMap = parseStickerConfigMap(cacheStr)
        if (rawMap.isEmpty()) return emptyMap()
        val result = LinkedHashMap<Int, String>(rawMap.size)
        rawMap.forEach { (idStr, url) ->
            idStr.toIntOrNull()?.let { id -> result[id] = url }
        }
        return result
    }
}
