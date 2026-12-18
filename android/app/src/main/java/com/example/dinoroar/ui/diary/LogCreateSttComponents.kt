package com.example.dinoroar.ui.diary

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.dinoroar.stt.SttCoordinator
import com.example.dinoroar.ui.common.voice.DinoVoiceIslandOverlay
import com.example.dinoroar.ui.common.voice.VoiceInputController
import com.example.dinoroar.ui.common.voice.VoiceTargetSpec

/**
 * 日记编辑页对全端通用 [DinoVoiceIslandOverlay] 的薄适配层：
 * 将 3 个日记正文输入目标（标题 / 经过 / 感想）与光标锁存协议双向桥接至通用语音底座，消除重复状态机。
 */
@Composable
fun BoxScope.NeonDinoVoiceIslandOverlay(
    voiceController: LogCreateVoiceFormController,
    sttCoordinator: SttCoordinator,
    visible: Boolean = true,
    modifier: Modifier = Modifier
) {
    val commonController = remember(voiceController) {
        VoiceInputController(
            targets = SttTargetField.entries.map {
                VoiceTargetSpec(key = it.name, shortLabel = it.shortLabel, isSearchField = false)
            },
            initialTargetKey = voiceController.activeTargetField.name,
            onCaptureLatch = { targetKey ->
                SttTargetField.entries.find { it.name == targetKey }?.let {
                    voiceController.captureLatch(it)
                }
            },
            onVoiceTextRecognized = { targetKey, recognized ->
                SttTargetField.entries.find { it.name == targetKey }?.let {
                    voiceController.appendVoiceText(it, recognized)
                }
            }
        )
    }

    // 双向同步目标字段与目标选择气泡展开状态
    LaunchedEffect(voiceController.activeTargetField) {
        val targetName = voiceController.activeTargetField.name
        if (commonController.activeTargetKey != targetName) {
            commonController.activeTargetKey = targetName
        }
    }
    LaunchedEffect(commonController.activeTargetKey) {
        val matched = SttTargetField.entries.find { it.name == commonController.activeTargetKey }
        if (matched != null && voiceController.activeTargetField != matched) {
            voiceController.selectTargetSilently(matched)
        }
    }
    LaunchedEffect(voiceController.targetSelectorExpanded) {
        if (commonController.targetSelectorExpanded != voiceController.targetSelectorExpanded) {
            commonController.targetSelectorExpanded = voiceController.targetSelectorExpanded
        }
    }
    LaunchedEffect(commonController.targetSelectorExpanded) {
        if (voiceController.targetSelectorExpanded != commonController.targetSelectorExpanded) {
            voiceController.targetSelectorExpanded = commonController.targetSelectorExpanded
        }
    }

    DinoVoiceIslandOverlay(
        controller = commonController,
        visible = visible,
        sttCoordinator = sttCoordinator,
        idleBottomPadding = 14.dp,
        idleEndPadding = 18.dp,
        onBoundsInRootChanged = { bounds ->
            voiceController.selectorSafeBoundsInRoot = bounds
        },
        modifier = modifier
    )
}
