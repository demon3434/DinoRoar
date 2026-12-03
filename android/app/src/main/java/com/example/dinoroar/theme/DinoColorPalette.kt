package com.example.dinoroar.theme

import androidx.compose.ui.graphics.Color

/** 人物标签前景色与柔和背景色二元组 */
data class DinoColor(val bg: Color, val text: Color)

/**
 * 全局关系人物高亮标签色板与 macOS Finder 圆形标色映射。
 * 统一服务于日记详情、日记编辑、首页看板/筛选与人物管理模块。
 */
object DinoColorPalette {

    val allColorTags: List<String> = listOf(
        "red", "orange", "yellow", "green", "blue", "purple", "gray"
    )

    val macOSColorMap: Map<String, Color> = linkedMapOf(
        "red" to Color(0xFFFF3B30),
        "orange" to Color(0xFFFF9500),
        "yellow" to Color(0xFFFFCC00),
        "green" to Color(0xFF34C759),
        "blue" to Color(0xFF007AFF),
        "purple" to Color(0xFFAF52DE),
        "gray" to Color(0xFF8E8E93)
    )

    fun getColorByTag(tag: String?): DinoColor {
        return when (tag) {
            "red" -> DinoColor(Color(0xFFFFEBEE), Color(0xFFD32F2F))
            "orange" -> DinoColor(Color(0xFFFFF3E0), Color(0xFFE65100))
            "yellow" -> DinoColor(Color(0xFFFFFDE7), Color(0xFFFBC02D))
            "green" -> DinoColor(Color(0xFFE8F5E9), Color(0xFF388E3C))
            "blue" -> DinoColor(Color(0xFFE3F2FD), Color(0xFF1976D2))
            "purple" -> DinoColor(Color(0xFFF3E5F5), Color(0xFF7B1FA2))
            else -> DinoColor(Color(0xFFF5F5F5), Color(0xFF616161))
        }
    }
}

