package com.example.dinoroar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.UnsyncedDataSummary
import com.example.dinoroar.network.LoginAnchorDecision
import com.example.dinoroar.theme.AppThemeColors

/**
 * 全局会话凭据过期拦截弹窗（仅清除内存与会话令牌，保留原用户名回显及本地离线数据）。
 */
@Composable
fun SessionExpiredDialog(
    appColors: AppThemeColors,
    onConfirmReLogin: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { /* 强制用户交互，禁止直接点外部关闭 */ },
        title = {
            Text(
                text = "🔒 登录状态已过期",
                fontWeight = FontWeight.Bold,
                color = appColors.neonAmber
            )
        },
        text = {
            Text(
                text = "当前登录已失效，请前往登录页重新验证身份。\n\n" +
                    "原账号会自动为您填好，重新登录后，本地已写的离线日记与资料都会完整保留。",
                color = appColors.textPrimary
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirmReLogin,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.neonBlue)
            ) {
                Text("去重新登录", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = appColors.cardBg,
        titleContentColor = appColors.textPrimary,
        textContentColor = appColors.textSecondary
    )
}

/**
 * 退出登录或断开服务器前检测到全维度本地未同步数据时的防丢提醒弹窗。
 */
@Composable
fun UnsyncedLogoutWarningDialog(
    unsyncedSummary: UnsyncedDataSummary,
    isDisconnect: Boolean,
    appColors: AppThemeColors,
    onDismiss: () -> Unit,
    onConfirmForceLogout: () -> Unit
) {
    val actionTitle = if (isDisconnect) "断开服务器连接" else "退出当前账号"
    val extraScopeTip = if (isDisconnect) {
        "同时会清除当前保存的服务器地址；"
    } else {
        ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "⚠️ 还有未同步的记录",
                fontWeight = FontWeight.Bold,
                color = appColors.neonRed
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "当前账号还有以下内容尚未上传到秘密基地：",
                    color = appColors.textPrimary
                )
                Text(
                    text = formatUnsyncedBullets(unsyncedSummary),
                    color = appColors.neonAmber,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Text(
                    text = "如果现在直接$actionTitle，为了保护您的隐私并避免数据混淆，本机未同步的记录将被清空且无法恢复。${extraScopeTip}（已下载的离线语音包会为您保留）",
                    color = appColors.textSecondary,
                    fontSize = 13.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmForceLogout,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.neonRed)
            ) {
                Text("仍要清空并退出", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("先去同步", color = appColors.neonGreen, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = appColors.cardBg,
        titleContentColor = appColors.textPrimary,
        textContentColor = appColors.textSecondary
    )
}

/**
 * 401 重登或残留会话缓存下，检测到目标账号或服务器与本地归属锚点不一致时的确认弹窗。
 */
@Composable
fun LoginSessionConflictDialog(
    conflict: LoginAnchorDecision.ConflictRequiresReset,
    unsyncedSummary: UnsyncedDataSummary,
    appColors: AppThemeColors,
    onDismiss: () -> Unit,
    onConfirmResetAndLogin: () -> Unit
) {
    val changeDesc = when {
        conflict.isServerChanged && conflict.isUserChanged ->
            "您正在登录新的服务器与新账号（本机之前登录的是「${conflict.previousUsername.ifBlank { "上一账号" }}」）"
        conflict.isServerChanged ->
            "您正在连接到另一台新的服务器"
        else ->
            "您正在从「${conflict.previousUsername.ifBlank { "上一账号" }}」切换为其他账号"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "🛡️ 切换前请确认",
                fontWeight = FontWeight.Bold,
                color = appColors.neonAmber
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "$changeDesc。",
                    color = appColors.textPrimary,
                    fontWeight = FontWeight.Bold
                )
                if (unsyncedSummary.hasAnyUnsyncedData) {
                    Text(
                        text = "本机仍保留着之前未同步的记录：\n${formatUnsyncedBullets(unsyncedSummary)}",
                        color = appColors.neonRed,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                } else {
                    Text(
                        text = "本机仍留有上一次登录的本地记录与缓存。",
                        color = appColors.textSecondary,
                        fontSize = 13.sp
                    )
                }
                Text(
                    text = if (conflict.isServerChanged) {
                        "为了避免不同服务器的数据互相混淆，继续登录前会先清空本机的旧记录与缓存（已下载的离线语音包会为您保留）。"
                    } else {
                        "为了保护隐私并避免不同账号的数据混淆，继续登录前会先清空上一位账号的本机记录与缓存（已下载的离线语音包会为您保留）。"
                    },
                    color = appColors.textSecondary,
                    fontSize = 13.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmResetAndLogin,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.neonRed)
            ) {
                Text("清空旧数据并登录", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = appColors.neonBlue, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = appColors.cardBg,
        titleContentColor = appColors.textPrimary,
        textContentColor = appColors.textSecondary
    )
}

/**
 * 设置页内外网双轨地址指向两台不同服务器实例时的强阻断提示弹窗。
 */
@Composable
fun ServerEndpointsMismatchDialog(
    intranetUrl: String,
    @Suppress("UNUSED_PARAMETER") intranetServerId: String?,
    extranetUrl: String,
    @Suppress("UNUSED_PARAMETER") extranetServerId: String?,
    appColors: AppThemeColors,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "⛔ 内外网地址不匹配",
                fontWeight = FontWeight.Bold,
                color = appColors.neonRed
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "您填写的内网与外网地址都已连通，但它们指向的是两台不同的服务器，因此无法一起保存。",
                    color = appColors.textPrimary
                )
                Text(
                    text = "• 内网：$intranetUrl\n• 外网：$extranetUrl",
                    color = appColors.neonAmber,
                    fontSize = 12.sp
                )
                Text(
                    text = "请确认两处地址指向同一台秘密基地服务器（或先清空暂时不需要的一栏），避免切换网络时数据错乱。",
                    color = appColors.textSecondary,
                    fontSize = 13.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.neonBlue)
            ) {
                Text("返回修改", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = appColors.cardBg,
        titleContentColor = appColors.textPrimary,
        textContentColor = appColors.textSecondary
    )
}

/**
 * 设置页检测到目标服务器指纹与当前活跃会话不同时，引导用户确认完整环境重置。
 */
@Composable
fun ServerSwitchConfirmDialog(
    unsyncedSummary: UnsyncedDataSummary,
    unverifiedOtherChannelHint: String?,
    appColors: AppThemeColors,
    onDismiss: () -> Unit,
    onConfirmSwitch: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "🔄 确认切换服务器",
                fontWeight = FontWeight.Bold,
                color = appColors.neonAmber
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "您即将连接到一台新的秘密基地服务器，需要重新登录才能继续使用。",
                    color = appColors.textPrimary
                )
                if (unsyncedSummary.hasAnyUnsyncedData) {
                    Text(
                        text = "当前设备还有未同步的记录，切换后将被清空：\n${formatUnsyncedBullets(unsyncedSummary)}",
                        color = appColors.neonRed,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                if (!unverifiedOtherChannelHint.isNullOrBlank()) {
                    Text(
                        text = "⚠️ $unverifiedOtherChannelHint",
                        color = appColors.neonAmber,
                        fontSize = 12.sp
                    )
                }
                Text(
                    text = "确认切换后，本机将清空旧服务器的本地记录与缓存（已下载的离线语音包会为您保留），并跳转至登录页面。",
                    color = appColors.textSecondary,
                    fontSize = 13.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmSwitch,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.neonRed)
            ) {
                Text("确认切换并重新登录", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("暂不切换", color = appColors.neonGreen, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = appColors.cardBg,
        titleContentColor = appColors.textPrimary,
        textContentColor = appColors.textSecondary
    )
}

/**
 * 老版服务端未返回 `server_id`、当前活跃会话指纹缺失或离线不可达时的手动确认兜底弹窗。
 */
@Composable
fun ServerFingerprintUnknownDialog(
    isOfflineUnreachable: Boolean,
    missingActiveServerIdOnly: Boolean,
    unsyncedSummary: UnsyncedDataSummary,
    appColors: AppThemeColors,
    onSaveUrlOnly: () -> Unit,
    onSwitchAndReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val reasonText = when {
        isOfflineUnreachable ->
            "暂时无法连接到新填写的地址，系统无法自动判断这是不是原来的同一台服务器。"
        missingActiveServerIdOnly ->
            "系统暂无法自动确认新地址与当前登录的是否为同一台服务器。"
        else ->
            "目标服务器版本较旧，系统暂时无法自动判断它和当前是否为同一台服务器。"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "💡 请确认地址修改方式",
                fontWeight = FontWeight.Bold,
                color = appColors.neonAmber
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = reasonText, color = appColors.textPrimary, fontSize = 13.sp)
                if (unsyncedSummary.hasAnyUnsyncedData) {
                    Text(
                        text = "当前设备还有未同步的记录，选择重新登录将会清空：\n${formatUnsyncedBullets(unsyncedSummary)}",
                        color = appColors.neonRed,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                Text(
                    text = "请根据您的实际情况选择：\n" +
                        "• 如果只是原来的服务器更换了地址或端口，请选择「仅保存新地址」；\n" +
                        "• 如果您要切换到一台全新的服务器，请选择「切换新服务器并重新登录」（已下载的离线语音包会保留）。",
                    color = appColors.textSecondary,
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onSaveUrlOnly,
                    colors = ButtonDefaults.buttonColors(containerColor = appColors.neonBlue),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("仅保存新地址（仍是同一台）", color = Color.Black, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onSwitchAndReset,
                    colors = ButtonDefaults.buttonColors(containerColor = appColors.neonRed),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("切换新服务器并重新登录", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = appColors.textSecondary, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = appColors.cardBg,
        titleContentColor = appColors.textPrimary,
        textContentColor = appColors.textSecondary
    )
}

private fun formatUnsyncedBullets(summary: UnsyncedDataSummary): String {
    val lines = mutableListOf<String>()
    if (summary.activeLogsCount > 0) {
        lines.add("• 未上传离线日记：${summary.activeLogsCount} 篇")
    }
    if (summary.pendingDeleteLogsCount > 0) {
        lines.add("• 待同步删除日记：${summary.pendingDeleteLogsCount} 篇")
    }
    val attachmentTotal = summary.unsyncedAttachmentsCount + summary.pendingDeleteAttachmentsCount
    if (attachmentTotal > 0) {
        lines.add(
            "• 待同步多媒体附件：$attachmentTotal 个" +
                "（待上传 ${summary.unsyncedAttachmentsCount}，待删 ${summary.pendingDeleteAttachmentsCount}）"
        )
    }
    val relationTotal = summary.unsyncedPersonsCount + summary.unsyncedCategoriesCount
    if (relationTotal > 0) {
        lines.add(
            "• 待同步人物与分类：$relationTotal 项" +
                "（人物 ${summary.unsyncedPersonsCount}，分类 ${summary.unsyncedCategoriesCount}）"
        )
    }
    return lines.joinToString("\n")
}
