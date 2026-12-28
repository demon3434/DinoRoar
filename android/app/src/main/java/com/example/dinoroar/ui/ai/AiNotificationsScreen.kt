package com.example.dinoroar.ui.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.data.local.AiNotificationEntity
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.data.sync.AiNotificationCoordinator
import com.example.dinoroar.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 独立全屏写作伙伴提醒页面（点击顶栏小铃铛进入）。
 * 默认展示「待阅」列表，支持切换查看「全部」、一键全部已读与点击直达对应日记详情。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiNotificationsScreen(
    aiRepository: AiRepository,
    aiNotificationCoordinator: AiNotificationCoordinator,
    onNavigateBack: () -> Unit,
    onNavigateToDetail: (logUuid: String, attachmentUuid: String?, playMode: String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val scope = rememberCoroutineScope()

    val status by aiRepository.statusFlow.collectAsStateWithLifecycle()
    val allNotifications by aiRepository.notificationsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val companionName = status?.companionName?.takeIf { it.isNotBlank() } ?: "小恐龙"

    var showAll by rememberSaveable { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }

    val unreadList = remember(allNotifications) { allNotifications.filter { !it.isRead } }
    val displayList = if (showAll) allNotifications else unreadList

    LaunchedEffect(Unit) {
        isRefreshing = true
        aiRepository.pullUnpushedNotifications()
        aiNotificationCoordinator.onAppForeground()
        isRefreshing = false
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = appColors.darkBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = appColors.cardBg),
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = appColors.neonAmber
                        )
                    }
                },
                title = {
                    Text(
                        text = "🔔 ${companionName}的提醒",
                        color = appColors.neonAmber,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    if (unreadList.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                val ids = unreadList.map { it.id }
                                scope.launch { aiRepository.markNotificationsRead(ids) }
                            }
                        ) {
                            Text("全部已读", color = appColors.neonGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(
                        enabled = !isRefreshing,
                        onClick = {
                            scope.launch {
                                isRefreshing = true
                                aiRepository.pullUnpushedNotifications()
                                isRefreshing = false
                            }
                        }
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = appColors.neonAmber
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "刷新",
                                tint = appColors.neonAmber
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = !showAll,
                    onClick = { showAll = false },
                    label = { Text("待阅 (${unreadList.size})", fontWeight = FontWeight.SemiBold) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = appColors.neonAmber.copy(alpha = 0.2f),
                        selectedLabelColor = appColors.neonAmber
                    )
                )
                FilterChip(
                    selected = showAll,
                    onClick = { showAll = true },
                    label = { Text("全部 (${allNotifications.size})", fontWeight = FontWeight.SemiBold) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = appColors.neonBlue.copy(alpha = 0.18f),
                        selectedLabelColor = appColors.neonBlue
                    )
                )
            }

            if (displayList.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = if (showAll) {
                                "暂时还没有收到${companionName}的提醒，写完新日记后会第一时间出现在这里哦！"
                            } else {
                                "太棒啦，待阅提醒都看完喽！"
                            },
                            color = appColors.textSecondary,
                            fontSize = 14.sp,
                            lineHeight = 21.sp
                        )
                        if (!showAll && allNotifications.isNotEmpty()) {
                            TextButton(onClick = { showAll = true }) {
                                Text("查看全部历史提醒 (${allNotifications.size})", color = appColors.neonBlue, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(displayList, key = { it.id }) { item ->
                        NotificationCardItem(
                            item = item,
                            onClick = {
                                if (!item.isRead) {
                                    scope.launch { aiRepository.markNotificationsRead(listOf(item.id)) }
                                }
                                onNavigateToDetail(
                                    item.logUuid,
                                    if (item.notifType == "photo_play") item.attachmentUuid else null,
                                    if (item.notifType == "photo_play") item.playMode else null
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationCardItem(
    item: AiNotificationEntity,
    onClick: () -> Unit
) {
    val appColors = LocalAppColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (!item.isRead) appColors.neonAmber.copy(alpha = 0.09f) else appColors.cardBg,
        border = BorderStroke(
            1.dp,
            if (!item.isRead) appColors.neonAmber.copy(alpha = 0.38f) else Color.Gray.copy(alpha = 0.2f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            if (!item.isRead) {
                Box(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(8.dp)
                        .background(appColors.neonAmber, CircleShape)
                )
                Spacer(modifier = Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    color = appColors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = if (!item.isRead) FontWeight.Bold else FontWeight.Medium
                )
                if (item.previewText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = item.previewText,
                        color = appColors.textSecondary,
                        fontSize = 12.5.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 18.sp
                    )
                }
                if (item.createdAt.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = item.createdAt,
                        color = Color.Gray,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

