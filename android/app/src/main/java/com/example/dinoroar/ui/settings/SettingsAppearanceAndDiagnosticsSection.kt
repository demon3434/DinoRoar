package com.example.dinoroar.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.theme.ThemeList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 主题颜色选择设置区块。
 */
@Composable
fun ThemeSelectSettingsSection(
    securePrefs: SecurePrefs,
    textPrimary: Color,
    neonBlue: Color,
    neonGreen: Color,
    neonAmber: Color,
    cardBg: Color,
    onThemeChanged: (Int) -> Unit
) {
    val context = LocalContext.current
    Text(
        text = "🎨 可选主题色列表 (点击应用)",
        color = textPrimary,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace
    )

    ThemeList.forEach { theme ->
        val isSelected = theme.id == securePrefs.currentThemeId
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = cardBg),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) neonBlue else Color.Transparent,
                    shape = RoundedCornerShape(12.dp)
                )
                .clickable {
                    securePrefs.currentThemeId = theme.id
                    onThemeChanged(theme.id)
                    Toast.makeText(context, "已切换主题: ${theme.name}", Toast.LENGTH_SHORT).show()
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(theme.darkBg)
                            .border(1.dp, Color.Gray.copy(alpha = 0.5f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(theme.neonBlue))
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = theme.name,
                        color = textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(theme.neonBlue))
                    Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(theme.neonGreen))
                    Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(theme.neonAmber))
                }
            }
        }
    }
}

/**
 * 诊断与调试日志查看、刷新与复制设置区块。
 */
@Composable
fun DiagnosticLogSettingsSection(
    textPrimary: Color,
    textSecondary: Color,
    neonBlue: Color,
    neonRed: Color,
    neonAmber: Color,
    cardBg: Color
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = 本次运行日志, 1 = 历史黑匣子留存
    var logsText by remember { mutableStateOf(DiagnosticLogger.getLogs()) }

    suspend fun loadLogsForTab(tab: Int): String = withContext(Dispatchers.IO) {
        if (tab == 0) DiagnosticLogger.getLogs() else DiagnosticLogger.getPersistedLogs()
    }

    LaunchedEffect(selectedTab) {
        logsText = loadLogsForTab(selectedTab)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "📋 诊断与崩溃黑匣子",
            color = textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    coroutineScope.launch {
                        logsText = loadLogsForTab(selectedTab)
                        Toast.makeText(context, "日志已刷新", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = neonBlue),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text("刷新", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = {
                    coroutineScope.launch {
                        withContext(Dispatchers.IO) { DiagnosticLogger.clear() }
                        logsText = ""
                        Toast.makeText(context, "内存与磁盘黑匣子日志已清空", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = neonRed),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text("清空", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf("本次运行日志", "历史黑匣子留存").forEachIndexed { index, label ->
            FilterChip(
                selected = selectedTab == index,
                onClick = { selectedTab = index },
                label = {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = neonBlue.copy(alpha = 0.25f),
                    selectedLabelColor = neonBlue,
                    labelColor = textSecondary
                )
            )
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (logsText.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val emptyTip = if (selectedTab == 0) {
                        "本次运行暂未记录到关键轨迹或异常日志"
                    } else {
                        "磁盘黑匣子（diag_current.log / diag_prev.log）暂无持久化留存记录"
                    }
                    Text(emptyTip, color = textSecondary, fontSize = 13.sp)
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(350.dp)
                        .border(1.dp, textSecondary.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                        .padding(8.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                ) {
                    Text(
                        text = logsText,
                        color = textPrimary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val title = if (selectedTab == 0) "DinoRoar Runtime Logs" else "DinoRoar BlackBox Logs"
                    val clip = ClipData.newPlainText(title, logsText)
                    clipboard.setPrimaryClip(clip)
                    Toast.makeText(context, "日志已复制到剪贴板，请粘贴发给我！", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = neonAmber),
                modifier = Modifier.fillMaxWidth(),
                enabled = logsText.isNotEmpty()
            ) {
                val copyLabel = if (selectedTab == 0) "一键复制本次运行日志" else "一键复制历史黑匣子日志"
                Text(copyLabel, color = Color.Black, fontWeight = FontWeight.Bold)
            }
        }
    }
}

