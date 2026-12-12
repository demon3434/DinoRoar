package com.example.dinoroar.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.theme.AppThemeColors
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.main.StickerInfo

/**
 * 双排纯图标贴纸编辑工具栏的一级主分类。
 * 在编辑页会话内记忆上次激活分类，切换贴纸时自动保持当前工具入口。
 */
enum class StickerToolbarCategory(
    val icon: StickerToolbarIcon,
    val contentDescription: String
) {
    SCALE(StickerToolbarIcon.SCALE, "缩放调节"),
    TRANSFORM(StickerToolbarIcon.ROTATE_CW, "旋转与翻转"),
    LAYER(StickerToolbarIcon.LAYERS, "图层顺序"),
    MANAGE(StickerToolbarIcon.MANAGE, "管理与重置")
}

@Immutable
internal data class StickerToolbarPalette(
    val panelBg: Color,
    val panelBorder: Color,
    val dockBg: Color,
    val dockBorder: Color,
    val buttonBg: Color,
    val buttonBorder: Color,
    val selectedBg: Color,
    val selectedBorder: Color,
    val selectedContent: Color,
    val contentNormal: Color,
    val contentDisabled: Color,
    val dividerColor: Color,
    val badgeBg: Color,
    val badgeBorder: Color,
    val badgeText: Color,
    val sliderThumb: Color,
    val sliderActiveTrack: Color,
    val sliderInactiveTrack: Color,
    val dangerBg: Color,
    val dangerBorder: Color,
    val dangerContent: Color
)

@Composable
internal fun rememberStickerToolbarPalette(colors: AppThemeColors): StickerToolbarPalette {
    return remember(colors) {
        if (colors.isDark) {
            StickerToolbarPalette(
                panelBg = colors.cardBg.copy(alpha = 0.94f),
                panelBorder = colors.neonBlue.copy(alpha = 0.45f),
                dockBg = colors.darkBg,
                dockBorder = colors.neonBlue.copy(alpha = 0.28f),
                buttonBg = colors.darkBg.copy(alpha = 0.90f),
                buttonBorder = colors.textSecondary.copy(alpha = 0.28f),
                selectedBg = colors.neonBlue.copy(alpha = 0.22f),
                selectedBorder = colors.neonBlue.copy(alpha = 0.72f),
                selectedContent = colors.neonBlue,
                contentNormal = colors.textPrimary.copy(alpha = 0.86f),
                contentDisabled = colors.textSecondary.copy(alpha = 0.30f),
                dividerColor = colors.textSecondary.copy(alpha = 0.25f),
                badgeBg = colors.darkBg.copy(alpha = 0.92f),
                badgeBorder = colors.neonBlue.copy(alpha = 0.38f),
                badgeText = colors.textPrimary,
                sliderThumb = colors.neonBlue,
                sliderActiveTrack = colors.neonBlue,
                sliderInactiveTrack = colors.textSecondary.copy(alpha = 0.28f),
                dangerBg = colors.neonRed.copy(alpha = 0.14f),
                dangerBorder = colors.neonRed.copy(alpha = 0.55f),
                dangerContent = colors.neonRed
            )
        } else {
            // 亮色主题中部分 neonBlue（如元气柠檬/暖阳燕麦）偏浅，选中态图标前景强制取高对比 textPrimary
            StickerToolbarPalette(
                panelBg = colors.cardBg.copy(alpha = 0.98f),
                panelBorder = colors.neonBlue.copy(alpha = 0.55f),
                dockBg = colors.darkBg,
                dockBorder = colors.neonBlue.copy(alpha = 0.40f),
                buttonBg = colors.darkBg.copy(alpha = 0.78f),
                buttonBorder = colors.textSecondary.copy(alpha = 0.24f),
                selectedBg = colors.neonBlue.copy(alpha = 0.30f),
                selectedBorder = colors.neonBlue,
                selectedContent = colors.textPrimary,
                contentNormal = colors.textSecondary.copy(alpha = 0.90f),
                contentDisabled = colors.textSecondary.copy(alpha = 0.30f),
                dividerColor = colors.textSecondary.copy(alpha = 0.22f),
                badgeBg = colors.darkBg,
                badgeBorder = colors.neonBlue.copy(alpha = 0.50f),
                badgeText = colors.textPrimary,
                sliderThumb = colors.textPrimary,
                sliderActiveTrack = colors.textPrimary.copy(alpha = 0.78f),
                sliderInactiveTrack = colors.textSecondary.copy(alpha = 0.24f),
                dangerBg = colors.neonRed.copy(alpha = 0.14f),
                dangerBorder = colors.neonRed.copy(alpha = 0.55f),
                dangerContent = colors.neonRed
            )
        }
    }
}

