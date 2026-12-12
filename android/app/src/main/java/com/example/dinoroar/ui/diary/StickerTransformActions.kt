package com.example.dinoroar.ui.diary

import com.example.dinoroar.ui.main.StickerInfo
import kotlin.math.abs

/** 缩放微调单次步长 */
const val STICKER_SCALE_STEP = 0.1f

/** 旋转微调单次步长（度） */
const val STICKER_ROTATION_STEP_DEG = 10f

/** 旋转滑块接近 0° 时的自动磁吸阈值（度） */
const val STICKER_ROTATION_ZERO_SNAP_DEG = 3f

/** 判断贴纸是否已位于画布逻辑中心的坐标误差阈值 */
const val STICKER_CENTER_EPSILON = 0.5f

private inline fun updateStickerById(
    stickers: MutableList<StickerInfo>,
    stickerId: String,
    transform: (StickerInfo) -> StickerInfo
): StickerInfo? {
    val liveIdx = stickers.indexOfFirst { it.id == stickerId }
    if (liveIdx < 0) return null
    val updated = transform(stickers[liveIdx])
    stickers[liveIdx] = updated
    return updated
}

private fun clampStickerWithScaleAndRotation(
    sticker: StickerInfo,
    targetScale: Float,
    targetRotationDeg: Float,
    canvasAspectRatio: String,
    imageAspectRatio: Float
): StickerInfo {
    val metrics = parseCanvasAspectMetrics(canvasAspectRatio)
    val normRot = normalizeStickerRotation(targetRotationDeg)
    val safeScaleInput = if (targetScale.isFinite()) targetScale else sticker.scale
    val maxScale = computeMaxStickerScale(metrics.logicalHeight, imageAspectRatio, normRot)
    val clampedScale = safeScaleInput.coerceIn(STICKER_MIN_SCALE, maxScale)
    val bounds = computeStickerBounds(clampedScale, metrics.logicalHeight, imageAspectRatio, normRot)
    val clampedX = sticker.x.coerceIn(bounds.xMin, bounds.xMax)
    val clampedY = sticker.y.coerceIn(bounds.yMin, bounds.yMax)
    return sticker.copy(
        scale = clampedScale,
        rotation = normRot,
        x = clampedX,
        y = clampedY
    )
}

/**
 * 将任意累计旋转角归一化至 `[-180f, 180f]`（保留 +180°/-180° 边界符号并消除 -0f）。
 */
fun normalizeStickerRotation(angleDeg: Float): Float {
    if (!angleDeg.isFinite()) return 0f
    var norm = angleDeg % 360f
    if (norm > 180f) norm -= 360f
    if (norm < -180f) norm += 360f
    return if (abs(norm) < 0.0001f) 0f else norm
}

/**
 * 旋转角度在接近 `0°` 时磁吸归零，便于连续滑块单手回正。
 */
fun snapRotationNearZero(
    angleDeg: Float,
    thresholdDeg: Float = STICKER_ROTATION_ZERO_SNAP_DEG
): Float {
    val norm = normalizeStickerRotation(angleDeg)
    return if (abs(norm) <= thresholdDeg) 0f else norm
}

/**
 * 将指定贴纸缩放到目标倍数（严格限制在 `[1.0f, maxCanvasScale]` 内），并按四壁边界收敛坐标。
 */
fun applyStickerScale(
    stickers: MutableList<StickerInfo>,
    stickerId: String,
    targetScale: Float,
    canvasAspectRatio: String,
    imageAspectRatio: Float = 1f
): StickerInfo? = updateStickerById(stickers, stickerId) { cur ->
    clampStickerWithScaleAndRotation(
        sticker = cur,
        targetScale = targetScale,
        targetRotationDeg = cur.rotation,
        canvasAspectRatio = canvasAspectRatio,
        imageAspectRatio = imageAspectRatio
    )
}

/**
 * 以固定步长（默认 `0.1f`）增减指定贴纸缩放倍数，并自动执行四壁限位。
 */
fun stepStickerScale(
    stickers: MutableList<StickerInfo>,
    stickerId: String,
    deltaScale: Float,
    canvasAspectRatio: String,
    imageAspectRatio: Float = 1f
): StickerInfo? = updateStickerById(stickers, stickerId) { cur ->
    clampStickerWithScaleAndRotation(
        sticker = cur,
        targetScale = cur.scale + deltaScale,
        targetRotationDeg = cur.rotation,
        canvasAspectRatio = canvasAspectRatio,
        imageAspectRatio = imageAspectRatio
    )
}

/**
 * 将指定贴纸旋转至目标角度（归一化至 `[-180f, 180f]`），并同步收敛超限缩放与越界坐标。
 */
fun applyStickerRotation(
    stickers: MutableList<StickerInfo>,
    stickerId: String,
    targetRotationDeg: Float,
    canvasAspectRatio: String,
    imageAspectRatio: Float = 1f
): StickerInfo? = updateStickerById(stickers, stickerId) { cur ->
    clampStickerWithScaleAndRotation(
        sticker = cur,
        targetScale = cur.scale,
        targetRotationDeg = targetRotationDeg,
        canvasAspectRatio = canvasAspectRatio,
        imageAspectRatio = imageAspectRatio
    )
}

