package com.example.dinoroar.data.local

import com.example.dinoroar.network.ActiveEnergyBoostItemDto
import com.example.dinoroar.network.ActiveEnergyBoostSummaryResponse
import com.example.dinoroar.network.DinoApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 写日记加倍奖励本地实时估算结果。
 */
data class BoostRewardEstimate(
    val baseAmount: Int,
    val finalAmount: Int,
    val bonusAmount: Int,
    val appliedCampaign: ActiveEnergyBoostItemDto? = null,
    val candidateCampaign: ActiveEnergyBoostItemDto? = null,
    val charCount: Int = 0,
    val hasMedia: Boolean = false,
    val hintReason: String? = null
)

/**
 * 蛋能量加倍活动 L3 会话隔离缓存管理器（随退登/换号/切服清空，严禁混入 L1 白名单）。
 * 同时集中封装与后端 calculator.py 对齐的 `[sticker:...]` 剥离、向上取整与写日记实时试算逻辑。
 */
@Singleton
class EnergyBoostCacheStore @Inject constructor(
    private val securePrefs: SecurePrefs
) {
    /** 响应式活动摘要流，供首页看板与写日记顶部横幅订阅。 */
    val summaryFlow: Flow<ActiveEnergyBoostSummaryResponse?> = securePrefs.activeEnergyBoostJsonFlow
        .map { decode(it) }

    fun readCachedSummary(): ActiveEnergyBoostSummaryResponse? = decode(securePrefs.activeEnergyBoostJson)

    fun saveSummary(summary: ActiveEnergyBoostSummaryResponse) {
        securePrefs.activeEnergyBoostJson = jsonParser.encodeToString(summary)
    }

    /**
     * 从服务端静默刷新活跃活动摘要；携程取消异常必须原样抛出，其余网络异常平滑降级保留本地缓存。
     */
    suspend fun refreshFromServerQuietly(apiService: DinoApiService): ActiveEnergyBoostSummaryResponse? {
        return try {
            apiService.getActiveEnergyBoostsSummary().also { saveSummary(it) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val REASON_NEED_MEDIA = "NEED_MEDIA"
        const val REASON_NEED_MORE_CHARS = "NEED_MORE_CHARS"
        const val REASON_DAILY_LIMIT_REACHED = "DAILY_LIMIT_REACHED"

        private val STICKER_PLACEHOLDER_REGEX = Regex("\\[sticker:[^\\]]+\\]")
        private val jsonParser = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private fun decode(rawJson: String): ActiveEnergyBoostSummaryResponse? {
            if (rawJson.isBlank()) return null
            return try {
                jsonParser.decodeFromString<ActiveEnergyBoostSummaryResponse>(rawJson)
            } catch (_: Throwable) {
                null
            }
        }

        /** 剥离日记中的 `[sticker:...]` 贴纸占位符并去除首尾空白。 */
        fun stripStickerPlaceholders(rawText: String?): String =
            (rawText ?: "").replace(STICKER_PLACEHOLDER_REGEX, "").trim()

        /** 计算剥离贴纸占位符后的有效字数。 */
        fun effectiveCharCount(rawText: String?): Int = stripStickerPlaceholders(rawText).length

        /** 格式化倍率展示（如 2.0 -> "2"，1.5 -> "1.5"）。 */
        fun formatMultiplier(multiplier: Double): String {
            return try {
                val bd = BigDecimal.valueOf(multiplier).stripTrailingZeros()
                if (bd.scale() <= 0) bd.toBigInteger().toString() else bd.toPlainString()
            } catch (_: Throwable) {
                multiplier.toString()
            }
        }

        /** 使用 BigDecimal + CEILING 精确向上取整，与后端 Decimal.ROUND_CEILING 保持 100% 一致。 */
        fun ceilMultiply(baseAmount: Int, multiplier: Double): Int {
            return BigDecimal.valueOf(baseAmount.toLong())
                .multiply(BigDecimal.valueOf(multiplier))
                .setScale(0, RoundingMode.CEILING)
                .toInt()
        }

        /** 解析本地 Naive ISO 时间，容错空格分隔符与毫秒尾部。 */
        fun parseLocalDateTimeSafe(raw: String?): LocalDateTime? {
            if (raw.isNullOrBlank()) return null
            val normalized = raw.trim().replace(' ', 'T').take(19)
            return try {
                LocalDateTime.parse(normalized)
            } catch (_: Throwable) {
                null
            }
        }

        /** 判断目标时间是否命中星期掩码（如 "6,7" 对应周六、周日；空表示不限）。 */
        fun matchesWeekdays(mask: String?, targetTime: LocalDateTime): Boolean {
            if (mask.isNullOrBlank()) return true
            val days = mask.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            if (days.isEmpty()) return true
            return targetTime.dayOfWeek.value.toString() in days
        }

        /** 格式化星期掩码可读标签。 */
        fun formatWeekdaysMask(mask: String?): String {
            if (mask.isNullOrBlank()) return "每天"
            val days = mask.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (days.isEmpty() || days.size == 7) return "每天"
            if (days.sorted() == listOf("6", "7")) return "周六、周日"
            if (days.sorted() == listOf("1", "2", "3", "4", "5")) return "周一至周五"
            val labels = mapOf(
                "1" to "周一", "2" to "周二", "3" to "周三",
                "4" to "周四", "5" to "周五", "6" to "周六", "7" to "周日"
            )
            return days.mapNotNull { labels[it] }.joinToString("、").ifBlank { "每天" }
        }

        /** 计算剩余可用次数（无限制时返回 null）。 */
        fun remainingCountOf(campaign: ActiveEnergyBoostItemDto): Int? {
            if (campaign.daily_limit_per_user <= 0) return null
            return campaign.remaining_count_today
                ?: (campaign.daily_limit_per_user - campaign.used_count_today).coerceAtLeast(0)
        }

        /**
         * 基于缓存活动摘要对当前编辑中的日记执行实时激励试算与乐观入账估算。
         */
        fun estimateDiaryReward(
            rawContent: String?,
            hasMedia: Boolean,
            summary: ActiveEnergyBoostSummaryResponse?,
            now: LocalDateTime = LocalDateTime.now()
        ): BoostRewardEstimate {
            val baseAmount = if (hasMedia) 30 else 10
            val charCount = effectiveCharCount(rawContent)
            val rawCandidates = summary?.active_campaigns?.takeIf { it.isNotEmpty() }
                ?: listOfNotNull(if (summary?.has_active == true) summary.primary_campaign else null)

            // 筛选当前时刻处于起止时间与星期窗口内的活动
            val inWindow = rawCandidates.filter { item ->
                val start = parseLocalDateTimeSafe(item.start_time)
                val end = parseLocalDateTimeSafe(item.end_time)
                val timeOk = (start == null || !now.isBefore(start)) && (end == null || !now.isAfter(end))
                timeOk && matchesWeekdays(item.weekdays_mask, now)
            }.sortedWith(compareByDescending<ActiveEnergyBoostItemDto> { it.multiplier }.thenBy { it.id })

            if (inWindow.isEmpty()) {
                return BoostRewardEstimate(
                    baseAmount = baseAmount,
                    finalAmount = baseAmount,
                    bonusAmount = 0,
                    charCount = charCount,
                    hasMedia = hasMedia
                )
            }

            val withinQuota = inWindow.filter { (remainingCountOf(it) ?: 1) > 0 }
            if (withinQuota.isEmpty()) {
                return BoostRewardEstimate(
                    baseAmount = baseAmount,
                    finalAmount = baseAmount,
                    bonusAmount = 0,
                    candidateCampaign = inWindow.first(),
                    charCount = charCount,
                    hasMedia = hasMedia,
                    hintReason = REASON_DAILY_LIMIT_REACHED
                )
            }

            // 查找完全符合当前内容条件的最高倍率活动
            val qualified = withinQuota.firstOrNull { item ->
                val scopeOk = item.reward_scope == "DIARY_ALL" || (item.reward_scope == "DIARY_MEDIA_ONLY" && hasMedia)
                val lengthOk = charCount >= item.min_content_length
                scopeOk && lengthOk
            }

            if (qualified != null) {
                val finalAmt = ceilMultiply(baseAmount, qualified.multiplier)
                return BoostRewardEstimate(
                    baseAmount = baseAmount,
                    finalAmount = finalAmt,
                    bonusAmount = (finalAmt - baseAmount).coerceAtLeast(0),
                    appliedCampaign = qualified,
                    candidateCampaign = qualified,
                    charCount = charCount,
                    hasMedia = hasMedia
                )
            }

            // 未完全达标时挑选最高倍率潜在活动给出激励引导提示
            val topCandidate = withinQuota.first()
            val reason = when {
                topCandidate.reward_scope == "DIARY_MEDIA_ONLY" && !hasMedia -> REASON_NEED_MEDIA
                charCount < topCandidate.min_content_length -> REASON_NEED_MORE_CHARS
                else -> null
            }
            return BoostRewardEstimate(
                baseAmount = baseAmount,
                finalAmount = baseAmount,
                bonusAmount = 0,
                candidateCampaign = topCandidate,
                charCount = charCount,
                hasMedia = hasMedia,
                hintReason = reason
            )
        }
    }
}

