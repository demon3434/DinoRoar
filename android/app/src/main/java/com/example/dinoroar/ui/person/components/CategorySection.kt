package com.example.dinoroar.ui.person.components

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.local.PersonCategoryEntity
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.theme.DinoColorPalette

/**
 * 关系人分类管理页单个分类卡片（包含分类操作栏、排序模式上下移及成员列表）。
 */
@Composable
fun CategorySection(
    category: PersonCategoryEntity,
    persons: List<PersonEntity>,
    index: Int,
    totalCategories: Int,
    isReorderMode: Boolean,
    onEditCategory: () -> Unit,
    onDeleteCategory: () -> Unit,
    onMoveCategoryUp: () -> Unit,
    onMoveCategoryDown: () -> Unit,
    onAddPersonToCategory: () -> Unit,
    onEditPerson: (PersonEntity) -> Unit,
    onDeletePerson: (PersonEntity) -> Unit,
    onRestorePerson: (PersonEntity) -> Unit,
    onMovePersonUp: (Int) -> Unit,
    onMovePersonDown: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                shape = RoundedCornerShape(12.dp)
            )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "📂 ${category.name}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "(${persons.size}人)",
                        fontSize = 12.sp,
                        color = Color.Gray
                    )
                }

                if (isReorderMode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = onMoveCategoryUp,
                            enabled = index > 0,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = "up",
                                tint = if (index > 0) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.4f)
                            )
                        }
                        IconButton(
                            onClick = onMoveCategoryDown,
                            enabled = index < totalCategories - 1,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = "down",
                                tint = if (index < totalCategories - 1) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.4f)
                            )
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = onAddPersonToCategory, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "在此分类下新增关系人",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = onEditCategory, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "edit",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(onClick = onDeleteCategory, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.Block,
                                contentDescription = "disable",
                                tint = Color.Red,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (persons.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "暂无成员", fontSize = 12.sp, color = Color.Gray)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    persons.forEachIndexed { personIndex, person ->
                        CategoryPersonRow(
                            person = person,
                            personIndex = personIndex,
                            totalPersons = persons.size,
                            isReorderMode = isReorderMode,
                            onEditPerson = { onEditPerson(person) },
                            onDeletePerson = { onDeletePerson(person) },
                            onRestorePerson = { onRestorePerson(person) },
                            onMoveUp = { onMovePersonUp(personIndex) },
                            onMoveDown = { onMovePersonDown(personIndex) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryPersonRow(
    person: PersonEntity,
    personIndex: Int,
    totalPersons: Int,
    isReorderMode: Boolean,
    onEditPerson: () -> Unit,
    onDeletePerson: () -> Unit,
    onRestorePerson: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    val isPersonDeleted = person.isDeleted
    val colorPair = remember(person.colorTag) {
        DinoColorPalette.getColorByTag(person.colorTag)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = if (isPersonDeleted) Color.Gray.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                shape = RoundedCornerShape(8.dp)
            )
            .clickable { onEditPerson() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = if (isPersonDeleted) Modifier.alpha(0.5f) else Modifier
        ) {
            Text(
                text = person.name,
                fontSize = 14.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = if (isPersonDeleted) Color.Gray else Color.Unspecified
            )
            if (!person.relationship.isNullOrEmpty()) {
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isPersonDeleted) Color.LightGray.copy(alpha = 0.4f) else colorPair.bg)
                        .border(
                            1.dp,
                            if (isPersonDeleted) Color.Gray.copy(alpha = 0.2f) else colorPair.text.copy(alpha = 0.4f),
                            RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = person.relationship,
                        color = if (isPersonDeleted) Color.Gray else colorPair.text,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (isReorderMode) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = personIndex > 0 && !isPersonDeleted,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = "up",
                        modifier = Modifier.size(18.dp),
                        tint = if (personIndex > 0 && !isPersonDeleted) MaterialTheme.colorScheme.secondary else Color.Gray.copy(alpha = 0.4f)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = personIndex < totalPersons - 1 && !isPersonDeleted,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "down",
                        modifier = Modifier.size(18.dp),
                        tint = if (personIndex < totalPersons - 1 && !isPersonDeleted) MaterialTheme.colorScheme.secondary else Color.Gray.copy(alpha = 0.4f)
                    )
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isPersonDeleted) {
                    IconButton(onClick = onRestorePerson, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.Autorenew,
                            contentDescription = "恢复启用人物",
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    IconButton(onClick = onDeletePerson, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.Block,
                            contentDescription = "停用人物",
                            tint = Color.Red.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "edit",
                    tint = Color.Gray,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

