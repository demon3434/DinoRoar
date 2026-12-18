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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.local.PersonCategoryEntity
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.theme.DinoColorPalette
import com.example.dinoroar.utils.PinyinUtils

/** 关系人常用快捷标签建议 */
val DEFAULT_RELATION_SUGGESTIONS: List<String> = listOf(
    "好朋友", "普通同学", "老师", "家长", "邻居"
)

/**
 * 统一人物高亮标签组件，适用于日记详情页、日记编辑页与已选底部悬浮条。
 */
@Composable
fun PersonTagChip(
    person: PersonEntity,
    modifier: Modifier = Modifier,
    showRelationship: Boolean = true,
    suffix: String = "",
    showRemoveIcon: Boolean = false,
    borderAlpha: Float = 0.5f,
    cornerRadius: Dp = 12.dp,
    horizontalPadding: Dp = 10.dp,
    verticalPadding: Dp = 4.dp,
    fontSizeSp: Int = 12,
    onClick: (() -> Unit)? = null
) {
    val colorPair = remember(person.colorTag, person.isTemporary) {
        if (person.isTemporary) {
            DinoColorPalette.getColorByTag("gray")
        } else {
            DinoColorPalette.getColorByTag(person.colorTag)
        }
    }
    val shape = RoundedCornerShape(cornerRadius)
    val baseLabel = if (showRelationship && !person.relationship.isNullOrEmpty()) {
        "${person.name} (${person.relationship})"
    } else {
        person.name
    }
    val clickModifier = if (onClick != null) {
        Modifier.clickable { onClick() }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(colorPair.bg)
            .border(1.dp, colorPair.text.copy(alpha = borderAlpha), shape)
            .then(clickModifier)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "$baseLabel$suffix",
                color = colorPair.text,
                fontSize = fontSizeSp.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
            if (showRemoveIcon) {
                Text(
                    text = "×",
                    color = colorPair.text.copy(alpha = 0.6f),
                    fontSize = 12.sp
                )
            }
        }
    }
}

/**
 * 姓名与拼音首字母缩写输入组，姓名变更时自动提取首字母并同步更新缩写。
 */
