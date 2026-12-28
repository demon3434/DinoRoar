package com.example.dinoroar.ui.ai.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.ai.AiSearchViewModel
import com.example.dinoroar.ui.ai.MaterialSearchTab

/**
 * 「作文要求」多行长段输入面板（最长 600 字，配合常驻语音灵动岛保留标点断句）。
 * 深度主机离线或账号未启用时展示温和引导与一键切回「按标签找 / 搜关键词」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaterialPromptSearchPane(
    companionName: String,
    companionEnabled: Boolean,
    promptQuery: String,
    isOnline: Boolean,
    deepAvailable: Boolean,
    unavailableHint: String?,
    isSearching: Boolean,
    onPromptChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onJumpTab: (MaterialSearchTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val canSubmit = !isSearching && isOnline && deepAvailable

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = promptQuery,
            onValueChange = onPromptChange,
            placeholder = {
                Text(
                    "描述一下你想找的素材需求，例如：写一件让我从紧张到释然的事情，最好有细腻的动作描写。",
                    fontSize = 12.5.sp
                )
            },
            minLines = 3,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${promptQuery.length} / ${AiSearchViewModel.MAX_PROMPT_LENGTH} 字",
                color = appColors.textSecondary,
                fontSize = 11.5.sp
            )
            Button(
                onClick = onSubmit,
                enabled = canSubmit,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = appColors.neonGreen,
                    contentColor = Color.Black,
                    disabledContainerColor = Color.Gray.copy(alpha = 0.2f),
                    disabledContentColor = Color.Gray.copy(alpha = 0.7f)
                )
            ) {
                if (isSearching) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = appColors.neonGreen)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("${companionName}思考中…", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Default.SmartToy, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("请${companionName}挑素材", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (!isOnline || !deepAvailable) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = appColors.cardBg,
                border = BorderStroke(1.dp, appColors.neonAmber.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val hint = when {
                        !isOnline -> "当前手机离线，联网后就能让${companionName}帮你深度挑素材啦～"
                        !unavailableHint.isNullOrBlank() -> unavailableHint
                        else -> "${companionName}当前正在打盹，可先切换其他模式快速查找"
                    }
                    Text(
                        text = (if (companionEnabled) "💤 " else "📚 ") + hint,
                        color = appColors.textSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onJumpTab(MaterialSearchTab.TAGS) },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("🏷️ 去按标签找", fontSize = 11.5.sp)
                        }
                        OutlinedButton(
                            onClick = { onJumpTab(MaterialSearchTab.KEYWORD) },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("🔎 去搜关键词", fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AiSearchViewModel.PROMPT_QUICK_EXAMPLES.forEach { ex ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = appColors.cardBg,
                    border = BorderStroke(1.dp, appColors.neonGreen.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onPromptChange(ex) }
                ) {
                    Text(
                        text = "✨ ${ex.take(12)}…",
                        color = appColors.neonGreen,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

