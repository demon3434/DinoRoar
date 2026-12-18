package com.example.dinoroar.ui.main

import com.example.dinoroar.data.local.AttachmentEntity
import com.example.dinoroar.data.local.LogWithConfig
import com.example.dinoroar.network.EnergySummaryDto
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * 首页看板蛋能量周期增量统计辅助器。
 * 在线优先采用服务端真实 `EggEnergyTransaction` 权威汇总；离线无网时平滑降级为本地日记估算。
 */
object DashboardEnergyDeltaHelper {

    fun fromServerSummary(summary: EnergySummaryDto): EnergyDeltaSummary {
        return EnergyDeltaSummary(
            today = summary.today_income,
            thisWeek = summary.week_income,
            lastWeek = summary.last_week_income,
            thisMonth = summary.month_total_income
        )
    }

    fun computeLocalFallback(
        logsList: List<LogWithConfig>,
        attachmentsList: List<AttachmentEntity>,
        today: LocalDate = LocalDate.now()
    ): EnergyDeltaSummary {
        val startOfThisWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val endOfThisWeek = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        val startOfLastWeek = startOfThisWeek.minusWeeks(1)
        val endOfLastWeek = startOfThisWeek.minusDays(1)
        val startOfThisMonth = today.with(TemporalAdjusters.firstDayOfMonth())
        val endOfThisMonth = today.with(TemporalAdjusters.lastDayOfMonth())

        val mediaLogUuids = attachmentsList.filter { !it.isDeleted }.mapNotNull { it.logUuid }.toSet()
        val activeLogs = logsList.map { it.log }.filter { !it.isDeleted }

        fun parseDate(raw: String): LocalDate? = try {
            LocalDate.parse(raw.take(10))
        } catch (_: Exception) {
            null
        }

        fun inRange(date: LocalDate?, start: LocalDate, end: LocalDate): Boolean =
            date != null && !date.isBefore(start) && !date.isAfter(end)

        fun calcEnergy(subset: List<com.example.dinoroar.data.local.LogEntity>): Int {
            val mediaCount = subset.count { it.uuid in mediaLogUuids }
            val textCount = subset.size - mediaCount
            return mediaCount * 30 + textCount * 10
        }

        return EnergyDeltaSummary(
            today = calcEnergy(activeLogs.filter { parseDate(it.incidentDate)?.isEqual(today) == true }),
            thisWeek = calcEnergy(activeLogs.filter { inRange(parseDate(it.incidentDate), startOfThisWeek, endOfThisWeek) }),
            lastWeek = calcEnergy(activeLogs.filter { inRange(parseDate(it.incidentDate), startOfLastWeek, endOfLastWeek) }),
            thisMonth = calcEnergy(activeLogs.filter { inRange(parseDate(it.incidentDate), startOfThisMonth, endOfThisMonth) })
        )
    }
}

