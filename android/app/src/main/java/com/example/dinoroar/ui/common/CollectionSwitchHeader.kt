package com.example.dinoroar.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.voice.DinoVoiceIslandOverlay
import com.example.dinoroar.ui.common.voice.rememberSingleFieldVoiceController
import com.example.dinoroar.ui.diary.CollectionMallCardModel

/**
 * 商城 B1 下钻专场顶部切换栏：
 * 提供 `← 全部合集` 返回入口与 `合集名 ▾` 同窗搜索下拉触发器，切换时不销毁购物车。
 */
@Composable
fun CollectionSwitchHeader(
    activeCollection: CollectionMallCardModel?,
    accentColor: Color,
    onBackToWall: () -> Unit,
    onOpenSwitcher: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current

    Surface(
        color = appColors.cardBg.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = accentColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                modifier = Modifier.clickable(onClick = onBackToWall)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回合集墙",
                        tint = accentColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "全部合集",
                        color = accentColor,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.White.copy(alpha = 0.06f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.clickable(onClick = onOpenSwitcher)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = activeCollection?.name ?: "切换合集",
                        color = appColors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 170.dp)
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "切换合集",
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * 商城同窗合集快速搜索下拉覆盖层：
 * - 仅在展开下拉时显示，并通过同窗兄弟节点动态浮现语音灵动岛；
 * - 配合 `.imePadding()` 自动收缩列表区并避让软键盘与灵动岛，杜绝跨窗遮挡。
 */
@Composable
fun CollectionSwitcherDropdownOverlay(
    expanded: Boolean,
    collections: List<CollectionMallCardModel>,
    activeCollectionId: Int?,
    accentColor: Color,
    onDismiss: () -> Unit,
    onSelectCollection: (Int) -> Unit
) {
    val appColors = LocalAppColors.current
    var searchKeyword by remember { mutableStateOf("") }

    LaunchedEffect(expanded) {
        if (!expanded) searchKeyword = ""
    }

    val voiceController = rememberSingleFieldVoiceController(
        label = "搜索合集",
        isSearchField = true
    ) { recognized ->
        searchKeyword = recognized
    }

    if (!expanded) return

    BackHandler(enabled = true) {
        onDismiss()
    }

    val filteredCollections = remember(collections, searchKeyword) {
        val kw = searchKeyword.trim().lowercase()
        if (kw.isEmpty()) collections
        else collections.filter {
            it.name.lowercase().contains(kw) || (it.description?.lowercase()?.contains(kw) == true)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(50f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 104.dp, start = 16.dp, end = 12.dp, bottom = 74.dp)
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.TopEnd
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = appColors.cardBg,
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.36f)),
                shadowElevation = 14.dp,
                modifier = Modifier
                    .widthIn(min = 240.dp, max = 300.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp)
                ) {
                    OutlinedTextField(
                        value = searchKeyword,
                        onValueChange = { searchKeyword = it },
                        placeholder = {
                            Text(
                                text = "搜索主题合集...",
                                color = appColors.textSecondary,
                                fontSize = 12.sp
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchKeyword.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchKeyword = "" },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "清空",
                                        tint = appColors.textSecondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        textStyle = LocalTextStyle.current.copy(
                            color = appColors.textPrimary,
                            fontSize = 12.5.sp
                        ),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accentColor.copy(alpha = 0.75f),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                            focusedContainerColor = appColors.darkBg.copy(alpha = 0.75f),
                            unfocusedContainerColor = appColors.darkBg.copy(alpha = 0.55f),
                            focusedTextColor = appColors.textPrimary,
                            unfocusedTextColor = appColors.textPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    if (filteredCollections.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "未找到“$searchKeyword”相关合集",
                                color = appColors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            items(filteredCollections, key = { it.collectionId }) { col ->
                                val isCurrent = col.collectionId == activeCollectionId
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isCurrent) accentColor.copy(alpha = 0.16f) else Color.Transparent,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectCollection(col.collectionId) }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (col.hasActivePromo) "${col.name} 🔥" else col.name,
                                            color = if (isCurrent) accentColor else appColors.textPrimary,
                                            fontSize = 12.5.sp,
                                            fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "${col.ownedCount}/${col.totalCount}",
                                            color = appColors.textSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        DinoVoiceIslandOverlay(
            controller = voiceController,
            visible = expanded,
            idleBottomPadding = 16.dp,
            idleEndPadding = 16.dp
        )
    }
}

