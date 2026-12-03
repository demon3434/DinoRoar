package com.example.dinoroar.ui.diary

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.example.dinoroar.data.local.PersonCategoryEntity
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.ui.person.components.PersonFormFields
import com.example.dinoroar.utils.PinyinUtils

/**
 * 日记详情页：临时路人转正弹窗（复用统一 [PersonFormFields]）。
 */
@Composable
fun LogDetailPromotePersonDialog(
    person: PersonEntity,
    allCategories: List<PersonCategoryEntity>,
    onDismiss: () -> Unit,
    onConfirmPromote: (name: String, abbrev: String, relation: String, categoryUuid: String, colorTag: String) -> Unit
) {
    val context = LocalContext.current
    var name by remember(person.uuid) { mutableStateOf(person.name) }
    var abbrev by remember(person.uuid) { mutableStateOf(PinyinUtils.getAbbreviation(person.name)) }
    var relation by remember(person.uuid) { mutableStateOf(person.relationship) }
    var categoryUuid by remember(person.uuid, allCategories) {
        mutableStateOf(allCategories.firstOrNull()?.uuid)
    }
    var colorTag by remember(person.uuid) { mutableStateOf("red") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🌟 临时人物转正 🌟", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                ) {
                    Text(
                        text = "💡 转正后，该人物将被归入选定的正式分类下，并展现于写日记和统计页面中！",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(8.dp),
                        lineHeight = 16.sp
                    )
                }

                PersonFormFields(
                    name = name,
                    onNameChange = { name = it },
                    abbrev = abbrev,
                    onAbbrevChange = { abbrev = it },
                    relation = relation,
                    onRelationChange = { relation = it },
                    categories = allCategories,
                    selectedCategoryUuid = categoryUuid,
                    onSelectCategory = { categoryUuid = it },
                    categoryPlaceholder = "选择分类"
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isBlank()) {
                        Toast.makeText(context, "姓名不能为空！", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val targetCat = categoryUuid
                    if (targetCat == null) {
                        Toast.makeText(context, "请选择人物分类！所有正式关系人必须指定分类。", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    onConfirmPromote(name, abbrev, relation, targetCat, colorTag)
                }
            ) {
                Text("转正并保存")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

/**
 * 日记详情页：删除日记二次确认弹窗。
 */
@Composable
fun LogDetailDeleteConfirmDialog(
    cardBg: Color,
    neonAmber: Color,
    neonRed: Color,
    textSecondary: Color,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "确认删除日记？",
                color = neonAmber,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = "删除此篇日记后，本地多媒体文件将被清理，下次同步时将上报删除指令。该操作不可撤销哦！",
                color = textSecondary
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                colors = ButtonDefaults.buttonColors(containerColor = neonRed)
            ) {
                Text("删除", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = textSecondary)
            }
        },
        containerColor = cardBg,
        properties = DialogProperties(usePlatformDefaultWidth = true)
    )
}