@Composable
fun PersonNameAbbrevFields(
    name: String,
    abbrev: String,
    onNameChange: (String) -> Unit,
    onAbbrevChange: (String) -> Unit,
    abbrevLabel: String = "首字母缩写",
    spacing: Dp = 8.dp,
    onNameFocusChanged: (Boolean) -> Unit = {}
) {
    Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
        OutlinedTextField(
            value = name,
            onValueChange = { newName ->
                onNameChange(newName)
                onAbbrevChange(PinyinUtils.getAbbreviation(newName))
            },
            label = { Text("姓名") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onNameFocusChanged(it.isFocused) }
        )
        OutlinedTextField(
            value = abbrev,
            onValueChange = onAbbrevChange,
            label = { Text(abbrevLabel) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * 关系描述输入框与快捷推荐标签条。
 */
@Composable
fun PersonRelationField(
    relation: String,
    onRelationChange: (String) -> Unit,
    suggestions: List<String> = DEFAULT_RELATION_SUGGESTIONS,
    maxSuggestions: Int = suggestions.size,
    labelText: String = "关系描述 (如爸爸, 同桌)",
    placeholderText: String? = null,
    suggestionTitle: String = "常用推荐:",
    highlightSelected: Boolean = false,
    onRelationFocusChanged: (Boolean) -> Unit = {}
) {
    OutlinedTextField(
        value = relation,
        onValueChange = onRelationChange,
        label = { Text(labelText) },
        placeholder = placeholderText?.let { text -> { Text(text) } },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { onRelationFocusChanged(it.isFocused) }
    )

    Text(
        text = suggestionTitle,
        fontSize = if (highlightSelected) 12.sp else 11.sp,
        color = if (highlightSelected) MaterialTheme.colorScheme.onSurfaceVariant else Color.Gray
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(if (highlightSelected) 6.dp else 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        suggestions.take(maxSuggestions).forEach { suggestion ->
            val isChosen = highlightSelected && relation == suggestion
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .then(
                        if (highlightSelected) {
                            Modifier.background(
                                if (isChosen) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            )
                        } else Modifier
                    )
                    .border(
                        width = 1.dp,
                        color = if (isChosen) MaterialTheme.colorScheme.primary
                        else if (highlightSelected) MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                        else MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .clickable { onRelationChange(suggestion) }
                    .padding(
                        horizontal = if (highlightSelected) 10.dp else 8.dp,
                        vertical = if (highlightSelected) 6.dp else 4.dp
                    )
            ) {
                Text(
                    text = suggestion,
                    fontSize = 11.sp,
                    color = if (isChosen) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    fontWeight = if (isChosen) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

/**
 * 所属分类下拉选择器，供路人转正弹窗与快速新增关系人弹窗共用。
 */
@Composable
fun PersonCategoryDropdown(
    categories: List<PersonCategoryEntity>,
    selectedCategoryUuid: String?,
    onSelectCategory: (String) -> Unit,
    placeholder: String = "选择分类"
) {
    if (categories.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val currentCategoryName = categories.find { it.uuid == selectedCategoryUuid }?.name ?: placeholder

    Text("所属分类:", fontSize = 11.sp, color = Color.Gray)
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(currentCategoryName)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text(category.name) },
                    onClick = {
                        onSelectCategory(category.uuid)
                        expanded = false
                    }
                )
            }
        }
    }
}

/**
 * 弹窗中的方形高亮色块选择器。
 */
@Composable
fun PersonColorSquareSelector(
    selectedColor: String,
    onSelectColor: (String) -> Unit
) {
    Text("高亮色彩:", fontSize = 11.sp, color = Color.Gray)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        DinoColorPalette.allColorTags.forEach { tag ->
            val isColorSelected = selectedColor == tag
            val colorPair = DinoColorPalette.getColorByTag(tag)
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colorPair.bg)
                    .border(
                        width = if (isColorSelected) 2.dp else 1.dp,
                        color = if (isColorSelected) colorPair.text else Color.Transparent,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .clickable { onSelectColor(tag) }
                    .padding(4.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isColorSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "selected",
                        tint = colorPair.text,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * 人物属性页使用的 macOS Finder 风格圆形标色选择器。
 */
@Composable
fun PersonColorDotSelector(
    selectedColor: String,
    onSelectColor: (String) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
    ) {
        DinoColorPalette.macOSColorMap.forEach { (tag, color) ->
            val isSelected = selectedColor == tag
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) color.copy(alpha = 0.15f) else Color.Transparent)
                    .border(
                        width = if (isSelected) 2.dp else 0.dp,
                        color = if (isSelected) color else Color.Transparent,
                        shape = CircleShape
                    )
                    .clickable { onSelectColor(tag) },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(color)
                        .shadow(1.dp, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "checked",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 弹窗场景下的关系人通用表单组合（姓名、拼音缩写、关系及推荐、所属分类、可选高亮色彩）。
 */
@Composable
fun PersonFormFields(
    name: String,
    onNameChange: (String) -> Unit,
    abbrev: String,
    onAbbrevChange: (String) -> Unit,
    relation: String,
    onRelationChange: (String) -> Unit,
    categories: List<PersonCategoryEntity>,
    selectedCategoryUuid: String?,
    onSelectCategory: (String) -> Unit,
    categoryPlaceholder: String = "选择分类",
    showColorSelector: Boolean = false,
    selectedColor: String = "red",
    onSelectColor: (String) -> Unit = {},
    onNameFocusChanged: (Boolean) -> Unit = {},
    onRelationFocusChanged: (Boolean) -> Unit = {}
) {
    PersonNameAbbrevFields(
        name = name,
        abbrev = abbrev,
        onNameChange = onNameChange,
        onAbbrevChange = onAbbrevChange,
        onNameFocusChanged = onNameFocusChanged
    )
    PersonRelationField(
        relation = relation,
        onRelationChange = onRelationChange,
        maxSuggestions = 4,
        onRelationFocusChanged = onRelationFocusChanged
    )
    PersonCategoryDropdown(
        categories = categories,
        selectedCategoryUuid = selectedCategoryUuid,
        onSelectCategory = onSelectCategory,
        placeholder = categoryPlaceholder
    )
    if (showColorSelector) {
        PersonColorSquareSelector(
            selectedColor = selectedColor,
            onSelectColor = onSelectColor
        )
    }
}

