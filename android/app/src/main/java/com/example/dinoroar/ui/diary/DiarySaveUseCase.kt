package com.example.dinoroar.ui.diary

import android.util.Log
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.AttachmentEntity
import com.example.dinoroar.data.local.EnergyBoostCacheStore
import com.example.dinoroar.data.local.LogCanvasEntity
import com.example.dinoroar.data.local.LogEntity
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StickerInventoryCodec
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.ui.main.StickerInfo
import com.example.dinoroar.utils.DateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * 保存日记所需参数快照。
 */
data class DiarySaveParams(
    val editingLogUuid: String?,
    val isEditMode: Boolean,
    val title: String,
    val content: String,
    val ownThoughts: String,
    val selectedMoodDinoId: Int,
    val selectedPersonUuids: Set<String>,
    val stickers: List<StickerInfo>,
    val canvasInstanceId: Int?,
    val canvasAspectRatio: String,
    val canvasImageUrl: String? = null,
    val initialAttachments: List<AttachmentEntity>,
    val tempAttachments: List<TempAttachment>,
    val recordedFilesCount: Int,
    val skipSync: Boolean
)

/**
 * 日记保存结果封装。
 */
sealed class DiarySaveResult {
    data class Success(
        val rewardedDinoId: Int?,
        val estimatedEnergy: Int = 0,
        val boostBonusEnergy: Int = 0,
        val boostMultiplier: Double? = null,
        val boostCampaignName: String? = null
    ) : DiarySaveResult()
    data class Failure(val message: String) : DiarySaveResult()
}

/**
 * 日记保存核心业务用例：
 * 负责表单前置校验、多媒体附件增删清理、实体持久化、守护蛋能量与贴纸库存事务更新及后台同步调度。
 */
