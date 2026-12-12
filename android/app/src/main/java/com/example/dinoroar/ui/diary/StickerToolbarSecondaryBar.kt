package com.example.dinoroar.ui.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.dinoroar.ui.main.StickerInfo
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 双排工具栏上栏：随下栏选中的一级分类动态展示对应的纯图标子菜单与带顶部数值的精致滑块。
 */
@Composable
internal fun StickerToolbarSecondaryBar(
    category: StickerToolbarCategory,
    sticker: StickerInfo,
    currentIndex: Int,
    totalCount: Int,
    canvasAspectRatio: String,
    imageAspectRatio: Float,
    interactionsEnabled: Boolean,
    palette: StickerToolbarPalette,
    onSetScale: (Float) -> Unit,
    onStepScale: (Float) -> Unit,
    onSetRotation: (Float) -> Unit,
    onStepRotation: (Float) -> Unit,
    onToggleFlipH: () -> Unit,
    onToggleFlipV: () -> Unit,
    onLayerAction: (StickerLayerAction) -> Unit,
    onCenterCanvas: () -> Unit,
    onReset: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        contentAlignment = Alignment.Center
    ) {
        when (category) {
            StickerToolbarCategory.SCALE -> ScaleSecondaryBar(
                sticker = sticker,
                canvasAspectRatio = canvasAspectRatio,
                imageAspectRatio = imageAspectRatio,
                interactionsEnabled = interactionsEnabled,
                palette = palette,
                onSetScale = onSetScale,
                onStepScale = onStepScale
            )
            StickerToolbarCategory.TRANSFORM -> TransformSecondaryBar(
                sticker = sticker,
                interactionsEnabled = interactionsEnabled,
                palette = palette,
                onSetRotation = onSetRotation,
                onStepRotation = onStepRotation,
                onToggleFlipH = onToggleFlipH,
                onToggleFlipV = onToggleFlipV
            )
            StickerToolbarCategory.LAYER -> LayerSecondaryBar(
                currentIndex = currentIndex,
                totalCount = totalCount,
                interactionsEnabled = interactionsEnabled,
                palette = palette,
                onLayerAction = onLayerAction
            )
            StickerToolbarCategory.MANAGE -> ManageSecondaryBar(
                sticker = sticker,
                canvasAspectRatio = canvasAspectRatio,
                imageAspectRatio = imageAspectRatio,
                interactionsEnabled = interactionsEnabled,
                palette = palette,
                onCenterCanvas = onCenterCanvas,
                onReset = onReset,
                onDelete = onDelete
            )
        }
    }
}

@Composable
private fun ScaleSecondaryBar(
    sticker: StickerInfo,
    canvasAspectRatio: String,
    imageAspectRatio: Float,
    interactionsEnabled: Boolean,
    palette: StickerToolbarPalette,
    onSetScale: (Float) -> Unit,
    onStepScale: (Float) -> Unit
) {
    val metrics = parseCanvasAspectMetrics(canvasAspectRatio)
    val maxScale = computeMaxStickerScale(metrics.logicalHeight, imageAspectRatio, sticker.rotation)
    val canScaleRange = maxScale > STICKER_MIN_SCALE + 0.005f
    val sliderUpper = if (canScaleRange) maxScale else STICKER_MIN_SCALE + 0.1f
    val currentScale = sticker.scale.coerceIn(STICKER_MIN_SCALE, maxScale)
    val canZoomOut = interactionsEnabled && currentScale > STICKER_MIN_SCALE + 0.005f
    val canZoomIn = interactionsEnabled && canScaleRange && currentScale < maxScale - 0.005f

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.MINUS,
            contentDesc = "缩小贴纸",
            enabled = canZoomOut,
            palette = palette,
            size = 34.dp,
            onClick = { onStepScale(-STICKER_SCALE_STEP) }
        )
        StickerLabeledSlider(
            value = currentScale.coerceIn(STICKER_MIN_SCALE, sliderUpper),
            valueRange = STICKER_MIN_SCALE..sliderUpper,
            label = String.format(Locale.US, "%.1f×", currentScale),
            enabled = interactionsEnabled && canScaleRange,
            palette = palette,
            centerOrigin = false,
            onValueChange = onSetScale,
            modifier = Modifier
                .weight(1f)
                .widthIn(min = 80.dp)
        )
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.PLUS,
            contentDesc = "放大贴纸",
            enabled = canZoomIn,
            palette = palette,
            size = 34.dp,
            onClick = { onStepScale(STICKER_SCALE_STEP) }
        )
    }
}

