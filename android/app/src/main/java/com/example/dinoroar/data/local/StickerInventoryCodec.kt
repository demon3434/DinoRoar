package com.example.dinoroar.data.local

/**
 * 贴纸与画布库存编码解码纯函数工具。
 * 统一消除 UI 层重复手写 "id:count,id2:count2" 与 "setId1,setId2" 字符串解析逻辑。
 */
object StickerInventoryCodec {

    /** 解析贴纸库存串 "1001:2,1002:1" 为不可变 Map(stickerId -> count) */
    fun parseStickerInventory(raw: String): Map<Int, Int> {
        if (raw.isBlank()) return emptyMap()
        val result = LinkedHashMap<Int, Int>()
        raw.split(",").forEach { seg ->
            val trimmed = seg.trim()
            if (trimmed.isEmpty()) return@forEach
            val parts = trimmed.split(":")
            if (parts.size == 2) {
                val id = parts[0].trim().toIntOrNull()
                val count = parts[1].trim().toIntOrNull()
                if (id != null && count != null) {
                    result[id] = count
                }
            }
        }
        return result
    }

    /** 将贴纸库存 Map 序列化为标准逗号分隔字符串 */
    fun formatStickerInventory(map: Map<Int, Int>): String {
        return map.entries
            .sortedBy { it.key }
            .joinToString(",") { "${it.key}:${it.value}" }
    }

    /** 计算扣减已选贴纸队列后的实时剩余可选库存 */
    fun computeRemainingInventory(raw: String, selectedIds: List<Int>): Map<Int, Int> {
        val remaining = parseStickerInventory(raw).toMutableMap()
        selectedIds.forEach { stickerId ->
            val count = remaining[stickerId] ?: 0
            if (count > 0) {
                remaining[stickerId] = count - 1
            }
        }
        return remaining
    }

    /** 解析画布库存串 "3001,3002" 为集合，可选自动包含系统默认内置画布 ID 3001 */
    fun parseCanvasInventory(raw: String, includeDefaultBuiltin: Boolean = false): Set<Int> {
        val parsed = raw.split(",")
            .mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() }?.toIntOrNull() }
            .toMutableSet()
        if (includeDefaultBuiltin) {
            parsed.add(3001)
        }
        return parsed
    }
}