/**
 * 选中贴纸时在画布正下方平滑展开的手机相册式双排纯图标联动控件栏宿主。
 * - 下栏：居中 4 项纯矢量图标主分类胶囊坞（支持跨贴纸切换记忆当前选中分类）；
 * - 上栏：随下栏切换的二级子菜单（缩放滑块/步进、10° 旋转/镜像、图层 Z 序、画布居中/还原/删除）。
 */
@Composable
fun StickerSelectionToolbarHost(
    stickers: MutableList<StickerInfo>,
    selectedSticker: StickerInfo?,
    stickerAspectMap: Map<String, Float>,
    canvasAspectRatio: String,
    onSelectedStickerChange: (StickerInfo?) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = rememberStickerToolbarPalette(LocalAppColors.current)
    var activeCategory by rememberSaveable { mutableStateOf(StickerToolbarCategory.SCALE) }

    val selectedLayerIdx = selectedSticker?.let { sel ->
        stickers.indexOfFirst { it.id == sel.id }
    } ?: -1
    val liveSticker = if (selectedLayerIdx >= 0) stickers[selectedLayerIdx] else null
    val isVisible = liveSticker != null && stickers.isNotEmpty()

    // 保留退场动画期间的最后一份有效快照，防止收起瞬间内容闪烁
    var snapshotSticker by remember { mutableStateOf<StickerInfo?>(null) }
    var snapshotIndex by remember { mutableStateOf(0) }
    var snapshotTotal by remember { mutableStateOf(1) }
    if (liveSticker != null) {
        snapshotSticker = liveSticker
        snapshotIndex = selectedLayerIdx.coerceAtLeast(0)
        snapshotTotal = stickers.size.coerceAtLeast(1)
    }

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier
    ) {
        val displaySticker = liveSticker ?: snapshotSticker ?: return@AnimatedVisibility
        val displayAspect = stickerAspectMap[displaySticker.dinoId.trim()] ?: 1f

        Column(
            modifier = Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(palette.panelBg)
                .border(1.dp, palette.panelBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StickerToolbarSecondaryBar(
                category = activeCategory,
                sticker = displaySticker,
                currentIndex = if (liveSticker != null) selectedLayerIdx else snapshotIndex,
                totalCount = if (liveSticker != null) stickers.size else snapshotTotal,
                canvasAspectRatio = canvasAspectRatio,
                imageAspectRatio = displayAspect,
                interactionsEnabled = liveSticker != null,
                palette = palette,
                onSetScale = { targetScale ->
                    val selId = liveSticker?.id ?: return@StickerToolbarSecondaryBar
                    applyStickerScale(stickers, selId, targetScale, canvasAspectRatio, displayAspect)?.let {
                        onSelectedStickerChange(it)
                    }
                },
                onStepScale = { delta ->
                    val selId = liveSticker?.id ?: return@StickerToolbarSecondaryBar
                    stepStickerScale(stickers, selId, delta, canvasAspectRatio, displayAspect)?.let {
                        onSelectedStickerChange(it)
                    }
                },
                onSetRotation = { targetDeg ->
                    val selId = liveSticker?.id ?: return@StickerToolbarSecondaryBar
                    applyStickerRotation(stickers, selId, targetDeg, canvasAspectRatio, displayAspect)?.let {
                        onSelectedStickerChange(it)
                    }
                },
                onStepRotation = { deltaDeg ->
                    val selId = liveSticker?.id ?: return@StickerToolbarSecondaryBar
                    stepStickerRotation(stickers, selId, deltaDeg, canvasAspectRatio, displayAspect)?.let {
                        onSelectedStickerChange(it)
                    }
                },
                onToggleFlipH = {
                    val selId = liveSticker?.id ?: return@StickerToolbarSecondaryBar
                    toggleStickerFlip(stickers, selId, horizontal = true)?.let {
                        onSelectedStickerChange(it)
                    }
                },
                onToggleFlipV = {
                    val selId = liveSticker?.id ?: return@StickerToolbarSecondaryBar
                    toggleStickerFlip(stickers, selId, horizontal = false)?.let {
                        onSelectedStickerChange(it)
                    }
                },
                onLayerAction = { action ->
                    val selId = liveSticker?.id ?: return@StickerToolbarSecondaryBar
                    if (reorderStickerLayer(stickers, selId, action)) {
                        onSelectedStickerChange(stickers.find { it.id == selId })
                    }
                },
                onCenterCanvas = {
                    val selId = liveSticker?.id ?: return@StickerToolbarSecondaryBar
                    centerStickerOnCanvas(stickers, selId, canvasAspectRatio, displayAspect)?.let {
                        onSelectedStickerChange(it)
                    }
                },
                onReset = {
                    val selId = liveSticker?.id ?: return@StickerToolbarSecondaryBar
                    resetStickerTransform(stickers, selId, canvasAspectRatio, displayAspect)?.let {
                        onSelectedStickerChange(it)
                    }
                },
                onDelete = {
                    val selId = liveSticker?.id ?: return@StickerToolbarSecondaryBar
                    if (removeStickerById(stickers, selId)) {
                        onSelectedStickerChange(null)
                    }
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StickerLayerSwitcherPill(
                    currentIndex = if (liveSticker != null) selectedLayerIdx else snapshotIndex,
                    totalCount = if (liveSticker != null) stickers.size else snapshotTotal,
                    canSwitch = liveSticker != null && stickers.size > 1,
                    palette = palette,
                    onPrevSticker = {
                        val selId = liveSticker?.id ?: return@StickerLayerSwitcherPill
                        selectAdjacentSticker(stickers, selId, -1)?.let(onSelectedStickerChange)
                    },
                    onNextSticker = {
                        val selId = liveSticker?.id ?: return@StickerLayerSwitcherPill
                        selectAdjacentSticker(stickers, selId, 1)?.let(onSelectedStickerChange)
                    }
                )
                PrimaryCategoryDock(
                    activeCategory = activeCategory,
                    palette = palette,
                    onSelectCategory = { activeCategory = it }
                )
            }
        }
    }
}

@Composable
private fun StickerLayerSwitcherPill(
    currentIndex: Int,
    totalCount: Int,
    canSwitch: Boolean,
    palette: StickerToolbarPalette,
    onPrevSticker: () -> Unit,
    onNextSticker: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(palette.dockBg)
            .border(1.dp, palette.dockBorder, RoundedCornerShape(19.dp))
            .padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(26.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(16.dp))
                .semantics { contentDescription = "选中上一层贴纸" }
                .clickable(enabled = canSwitch, onClick = onPrevSticker),
            contentAlignment = Alignment.Center
        ) {
            StickerToolbarVectorIcon(
                icon = StickerToolbarIcon.CHEVRON_LEFT,
                tint = if (canSwitch) palette.contentNormal else palette.contentDisabled,
                size = 15.dp,
                strokeWidth = 2.2f
            )
        }
        Text(
            text = "${currentIndex + 1}/$totalCount",
            color = palette.badgeText,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier
                .widthIn(min = 34.dp)
                .padding(horizontal = 2.dp)
        )
        Box(
            modifier = Modifier
                .width(26.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(16.dp))
                .semantics { contentDescription = "选中下一层贴纸" }
                .clickable(enabled = canSwitch, onClick = onNextSticker),
            contentAlignment = Alignment.Center
        ) {
            StickerToolbarVectorIcon(
                icon = StickerToolbarIcon.CHEVRON_RIGHT,
                tint = if (canSwitch) palette.contentNormal else palette.contentDisabled,
                size = 15.dp,
                strokeWidth = 2.2f
            )
        }
    }
}

@Composable
private fun PrimaryCategoryDock(
    activeCategory: StickerToolbarCategory,
    palette: StickerToolbarPalette,
    onSelectCategory: (StickerToolbarCategory) -> Unit
) {
    Row(
        modifier = Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(palette.dockBg)
            .border(1.dp, palette.dockBorder, RoundedCornerShape(19.dp))
            .padding(horizontal = 5.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StickerToolbarCategory.entries.forEach { category ->
            val isSelected = activeCategory == category
            Box(
                modifier = Modifier
                    .size(width = 41.dp, height = 30.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (isSelected) palette.selectedBg else Color.Transparent)
                    .border(
                        width = if (isSelected) 1.dp else 0.dp,
                        color = if (isSelected) palette.selectedBorder else Color.Transparent,
                        shape = RoundedCornerShape(15.dp)
                    )
                    .semantics { contentDescription = category.contentDescription }
                    .clickable { onSelectCategory(category) },
                contentAlignment = Alignment.Center
            ) {
                StickerToolbarVectorIcon(
                    icon = category.icon,
                    tint = if (isSelected) palette.selectedContent else palette.contentNormal,
                    size = 17.dp,
                    strokeWidth = if (isSelected) 2.2f else 1.9f
                )
            }
        }
    }
}