@Composable
private fun TransformSecondaryBar(
    sticker: StickerInfo,
    interactionsEnabled: Boolean,
    palette: StickerToolbarPalette,
    onSetRotation: (Float) -> Unit,
    onStepRotation: (Float) -> Unit,
    onToggleFlipH: () -> Unit,
    onToggleFlipV: () -> Unit
) {
    val normAngle = normalizeStickerRotation(sticker.rotation)
    val displayDeg = normAngle.roundToInt()
    val hasAngle = abs(normAngle) > 0.01f

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.ROTATE_CCW,
            contentDesc = "逆时针旋转10度",
            enabled = interactionsEnabled,
            palette = palette,
            size = 32.dp,
            onClick = { onStepRotation(-STICKER_ROTATION_STEP_DEG) }
        )
        StickerLabeledSlider(
            value = normAngle,
            valueRange = -180f..180f,
            label = "${displayDeg}°",
            enabled = interactionsEnabled,
            palette = palette,
            centerOrigin = true,
            labelHighlighted = hasAngle,
            onLabelClick = if (interactionsEnabled && hasAngle) {
                { onSetRotation(0f) }
            } else {
                null
            },
            onValueChange = { raw -> onSetRotation(snapRotationNearZero(raw)) },
            modifier = Modifier
                .weight(1f)
                .widthIn(min = 72.dp)
        )
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.ROTATE_CW,
            contentDesc = "顺时针旋转10度",
            enabled = interactionsEnabled,
            palette = palette,
            size = 32.dp,
            onClick = { onStepRotation(STICKER_ROTATION_STEP_DEG) }
        )
        ToolbarBarDivider(palette.dividerColor)
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.FLIP_HORIZONTAL,
            contentDesc = "水平镜像翻转",
            enabled = interactionsEnabled,
            selected = sticker.flipH,
            palette = palette,
            size = 32.dp,
            onClick = onToggleFlipH
        )
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.FLIP_VERTICAL,
            contentDesc = "垂直镜像翻转",
            enabled = interactionsEnabled,
            selected = sticker.flipV,
            palette = palette,
            size = 32.dp,
            onClick = onToggleFlipV
        )
    }
}

@Composable
private fun LayerSecondaryBar(
    currentIndex: Int,
    totalCount: Int,
    interactionsEnabled: Boolean,
    palette: StickerToolbarPalette,
    onLayerAction: (StickerLayerAction) -> Unit
) {
    val canMoveUp = interactionsEnabled && currentIndex in 0 until (totalCount - 1)
    val canMoveDown = interactionsEnabled && currentIndex > 0

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.LAYER_TOP,
            contentDesc = "置顶图层",
            enabled = canMoveUp,
            palette = palette,
            size = 36.dp,
            onClick = { onLayerAction(StickerLayerAction.BRING_TO_FRONT) }
        )
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.LAYER_UP,
            contentDesc = "上移一层",
            enabled = canMoveUp,
            palette = palette,
            size = 36.dp,
            onClick = { onLayerAction(StickerLayerAction.MOVE_FORWARD) }
        )
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.LAYER_DOWN,
            contentDesc = "下移一层",
            enabled = canMoveDown,
            palette = palette,
            size = 36.dp,
            onClick = { onLayerAction(StickerLayerAction.MOVE_BACKWARD) }
        )
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.LAYER_BOTTOM,
            contentDesc = "置底图层",
            enabled = canMoveDown,
            palette = palette,
            size = 36.dp,
            onClick = { onLayerAction(StickerLayerAction.SEND_TO_BACK) }
        )
    }
}

@Composable
private fun ManageSecondaryBar(
    sticker: StickerInfo,
    canvasAspectRatio: String,
    imageAspectRatio: Float,
    interactionsEnabled: Boolean,
    palette: StickerToolbarPalette,
    onCenterCanvas: () -> Unit,
    onReset: () -> Unit,
    onDelete: () -> Unit
) {
    val canCenter = interactionsEnabled && !isStickerCenteredOnCanvas(sticker, canvasAspectRatio, imageAspectRatio)
    val canReset = interactionsEnabled && hasStickerTransformChanged(sticker)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.CENTER_CANVAS,
            contentDesc = "画布居中",
            enabled = canCenter,
            palette = palette,
            size = 36.dp,
            onClick = onCenterCanvas
        )
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.RESET,
            contentDesc = "一键还原变换",
            enabled = canReset,
            palette = palette,
            size = 36.dp,
            onClick = onReset
        )
        ToolbarBarDivider(palette.dividerColor)
        SecondaryCircleIconButton(
            icon = StickerToolbarIcon.TRASH,
            contentDesc = "删除贴纸",
            enabled = interactionsEnabled,
            danger = true,
            palette = palette,
            size = 36.dp,
            onClick = onDelete
        )
    }
}

@Composable
private fun SecondaryCircleIconButton(
    icon: StickerToolbarIcon,
    contentDesc: String,
    enabled: Boolean,
    palette: StickerToolbarPalette,
    size: Dp,
    selected: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val bgColor = when {
        danger -> if (enabled) palette.dangerBg else palette.buttonBg.copy(alpha = 0.5f)
        selected -> palette.selectedBg
        enabled -> palette.buttonBg
        else -> palette.buttonBg.copy(alpha = 0.45f)
    }
    val borderColor = when {
        danger -> if (enabled) palette.dangerBorder else palette.contentDisabled.copy(alpha = 0.35f)
        selected -> palette.selectedBorder
        enabled -> palette.buttonBorder
        else -> palette.contentDisabled.copy(alpha = 0.35f)
    }
    val iconTint = when {
        danger -> if (enabled) palette.dangerContent else palette.contentDisabled
        selected -> palette.selectedContent
        enabled -> palette.contentNormal
        else -> palette.contentDisabled
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor)
            .border(1.dp, borderColor, CircleShape)
            .semantics { contentDescription = contentDesc }
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        StickerToolbarVectorIcon(
            icon = icon,
            tint = iconTint,
            size = size * 0.48f,
            strokeWidth = 2f
        )
    }
}

@Composable
private fun ToolbarBarDivider(color: Color) {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(18.dp)
            .background(color)
    )
}
