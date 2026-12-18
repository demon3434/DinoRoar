package com.example.dinoroar.network

import kotlinx.serialization.Serializable

/**
 * C 端活跃或即将开始的蛋能量加倍活动卡片实体（与后端 ActiveEnergyBoostItemDto 一一对应）。
 */
@Serializable
data class ActiveEnergyBoostItemDto(
    val id: Int,
    val name: String,
    val description: String? = null,
    val multiplier: Double,
    val reward_scope: String = "DIARY_ALL",
    val start_time: String,
    val end_time: String,
    val weekdays_mask: String? = null,
    val daily_limit_per_user: Int = 0,
    val used_count_today: Int = 0,
    val remaining_count_today: Int? = null,
    val min_content_length: Int = 0,
    val text_preview_energy: Int = 10,
    val media_preview_energy: Int = 30
)

/**
 * C 端首页 / 写日记加倍活动摘要响应体（与后端 ActiveEnergyBoostSummaryResponse 一一对应）。
 */
@Serializable
data class ActiveEnergyBoostSummaryResponse(
    val has_active: Boolean = false,
    val primary_campaign: ActiveEnergyBoostItemDto? = null,
    val active_campaigns: List<ActiveEnergyBoostItemDto> = emptyList(),
    val upcoming_campaigns: List<ActiveEnergyBoostItemDto> = emptyList()
)

