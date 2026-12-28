package com.example.dinoroar.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.local.AiPhotoPlayEntity
import com.example.dinoroar.network.AiChildStatusDto
import com.example.dinoroar.network.AiPhotoPlayQueuedLogSummaryDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Locale

internal data class PhotoPlayModeSpec(
    val code: String,
    val label: String,
    val ctaTemplate: String,
    val desc: String
)

internal val PHOTO_PLAY_MODE_SPECS = listOf(
    PhotoPlayModeSpec("voice", "💬 配台词", "请{name}来配台词", "让画面里最抢镜的主角开口说 2 句鲜活独白"),
    PhotoPlayModeSpec("detective", "🔍 大侦探", "请{name}来破案", "盯住照片里的真实小细节，抛一个俏皮观察猜谜"),
    PhotoPlayModeSpec("encyclopedia", "🏛️ 图鉴卡", "颁一张图鉴卡", "自动颁出博物/风景/运动/舞台/展品/战报纪念卡"),
    PhotoPlayModeSpec("mini_story", "📖 3句小番外", "写 3 句小番外", "围绕日记真实场景，编写轻松有趣的 3 句日常花絮")
)

private val cardJson = Json { ignoreUnknownKeys = true }

internal fun formatPhotoPlayDraftChoiceLabel(
    status: AiChildStatusDto?,
    choice: StyleSelectionChoice
): String {
    if (choice.mode != "fixed" || choice.templateId == null) {
        return "🎲 随机风格"
    }
    val found = status?.availableTemplates?.firstOrNull { it.id == choice.templateId }
    return found?.let { it.badgeDisplay.ifBlank { "${it.badgeEmoji} ${it.badgeLabel}".trim() } }
        ?.takeIf { it.isNotBlank() }
        ?: "🎨 指定作家"
}

internal fun buildStagedWaitingMessage(
    companionName: String,
    taskStatus: String,
    elapsedSec: Int
): String {
    if (taskStatus == "sleeping") {
        return "${companionName}正在打盹休息，醒来后会第一时间写好并提醒你～"
    }
    if (taskStatus == "pending") {
        return if (elapsedSec >= 5) {
            "正在排队轮候中（已等待 ${elapsedSec} 秒），前面写完马上就轮到你～"
        } else {
            "已排上队啦！可以切换看别的花样或先关图逛逛，写好我叫你～"
        }
    }
    return when {
        elapsedSec < 3 -> "${companionName}正把放大镜擦得亮晶晶…（${elapsedSec}s）"
        elapsedSec < 8 -> "发现画面里有个有意思的地方，正在仔细琢磨…（${elapsedSec}s）"
        elapsedSec < 15 -> "正在请出作家朋友帮忙润色台词…（${elapsedSec}s）"
        else -> "马上写好啦～也可以先关掉图片逛别的，写好我叫你（${elapsedSec}s）"
    }
}

internal fun resolveTaskElapsedSeconds(
    localStartMs: Long?,
    startedAtIso: String?,
    createdAtIso: String?,
    nowMs: Long
): Int {
    val startMs = if (localStartMs != null && localStartMs > 0L) {
        localStartMs
    } else {
        parseIsoMillis(startedAtIso) ?: parseIsoMillis(createdAtIso) ?: return 0
    }
    return ((nowMs - startMs) / 1000L).toInt().coerceAtLeast(0)
}

private fun parseIsoMillis(raw: String?): Long? {
    val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val normalized = cleaned.replace("T", " ").substringBefore(".").substringBefore("Z").trim()
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(normalized)?.time
    }.getOrNull()
}

/**
 * 操作方式 A 防误触准备卡：未解锁花样先展示说明、默认随机风格胶囊与召唤按钮。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhotoPlayReadyCard(
    spec: PhotoPlayModeSpec,
    companionName: String,
    styleLabel: String,
    canTrigger: Boolean,
    canSwitchStyle: Boolean,
    onOpenStylePicker: () -> Unit,
    onSummon: () -> Unit
) {
    val ctaText = spec.ctaTemplate.replace("{name}", companionName)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
            .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.30f), RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "${spec.label} · 还没解锁这个花样",
            color = Color(0xFFFDE68A),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = spec.desc,
            color = Color.White.copy(alpha = 0.86f),
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.White.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                modifier = if (canSwitchStyle) Modifier.clickable(onClick = onOpenStylePicker) else Modifier
            ) {
                Text(
                    text = if (canSwitchStyle) "风格：$styleLabel ▾" else "风格：$styleLabel",
                    color = Color.White.copy(alpha = 0.94f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            if (canTrigger) {
                Button(
                    onClick = onSummon,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFF59E0B),
                        contentColor = Color(0xFF1F2937)
                    ),
                    modifier = Modifier.clip(RoundedCornerShape(999.dp))
                ) {
                    Text(text = ctaText, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Text(
                    text = "只读存档模式暂不可生成新花样",
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 11.5.sp
                )
            }
        }
    }
}

/**
 * 分阶段拟人等待条 / 重刷紧凑进度条（含停止按钮）。
 */