/**
 * 以固定步长（正负 `10°`）微调指定贴纸旋转角，跨越 `±180°` 自动环绕并执行四壁防越界保护。
 */
fun stepStickerRotation(
    stickers: MutableList<StickerInfo>,
    stickerId: String,
    deltaDeg: Float = STICKER_ROTATION_STEP_DEG,
    canvasAspectRatio: String,
    imageAspectRatio: Float = 1f
): StickerInfo? = updateStickerById(stickers, stickerId) { cur ->
    clampStickerWithScaleAndRotation(
        sticker = cur,
        targetScale = cur.scale,
        targetRotationDeg = normalizeStickerRotation(cur.rotation) + deltaDeg,
        canvasAspectRatio = canvasAspectRatio,
        imageAspectRatio = imageAspectRatio
    )
}

/**
 * 计算当前画布比例下，贴纸逻辑中心与画布中心重合时的 `(x, y)` 基准坐标。
 */
fun computeCanvasCenterOrigin(canvasAspectRatio: String): Pair<Float, Float> {
    val metrics = parseCanvasAspectMetrics(canvasAspectRatio)
    val centerX = (STICKER_CANVAS_LOGICAL_W - STICKER_SIZE_DP) / 2f
    val centerY = (metrics.logicalHeight - STICKER_SIZE_DP) / 2f
    return centerX to centerY
}

private fun computeClampedCenterOrigin(
    sticker: StickerInfo,
    canvasAspectRatio: String,
    imageAspectRatio: Float
): Pair<Float, Float> {
    val metrics = parseCanvasAspectMetrics(canvasAspectRatio)
    val (rawCenterX, rawCenterY) = computeCanvasCenterOrigin(canvasAspectRatio)
    val maxScale = computeMaxStickerScale(metrics.logicalHeight, imageAspectRatio, sticker.rotation)
    val safeScale = sticker.scale.coerceIn(STICKER_MIN_SCALE, maxScale)
    val bounds = computeStickerBounds(safeScale, metrics.logicalHeight, imageAspectRatio, sticker.rotation)
    return rawCenterX.coerceIn(bounds.xMin, bounds.xMax) to rawCenterY.coerceIn(bounds.yMin, bounds.yMax)
}

/**
 * 判断贴纸当前是否已位于画布正中心（允许 [epsilon] 逻辑 dp 误差）。
 */
fun isStickerCenteredOnCanvas(
    sticker: StickerInfo,
    canvasAspectRatio: String,
    imageAspectRatio: Float = 1f,
    epsilon: Float = STICKER_CENTER_EPSILON
): Boolean {
    val (targetX, targetY) = computeClampedCenterOrigin(sticker, canvasAspectRatio, imageAspectRatio)
    return abs(sticker.x - targetX) <= epsilon && abs(sticker.y - targetY) <= epsilon
}

/**
 * 将指定贴纸一键移动至画布逻辑正中心，并经过四壁碰撞边界限位。
 */
fun centerStickerOnCanvas(
    stickers: MutableList<StickerInfo>,
    stickerId: String,
    canvasAspectRatio: String,
    imageAspectRatio: Float = 1f
): StickerInfo? = updateStickerById(stickers, stickerId) { cur ->
    val (targetX, targetY) = computeClampedCenterOrigin(cur, canvasAspectRatio, imageAspectRatio)
    cur.copy(x = targetX, y = targetY)
}

/**
 * 切换指定贴纸的水平或垂直镜像翻转状态。
 */
fun toggleStickerFlip(
    stickers: MutableList<StickerInfo>,
    stickerId: String,
    horizontal: Boolean
): StickerInfo? = updateStickerById(stickers, stickerId) { cur ->
    if (horizontal) cur.copy(flipH = !cur.flipH) else cur.copy(flipV = !cur.flipV)
}

/**
 * 从贴纸列表按唯一 ID 移除指定贴纸。
 */
fun removeStickerById(
    stickers: MutableList<StickerInfo>,
    stickerId: String
): Boolean {
    val idx = stickers.indexOfFirst { it.id == stickerId }
    if (idx < 0) return false
    stickers.removeAt(idx)
    return true
}

/**
 * 在多层贴纸叠加时按顺序循环切换选中相邻贴纸（`step = -1` 切向更底层，`step = +1` 切向更顶层）。
 * 列表长度 <= 1、步长为 0 或当前 ID 不存在时返回 null。
 */
fun selectAdjacentSticker(
    stickers: List<StickerInfo>,
    currentStickerId: String,
    step: Int
): StickerInfo? {
    if (stickers.size <= 1 || step == 0) return null
    val idx = stickers.indexOfFirst { it.id == currentStickerId }
    if (idx < 0) return null
    val targetIdx = ((idx + step) % stickers.size + stickers.size) % stickers.size
    return stickers[targetIdx]
}


