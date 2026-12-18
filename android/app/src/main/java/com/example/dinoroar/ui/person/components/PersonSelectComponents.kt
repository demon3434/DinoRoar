package com.example.dinoroar.ui.person.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.local.PersonCategoryEntity
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.theme.DinoColorPalette
import com.example.dinoroar.ui.common.voice.VoiceEnabledDialogContainer
import com.example.dinoroar.ui.common.voice.VoiceInputController
import com.example.dinoroar.ui.common.voice.VoiceTargetSpec
import com.example.dinoroar.ui.common.voice.mergeFormVoiceText
import com.example.dinoroar.utils.PinyinUtils

/**
 * 人物选择列表项芯片卡片，支持点击选中及跳转属性编辑。
 */
@Composable
fun PersonSelectChip(
    person: PersonEntity,
    isSelected: Boolean,
    onClick: () -> Unit,
    onEditClick: () -> Unit
) {
    val colorPair = remember(person.colorTag, person.isTemporary) {
        if (person.isTemporary) {
            DinoColorPalette.getColorByTag("gray")
        } else {
            DinoColorPalette.getColorByTag(person.colorTag)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colorPair.bg)
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) colorPair.text else colorPair.text.copy(alpha = 0.3f),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                val displayText = if (!person.relationship.isNullOrEmpty()) {
                    "${person.name} (${person.relationship})"
                } else {
                    person.name
                }
                Text(
                    text = displayText,
                    color = colorPair.text,
                    fontSize = 14.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = FontFamily.Monospace
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "selected",
                        tint = colorPair.text,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onEditClick() }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "✏️",
                        fontSize = 13.sp,
                        modifier = Modifier.graphicsLayer(scaleX = -1f)
                    )
                }
            }
        }
    }
}

/**
 * 人物选择页：搜索无果时快速新增正式关系人弹窗（复用 [PersonFormFields]）。
 */
@Composable
fun QuickCreateFormalPersonDialog(
    initialName: String,
    activeCategories: List<PersonCategoryEntity>,
    onDismiss: () -> Unit,
    onSave: (name: String, abbrev: String, relation: String, categoryUuid: String, colorTag: String) -> Unit
) {
    val context = LocalContext.current
    var name by remember(initialName) { mutableStateOf(initialName) }
    var abbrev by remember(initialName) { mutableStateOf(PinyinUtils.getAbbreviation(initialName)) }
    var relation by remember { mutableStateOf("") }
    var categoryUuid by remember(activeCategories) { mutableStateOf(activeCategories.firstOrNull()?.uuid) }
    var colorTag by remember { mutableStateOf("red") }

    val latestName by rememberUpdatedState(name)
    val latestRelation by rememberUpdatedState(relation)
    val voiceController = remember {
        VoiceInputController(
            targets = listOf(
                VoiceTargetSpec("NAME", "姓名"),
                VoiceTargetSpec("RELATION", "关系")
            ),
            initialTargetKey = "NAME"
        ) { targetKey, recognized ->
            when (targetKey) {
                "NAME" -> {
                    val nextName = mergeFormVoiceText(latestName, recognized)
                    name = nextName
                    abbrev = PinyinUtils.getAbbreviation(nextName)
                }
                "RELATION" -> {
                    relation = mergeFormVoiceText(latestRelation, recognized)
                }
            }
        }
    }

    VoiceEnabledDialogContainer(
        onDismiss = onDismiss,
        voiceController = voiceController,
        cardContainerColor = MaterialTheme.colorScheme.surface,
        borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    ) {
        Text("新增正式关系人", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Spacer(modifier = Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PersonFormFields(
                name = name,
                onNameChange = { name = it },
                abbrev = abbrev,
                onAbbrevChange = { abbrev = it },
                relation = relation,
                onRelationChange = { relation = it },
                categories = activeCategories,
                selectedCategoryUuid = categoryUuid,
                onSelectCategory = { categoryUuid = it },
                categoryPlaceholder = "未指定",
                showColorSelector = true,
                selectedColor = colorTag,
                onSelectColor = { colorTag = it },
                onNameFocusChanged = { voiceController.onFieldFocusChanged("NAME", it) },
                onRelationFocusChanged = { voiceController.onFieldFocusChanged("RELATION", it) }
            )
        }

        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
        ) {
            OutlinedButton(onClick = onDismiss) {
                Text("取消")
            }
            Button(
                onClick = {
                    if (name.isBlank()) {
                        Toast.makeText(context, "姓名不能为空！", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val targetCategory = categoryUuid
                    if (targetCategory == null) {
                        Toast.makeText(context, "请先在管理页面创建分类！所有正式关系人必须落座分类。", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    onSave(name, abbrev, relation, targetCategory, colorTag)
                }
            ) {
                Text("保存")
            }
        }
    }
}