class DiarySaveUseCase(
    private val repository: DataRepository,
    private val syncManager: SyncManager,
    private val securePrefs: SecurePrefs
) {

    fun validate(params: DiarySaveParams): String? {
        if (params.title.trim().isBlank()) {
            return "日记标题不能为空哦！请先填写一个日记标题～"
        }
        if (params.content.trim().isBlank()) {
            return "事情经过不能为空哦！请倾诉你此刻的经过～"
        }
        if (params.tempAttachments.any { it.status == "compressing" }) {
            return "💡 记忆正在整理中，请等小恐龙打包完成哦～"
        }
        return null
    }

    suspend fun execute(params: DiarySaveParams): DiarySaveResult = withContext(Dispatchers.IO) {
        try {
            val isExistingEdit = params.editingLogUuid != null && params.isEditMode
            val logUuid = if (isExistingEdit) params.editingLogUuid else UUID.randomUUID().toString()
            val timeStamp = DateUtils.nowIsoLocal()

            // 1. 清理已被物理删除的附件
            syncDeletedAttachments(params.initialAttachments, params.tempAttachments)

            // 2. 插入新附带或更新标题修改过的附件
            upsertAttachments(logUuid, timeStamp, params.initialAttachments, params.tempAttachments)

            // 3. 构建日记实体并保存
            val currentLog = if (isExistingEdit) repository.getLogByUuid(logUuid) else null
            val createdAtVal = currentLog?.createdAt ?: timeStamp
            val versionVal = if (isExistingEdit) (currentLog?.version ?: 1) + 1 else 1

            val cleanedContent = sanitizeMultilineText(params.content)
            val cleanedOwnThoughts = sanitizeMultilineText(params.ownThoughts)
            val stickersStr = serializeStickers(params.stickers)
            val finalContent = cleanedContent + (if (stickersStr.isNotEmpty()) "\n$stickersStr" else "")

            // 新建日记结合 L3 加倍活动缓存结算乐观蛋能量及随机贴纸奖励（非树洞同步后与服务端权威账本自动对齐）
            val rewardOutcome = settleEnergyAndStickerReward(
                isEditMode = params.isEditMode,
                rawContent = cleanedContent,
                hasMedia = (params.tempAttachments.size + params.recordedFilesCount) > 0
            )

            val logEntity = LogEntity(
                uuid = logUuid,
                title = params.title.trim(),
                incidentDate = createdAtVal,
                moodDinoId = params.selectedMoodDinoId,
                content = finalContent,
                ownThoughts = cleanedOwnThoughts,
                createdAt = createdAtVal,
                updatedAt = timeStamp,
                isDeleted = false,
                isSynced = false,
                version = versionVal,
                isLocalOnly = params.skipSync
            )
            repository.insertLog(logEntity, params.selectedPersonUuids.toList())

            // 4. 保存背景画布关联关系（同时独立持久化 canvasImageUrl，确保画布停用或跨服后存量日记永不裂图）
            val validCanvasId = params.canvasInstanceId?.takeIf { it > 0 }
            val validCanvasUrl = if (validCanvasId != null) {
                params.canvasImageUrl?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            repository.insertLogCanvas(
                LogCanvasEntity(
                    logUuid = logUuid,
                    canvasInstanceId = validCanvasId,
                    canvasAspectRatio = params.canvasAspectRatio,
                    canvasImageUrl = validCanvasUrl
                )
            )

            // 5. 贴纸库存的扣减与奖励入库（统一复用 StickerInventoryCodec）
            updateStickerInventory(finalContent = finalContent, rewardedDinoId = rewardOutcome.rewardedDinoId)

            // 6. 调度后台同步
            if (!params.skipSync) {
                syncManager.scheduleBackgroundSync()
            }

            DiarySaveResult.Success(
                rewardedDinoId = rewardOutcome.rewardedDinoId,
                estimatedEnergy = rewardOutcome.estimatedEnergy,
                boostBonusEnergy = rewardOutcome.boostBonusEnergy,
                boostMultiplier = rewardOutcome.boostMultiplier,
                boostCampaignName = rewardOutcome.boostCampaignName
            )
        } catch (e: Exception) {
            Log.e("DiarySaveUseCase", "保存日记失败", e)
            DiarySaveResult.Failure(e.message ?: "未知保存错误")
        }
    }

    private suspend fun syncDeletedAttachments(
        initialAttachments: List<AttachmentEntity>,
        tempAttachments: List<TempAttachment>
    ) {
        val currentUuids = tempAttachments.map { it.uuid }
        initialAttachments.forEach { initialAtt ->
            if (initialAtt.uuid !in currentUuids) {
                repository.softDeleteAttachment(initialAtt.uuid)
                initialAtt.localFilePath?.let { path ->
                    try {
                        val file = File(path)
                        if (file.exists()) {
                            file.delete()
                        }
                    } catch (e: Exception) {
                        Log.e("DiarySaveUseCase", "清理本地物理文件失败: $path", e)
                    }
                }
            }
        }
    }

    private suspend fun upsertAttachments(
        logUuid: String,
        timeStamp: String,
        initialAttachments: List<AttachmentEntity>,
        tempAttachments: List<TempAttachment>
    ) {
        tempAttachments.forEach { temp ->
            val existing = initialAttachments.find { it.uuid == temp.uuid }
            if (existing == null) {
                if (temp.status == "ready" && temp.file != null) {
                    val attachment = AttachmentEntity(
                        uuid = temp.uuid,
                        logUuid = logUuid,
                        fileName = temp.file.name,
                        mimeType = when (temp.type) {
                            AttachmentType.IMAGE -> "image/jpeg"
                            AttachmentType.VIDEO -> "video/mp4"
                            AttachmentType.AUDIO -> "audio/m4a"
                        },
                        fileSize = temp.file.length(),
                        localFilePath = temp.file.absolutePath,
                        remoteUrl = null,
                        createdAt = timeStamp,
                        isDeleted = false,
                        isSynced = false,
                        title = temp.title,
                        md5 = temp.md5
                    )
                    repository.insertAttachment(attachment)
                }
            } else if (existing.title != temp.title) {
                repository.insertAttachment(
                    existing.copy(
                        title = temp.title,
                        isSynced = false
                    )
                )
            }
        }
    }

    private fun serializeStickers(stickers: List<StickerInfo>): String =
        stickers.joinToString("") {
            "[sticker:${it.dinoId}:${"%.1f".format(Locale.US, it.x)},${"%.1f".format(Locale.US, it.y)}," +
                "${"%.2f".format(Locale.US, it.scale)},${"%.1f".format(Locale.US, it.rotation)}," +
                "${if (it.flipH) 1 else 0},${if (it.flipV) 1 else 0}]"
        }

    private data class RewardSettlementOutcome(
        val rewardedDinoId: Int? = null,
        val estimatedEnergy: Int = 0,
        val boostBonusEnergy: Int = 0,
        val boostMultiplier: Double? = null,
        val boostCampaignName: String? = null
    )

    private fun settleEnergyAndStickerReward(
        isEditMode: Boolean,
        rawContent: String,
        hasMedia: Boolean
    ): RewardSettlementOutcome {
        if (isEditMode) return RewardSettlementOutcome()
        val cachedSummary = EnergyBoostCacheStore(securePrefs).readCachedSummary()
        val estimate = EnergyBoostCacheStore.estimateDiaryReward(
            rawContent = rawContent,
            hasMedia = hasMedia,
            summary = cachedSummary
        )
        val oldEnergy = securePrefs.eggEnergy
        val newEnergy = oldEnergy + estimate.finalAmount
        securePrefs.eggEnergy = newEnergy
        val randomDino = if (newEnergy / 100 > oldEnergy / 100) (1..11).random() else null
        return RewardSettlementOutcome(
            rewardedDinoId = randomDino,
            estimatedEnergy = estimate.finalAmount,
            boostBonusEnergy = estimate.bonusAmount,
            boostMultiplier = estimate.appliedCampaign?.multiplier,
            boostCampaignName = estimate.appliedCampaign?.name
        )
    }

    private fun updateStickerInventory(finalContent: String, rewardedDinoId: Int?) {
        val invMap = StickerInventoryCodec
            .parseStickerInventory(securePrefs.stickerInventory)
            .filterValues { it > 0 }
            .toMutableMap()

        if (rewardedDinoId != null) {
            invMap[rewardedDinoId] = (invMap[rewardedDinoId] ?: 0) + 1
        }

        val usedStickerIds = parseStickerList(finalContent).mapNotNull { it.dinoId.trim().toIntOrNull() }
        usedStickerIds.forEach { usedId ->
            val currentCnt = invMap[usedId] ?: 0
            if (currentCnt > 1) {
                invMap[usedId] = currentCnt - 1
            } else {
                invMap.remove(usedId)
            }
        }

        val newInvStr = StickerInventoryCodec.formatStickerInventory(invMap)
        securePrefs.stickerInventory = newInvStr
        securePrefs.lastSyncedInventory = newInvStr
    }
}

