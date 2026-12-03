package com.example.dinoroar.ui.diary

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.stt.SttCoordinator

/**
 * 日记编辑页：标题 / 事情经过 / 我的感想 三段文字表单与 STT 语音输入目标联动区块。
 */
@Composable
fun LogCreateFormSection(
    title: String,
    onTitleChange: (String) -> Unit,
    content: String,
    onContentChange: (String) -> Unit,
    ownThoughts: String,
    onOwnThoughtsChange: (String) -> Unit,
    sttCoordinator: SttCoordinator,
    voiceController: LogCreateVoiceFormController,
    textPrimary: Color,
    textSecondary: Color,
    neonBlue: Color,
    modifier: Modifier = Modifier
) {
    val sttUiState by sttCoordinator.uiState.collectAsStateWithLifecycle()
    val isVoiceEnabled = sttUiState.isFeatureEnabled

    val glowTransition = rememberInfiniteTransition(label = "voice_target_border")
    val glowAlpha by glowTransition.animateFloat(
        initialValue = 0.42f,
        targetValue = 0.88f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_alpha"
    )

    var latchedVoiceInput by remember { mutableStateOf<VoiceInputLatch?>(null) }

    var titleState by remember {
        mutableStateOf(TextFieldValue(text = title, selection = TextRange(title.length)))
    }
    var contentState by remember {
        mutableStateOf(TextFieldValue(text = content, selection = TextRange(content.length)))
    }
    var ownThoughtsState by remember {
        mutableStateOf(TextFieldValue(text = ownThoughts, selection = TextRange(ownThoughts.length)))
    }

    LaunchedEffect(title) {
        if (title != titleState.text) {
            titleState = titleState.copy(text = title, selection = TextRange(title.length))
        }
    }
    LaunchedEffect(content) {
        if (content != contentState.text) {
            contentState = contentState.copy(text = content, selection = TextRange(content.length))
        }
    }
    LaunchedEffect(ownThoughts) {
        if (ownThoughts != ownThoughtsState.text) {
            ownThoughtsState = ownThoughtsState.copy(text = ownThoughts, selection = TextRange(ownThoughts.length))
        }
    }

    // 绑定顶层语音岛按下与识别回填委托（保持 TextFieldValue 局部状态与输入法解耦）
    SideEffect {
        voiceController.captureLatchDelegate = { target ->
            val isSameFocused = (voiceController.focusedField == target)
            val offset = if (isSameFocused) {
                when (target) {
                    SttTargetField.TITLE -> titleState.selection.min.coerceIn(0, titleState.text.length)
                    SttTargetField.CONTENT -> contentState.selection.min.coerceIn(0, contentState.text.length)
                    SttTargetField.OWN_THOUGHTS -> ownThoughtsState.selection.min.coerceIn(0, ownThoughtsState.text.length)
                }
            } else null

            latchedVoiceInput = VoiceInputLatch(
                targetField = target,
                isFocusedTargetField = isSameFocused,
                cursorOffset = offset
            )
        }

        voiceController.appendVoiceTextDelegate = { target, textToAppend ->
            val latch = latchedVoiceInput
            val insertOffset = if (
                latch != null &&
                latch.targetField == target &&
                latch.isFocusedTargetField
            ) latch.cursorOffset else null

            when (target) {
                SttTargetField.TITLE -> {
                    val wasBlank = titleState.text.isBlank()
                    val merged = smartMergeVoiceText(
                        existing = titleState.text,
                        incoming = textToAppend,
                        target = SttTargetField.TITLE,
                        insertOffset = insertOffset
                    )
                    titleState = TextFieldValue(text = merged.text, selection = TextRange(merged.cursorOffset))
                    onTitleChange(merged.text)
                    // 新建日记首次语音写入标题后，若正文仍为空则自动顺延默认目标至「事情经过」
                    if (wasBlank && merged.text.isNotBlank() && contentState.text.isBlank()) {
                        voiceController.activeTargetField = SttTargetField.CONTENT
                    }
                }

                SttTargetField.CONTENT -> {
                    val merged = smartMergeVoiceText(
                        existing = contentState.text,
                        incoming = textToAppend,
                        target = SttTargetField.CONTENT,
                        insertOffset = insertOffset
                    )
                    contentState = TextFieldValue(text = merged.text, selection = TextRange(merged.cursorOffset))
                    onContentChange(merged.text)
                }

                SttTargetField.OWN_THOUGHTS -> {
                    val merged = smartMergeVoiceText(
                        existing = ownThoughtsState.text,
                        incoming = textToAppend,
                        target = SttTargetField.OWN_THOUGHTS,
                        insertOffset = insertOffset
                    )
                    ownThoughtsState = TextFieldValue(text = merged.text, selection = TextRange(merged.cursorOffset))
                    onOwnThoughtsChange(merged.text)
                }
            }
            latchedVoiceInput = null
        }
    }

    @Composable
    fun VoiceTargetHintBadge(field: SttTargetField) {
        if (isVoiceEnabled && voiceController.activeTargetField == field) {
            Text(
                text = "● 语音目标",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = neonBlue.copy(alpha = 0.85f)
            )
        }
    }

    fun targetUnfocusedBorderColor(field: SttTargetField): Color {
        return if (isVoiceEnabled && voiceController.activeTargetField == field) {
            neonBlue.copy(alpha = glowAlpha)
        } else {
            textSecondary
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // 3. 日记标题 (必填)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeaderTitle(
                title = "3. 日记标题",
                isRequired = true,
                textPrimary = textPrimary
            )
            VoiceTargetHintBadge(SttTargetField.TITLE)
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = titleState,
            onValueChange = { newValue ->
                titleState = newValue
                onTitleChange(newValue.text)
            },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = textPrimary,
                unfocusedTextColor = textPrimary,
                focusedBorderColor = neonBlue,
                unfocusedBorderColor = targetUnfocusedBorderColor(SttTargetField.TITLE)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focusState ->
                    voiceController.onFieldFocusChanged(SttTargetField.TITLE, focusState.isFocused)
                }
        )
        Spacer(modifier = Modifier.height(16.dp))

        // 4. 事情经过 (必填)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeaderTitle(
                title = "4. 事情经过",
                isRequired = true,
                textPrimary = textPrimary
            )
            VoiceTargetHintBadge(SttTargetField.CONTENT)
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = contentState,
            onValueChange = { newValue ->
                contentState = newValue
                onContentChange(newValue.text)
            },
            minLines = 3,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = textPrimary,
                unfocusedTextColor = textPrimary,
                focusedBorderColor = neonBlue,
                unfocusedBorderColor = targetUnfocusedBorderColor(SttTargetField.CONTENT)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focusState ->
                    voiceController.onFieldFocusChanged(SttTargetField.CONTENT, focusState.isFocused)
                }
        )
        Spacer(modifier = Modifier.height(16.dp))

        // 5. 我的感想 (可选)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeaderTitle(
                title = "5. 我的感想",
                isRequired = false,
                textPrimary = textPrimary
            )
            VoiceTargetHintBadge(SttTargetField.OWN_THOUGHTS)
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = ownThoughtsState,
            onValueChange = { newValue ->
                ownThoughtsState = newValue
                onOwnThoughtsChange(newValue.text)
            },
            minLines = 2,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = textPrimary,
                unfocusedTextColor = textPrimary,
                focusedBorderColor = neonBlue,
                unfocusedBorderColor = targetUnfocusedBorderColor(SttTargetField.OWN_THOUGHTS)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focusState ->
                    voiceController.onFieldFocusChanged(SttTargetField.OWN_THOUGHTS, focusState.isFocused)
                }
        )
    }
}

