package com.example.dinoroar.ui.common.voice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import com.example.dinoroar.stt.SttCoordinator

/**
 * 全局语音协调器 CompositionLocal，由 MainActivity 与 ExternalProtectedActivity 顶层统一提供。
 */
val LocalSttCoordinator = staticCompositionLocalOf<SttCoordinator?> { null }

/**
 * 语音输入目标字段规格描述。
 */
@Immutable
data class VoiceTargetSpec(
    val key: String,
    val shortLabel: String,
    val isSearchField: Boolean = false
)

/**
 * 霓虹恐龙语音岛运行模式状态机。
 */
enum class VoiceIslandMode {
    IDLE,               // 右下角悬浮待命胶囊
    PRESSING_WARMUP,    // 按下 0~250ms 热启动分流窗口
    HOLD_TALKING,       // 持续长按对讲模式（展示上方左滑免提 / 上滑取消双靶心）
    LOCKED_HANDS_FREE,  // 轻点或左滑锁定后的免提持续录音模式
    TRANSCRIBING        // 底部非阻塞流光转写加载态
}

/**
 * 长按模式下的空间靶心命中状态。
 */
enum class VoiceHoverTarget {
    NONE,
    CANCEL,
    LOCK
}

/**
 * 清理搜索框语音转写文本首尾标点（避免语音附带的句号/问号影响关键词过滤）。
 */
fun cleanSearchVoiceText(raw: String): String {
    return raw.trim()
        .trimStart('，', '。', '、', '！', '？', ',', '.', '!', '?', '；', ';', '：', ':', '～', '~', ' ')
        .trimEnd('，', '。', '、', '！', '？', ',', '.', '!', '?', '；', ';', '：', ':', '～', '~', ' ')
}

/**
 * 跨页面通用的语音灵动岛控制器，统一支持单字段搜索与多字段表单切换。
 */
@Stable
class VoiceInputController(
    val targets: List<VoiceTargetSpec>,
    initialTargetKey: String = targets.firstOrNull()?.key.orEmpty(),
    val onCaptureLatch: ((targetKey: String) -> Unit)? = null,
    val onVoiceTextRecognized: (targetKey: String, text: String) -> Unit
) {
    var activeTargetKey by mutableStateOf(initialTargetKey)
    var focusedTargetKey by mutableStateOf<String?>(null)
    var targetSelectorExpanded by mutableStateOf(false)
    var selectorSafeBoundsInRoot by mutableStateOf(Rect.Zero)

    val isSingleField: Boolean
        get() = targets.size <= 1

    val activeTarget: VoiceTargetSpec
        get() = targets.find { it.key == activeTargetKey }
            ?: targets.firstOrNull()
            ?: VoiceTargetSpec(key = "default", shortLabel = "输入", isSearchField = false)

    fun selectTargetSilently(targetKey: String) {
        activeTargetKey = targetKey
        targetSelectorExpanded = false
    }

    fun onFieldFocusChanged(targetKey: String, isFocused: Boolean) {
        if (isFocused) {
            focusedTargetKey = targetKey
            activeTargetKey = targetKey
            targetSelectorExpanded = false
        } else if (focusedTargetKey == targetKey) {
            focusedTargetKey = null
        }
    }

    fun captureLatch(targetKey: String) {
        onCaptureLatch?.invoke(targetKey)
    }

    fun dispatchRecognizedText(targetKey: String, rawText: String) {
        val spec = targets.find { it.key == targetKey }
        val processed = if (spec?.isSearchField == true) cleanSearchVoiceText(rawText) else rawText
        if (processed.isNotBlank()) {
            onVoiceTextRecognized(targetKey, processed)
        }
    }
}

/**
 * 快捷构建单字段语音搜索/输入控制器。
 */
@Composable
fun rememberSingleFieldVoiceController(
    label: String = "搜索",
    isSearchField: Boolean = true,
    onResult: (String) -> Unit
): VoiceInputController {
    val latestCallback by rememberUpdatedState(onResult)
    return remember(label, isSearchField) {
        VoiceInputController(
            targets = listOf(VoiceTargetSpec(key = "single", shortLabel = label, isSearchField = isSearchField)),
            initialTargetKey = "single",
            onVoiceTextRecognized = { _, text -> latestCallback(text) }
        )
    }
}

/**
 * 通用非日记正文文本的尾部智能追加辅助（供姓名、关系、分类名等多字段表单复用）。
 */
fun mergeFormVoiceText(
    existing: String,
    incoming: String,
    stripTrailingPeriod: Boolean = true
): String {
    var piece = incoming.trim()
    if (stripTrailingPeriod) {
        piece = cleanSearchVoiceText(piece)
    }
    if (piece.isEmpty()) return existing
    if (existing.isBlank()) return piece
    val base = existing.trimEnd()
    val last = base.last()
    val isAscii = last in 'a'..'z' || last in 'A'..'Z' || last in '0'..'9'
    val firstAscii = piece.first() in 'a'..'z' || piece.first() in 'A'..'Z' || piece.first() in '0'..'9'
    return if (isAscii && firstAscii) "$base $piece" else "$base$piece"
}

