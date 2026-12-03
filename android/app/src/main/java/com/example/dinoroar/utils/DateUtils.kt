package com.example.dinoroar.utils

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 全局日期时间格式化与解析工具。
 * 统一收口日志/人物时间戳生成、文件名时间戳生成与多格式日志时间解析。
 */
object DateUtils {

    private val parseFormats = listOf(
        "yyyy-MM-dd HH:mm:ss.SSSSSS",
        "yyyy-MM-dd HH:mm:ss.SSS",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy-MM-dd"
    )

    /** 生成本地时区 ISO-8601 时间戳（例如 `2026-12-03T18:00:00`） */
    fun nowIsoLocal(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())

    /** 生成 UTC 时区 ISO-8601 时间戳（例如 `2026-12-03T10:00:00Z`） */
    fun nowIsoUtc(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())

    /** 生成媒体/拍照临时文件命名时间戳（例如 `20261203_180000`） */
    fun nowFileTimestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    /**
     * 兼容多种后端与本地历史格式的日志时间解析。
     * 支持带微秒/毫秒、`Z` 或 `+00:00` UTC 尾缀以及本地日期时间字符串。
     */
    fun parseLogDate(timeStr: String?): Date? {
        if (timeStr.isNullOrBlank()) return null
        val clean = timeStr.trim().replace("T", " ")
        val isUtc = timeStr.endsWith("Z", ignoreCase = true) || timeStr.contains("+00:00")
        val targetStr = clean.replace("Z", "").substringBefore("+")
        for (fmt in parseFormats) {
            try {
                val sdf = SimpleDateFormat(fmt, Locale.US)
                sdf.timeZone = if (isUtc) TimeZone.getTimeZone("UTC") else TimeZone.getDefault()
                val date = sdf.parse(targetStr)
                if (date != null) return date
            } catch (_: Exception) {
            }
        }
        return null
    }

    /** 将日志时间字符串格式化为本地时区可读文本 `yyyy-MM-dd HH:mm:ss` */
    fun formatLogDateTime(timeStr: String?): String {
        val date = parseLogDate(timeStr) ?: return timeStr ?: ""
        val localSdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        localSdf.timeZone = TimeZone.getDefault()
        return localSdf.format(date)
    }
}

