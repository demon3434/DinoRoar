package com.example.dinoroar.ui.diary

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect

/**
 * 日记编辑页支持语音转文字写入的目标字段定义
 */
enum class SttTargetField(val shortLabel: String, val fullLabel: String) {
    TITLE("标题", "日记标题"),
    CONTENT("经过", "事情经过"),
    OWN_THOUGHTS("感想", "我的感想");

    fun next(): SttTargetField = when (this) {
        TITLE -> CONTENT
        CONTENT -> OWN_THOUGHTS
        OWN_THOUGHTS -> TITLE
    }
}

/**
 * 顶层悬浮语音岛与表单各输入框之间的解耦协调控制器
 */
class LogCreateVoiceFormController(initialTarget: SttTargetField) {
    var activeTargetField by mutableStateOf(initialTarget)
    var focusedField by mutableStateOf<SttTargetField?>(null)
    var hasManualSelection by mutableStateOf(false)
    var targetSelectorExpanded by mutableStateOf(false)
    var selectorSafeBoundsInRoot by mutableStateOf(Rect.Zero)

    internal var captureLatchDelegate: ((SttTargetField) -> Unit)? = null
    internal var appendVoiceTextDelegate: ((SttTargetField, String) -> Unit)? = null

    fun selectTargetSilently(target: SttTargetField) {
        hasManualSelection = true
        activeTargetField = target
        targetSelectorExpanded = false
    }

    fun onFieldFocusChanged(field: SttTargetField, isFocused: Boolean) {
        if (isFocused) {
            focusedField = field
            hasManualSelection = true
            activeTargetField = field
            targetSelectorExpanded = false
        } else if (focusedField == field) {
            focusedField = null
        }
    }

    fun captureLatch(target: SttTargetField) {
        captureLatchDelegate?.invoke(target)
    }

    fun appendVoiceText(target: SttTargetField, recognizedText: String) {
        appendVoiceTextDelegate?.invoke(target, recognizedText)
    }
}

/**
 * 按下语音按钮瞬间的焦点与光标锁存快照
 */
data class VoiceInputLatch(
    val targetField: SttTargetField,
    val isFocusedTargetField: Boolean,
    val cursorOffset: Int?
)

/**
 * 智能拼接后的文本与新光标偏移结果
 */
data class MergedVoiceText(
    val text: String,
    val cursorOffset: Int
)

private val ALL_PUNCTUATION = setOf(
    '。', '！', '？', '，', '、', '；', '：', '～', '…',
    '.', ',', '!', '?', ';', ':', '~', '—', '-'
)

private val ASCII_PUNCTUATION = setOf('.', ',', '!', '?', ';', ':')

private fun Char.isAsciiAlphaNum(): Boolean =
    (this in 'a'..'z') || (this in 'A'..'Z') || (this in '0'..'9')

private fun stripTitleTrailingPeriod(text: String): String {
    val stripped = text.trimEnd { it == '。' || it == '.' }
    return stripped.ifBlank { text }
}

/**
 * 智能标点与空格无缝拼接函数：
 * 1. 段中插入：在指定 offset 插入，自动剥离相邻重复标点，英文词间按需补空格。
 * 2. 尾部续写：
 *    - 原文本末尾已有标点或换行：直接紧接追加（英文标点后接英文字母补空格）；
 *    - 原文本末尾无标点：标题补单个空格，正文/感想在中文语境自动补中文逗号「，」（纯英文词间补空格）。
 */
fun smartMergeVoiceText(
    existing: String,
    incoming: String,
    target: SttTargetField,
    insertOffset: Int? = null
): MergedVoiceText {
    val rawIncoming = incoming.trim()
    if (rawIncoming.isEmpty()) {
        val safeCursor = (insertOffset ?: existing.length).coerceIn(0, existing.length)
        return MergedVoiceText(existing, safeCursor)
    }

    // 场景 A：段中光标精准插入（insertOffset 严格位于现有文本内部）
    if (insertOffset != null && insertOffset in 0 until existing.length) {
        val before = existing.substring(0, insertOffset)
        val after = existing.substring(insertOffset)
        var piece = rawIncoming

        if (before.isNotEmpty() && before.last() in ALL_PUNCTUATION) {
            piece = piece.trimStart { it in ALL_PUNCTUATION }
        }
        if (after.isNotEmpty() && after.first() in ALL_PUNCTUATION) {
            piece = piece.trimEnd { it in ALL_PUNCTUATION }
        }
        if (piece.isEmpty()) {
            return MergedVoiceText(existing, insertOffset)
        }

        val prefixSpace = if (
            before.isNotEmpty() &&
            before.last().isAsciiAlphaNum() &&
            piece.first().isAsciiAlphaNum()
        ) " " else ""

        val suffixSpace = if (
            after.isNotEmpty() &&
            piece.last().isAsciiAlphaNum() &&
            after.first().isAsciiAlphaNum()
        ) " " else ""

        val inserted = prefixSpace + piece + suffixSpace
        val merged = before + inserted + after
        return MergedVoiceText(merged, before.length + inserted.length)
    }

    // 场景 B：尾部续写（未获焦、异框追加或光标已在最末尾）
    if (existing.isBlank()) {
        val finalIncoming = if (target == SttTargetField.TITLE) {
            stripTitleTrailingPeriod(rawIncoming)
        } else {
            rawIncoming
        }
        return MergedVoiceText(finalIncoming, finalIncoming.length)
    }

    val trimmedBase = existing.trimEnd(' ', '\t')
    val lastChar = trimmedBase.last()
    var piece = rawIncoming.trimStart { it in setOf('，', ',', '。', '.', '、', '；', ';') }
    if (piece.isEmpty()) {
        return MergedVoiceText(existing, existing.length)
    }
    if (target == SttTargetField.TITLE) {
        piece = stripTitleTrailingPeriod(piece)
    }

    val merged = when {
        lastChar == '\n' -> trimmedBase + piece
        lastChar in ALL_PUNCTUATION -> {
            val needSpace = lastChar in ASCII_PUNCTUATION && piece.first().isAsciiAlphaNum()
            if (needSpace) "$trimmedBase $piece" else "$trimmedBase$piece"
        }
        target == SttTargetField.TITLE -> "$trimmedBase $piece"
        lastChar.isAsciiAlphaNum() && piece.first().isAsciiAlphaNum() -> "$trimmedBase $piece"
        else -> "$trimmedBase，$piece"
    }

    return MergedVoiceText(merged, merged.length)
}