@Composable
internal fun PhotoPlayWaitingBar(
    taskStatus: String,
    companionName: String,
    elapsedSec: Int,
    compact: Boolean,
    onStop: () -> Unit
) {
    val isSleeping = taskStatus == "sleeping"
    val bg = if (isSleeping) Color(0xFF334155).copy(alpha = 0.72f) else Color(0xFF78350F).copy(alpha = 0.45f)
    val bd = if (isSleeping) Color(0xFF94A3B8).copy(alpha = 0.45f) else Color(0xFFF59E0B).copy(alpha = 0.48f)
    val text = buildStagedWaitingMessage(companionName, taskStatus, elapsedSec)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(10.dp))
            .border(1.dp, bd, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = if (compact) 7.dp else 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSleeping) {
            Text(text = "🌙", fontSize = 14.sp)
        } else {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 1.8.dp,
                color = Color(0xFFFBBF24)
            )
        }
        Text(
            text = text,
            color = Color(0xFFFEF3C7),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.weight(1f)
        )
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color(0xFFEF4444).copy(alpha = 0.24f),
            border = BorderStroke(1.dp, Color(0xFFFCA5A5).copy(alpha = 0.55f)),
            modifier = Modifier.clickable(onClick = onStop)
        ) {
            Text(
                text = "⏹ 停止",
                color = Color(0xFFFEE2E2),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.5.dp)
            )
        }
    }
}

/**
 * 配额撞限就地解堵卡片：列出当前排队日记并支持逐篇停止释放名额。
 */
@Composable
internal fun PhotoPlayQuotaBlockCard(
    message: String,
    queuedLogs: List<AiPhotoPlayQueuedLogSummaryDto>,
    onCancelLog: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF7C2D12).copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .border(1.dp, Color(0xFFFB923C).copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(
            text = "🚦 $message",
            color = Color(0xFFFFEDD5),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 18.sp
        )
        queuedLogs.forEach { lg ->
            val sub = buildString {
                if (lg.incidentDate.isNotBlank()) append("${lg.incidentDate} · ")
                append("${lg.totalActiveCount} 个花样排队中")
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.24f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = lg.logTitle.ifBlank { "无标题日记" },
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = sub,
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 11.sp
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFFEF4444).copy(alpha = 0.28f),
                    border = BorderStroke(1.dp, Color(0xFFFCA5A5).copy(alpha = 0.55f)),
                    modifier = Modifier.clickable { onCancelLog(lg.logUuid) }
                ) {
                    Text(
                        text = "⏹ 停止",
                        color = Color(0xFFFEE2E2),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

/**
 * 已解锁看图互动结果卡（重刷排队期间保留旧文展示并隐藏操作按钮）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhotoPlayResultCard(
    item: AiPhotoPlayEntity,
    companionName: String,
    canTrigger: Boolean,
    canSwitchStyle: Boolean,
    isBusyMode: Boolean,
    localReactionReply: String?,
    onOpenWriterIntro: () -> Unit,
    onRefresh: () -> Unit,
    onOpenStylePicker: () -> Unit,
    onReactionSelect: (String) -> Unit
) {
    val extraObj = remember(item.extraJson) {
        runCatching { cardJson.decodeFromString<JsonObject>(item.extraJson) }
            .getOrDefault(JsonObject(emptyMap()))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.headline.ifBlank { item.lensLabel },
                    color = Color(0xFFFDE68A),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
                AiWriterStyleBadge(
                    badge = item.templateBadge.ifBlank { DEFAULT_WRITER_BADGE },
                    darkSurface = true,
                    onClick = onOpenWriterIntro
                )
            }
            if (canTrigger && !isBusyMode) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🔄 换一句",
                        color = Color(0xFF93C5FD),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onRefresh)
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                    if (canSwitchStyle) {
                        Text(
                            text = "🎨 换风格",
                            color = Color(0xFF93C5FD),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onOpenStylePicker)
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
        Text(
            text = item.contentText,
            color = Color.White.copy(alpha = 0.95f),
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
        val stars = extraObj["stars"]?.jsonPrimitive?.intOrNull
        val funFact = extraObj["fun_fact"]?.jsonPrimitive?.content
        if (stars != null || !funFact.isNullOrBlank()) {
            val starText = stars?.let { "★".repeat(it.coerceIn(1, 5)) + " " }.orEmpty()
            Text(
                text = "$starText${funFact.orEmpty()}".trim(),
                color = Color(0xFFA7F3D0),
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
        val reactionsArr = extraObj["reactions"]?.let { runCatching { it.jsonArray }.getOrNull() }
        if (reactionsArr != null && reactionsArr.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                reactionsArr.take(3).forEach { elem ->
                    val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@forEach
                    val lbl = obj["label"]?.jsonPrimitive?.content.orEmpty()
                    val rpl = obj["reply"]?.jsonPrimitive?.content.orEmpty()
                    if (lbl.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.14f),
                            modifier = Modifier.clickable { onReactionSelect(rpl) }
                        ) {
                            Text(
                                text = lbl,
                                color = Color.White,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
            if (!localReactionReply.isNullOrBlank()) {
                Text(
                    text = "🦕 $companionName：$localReactionReply",
                    color = Color(0xFFFDE68A),
                    fontSize = 12.sp
                )
            }
        }
    }
}

