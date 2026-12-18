package com.example.dinoroar.ui.person

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.PersonSelectorState
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.PersonCategoryEntity
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.ui.common.voice.DinoVoiceIslandOverlay
import com.example.dinoroar.ui.common.voice.rememberSingleFieldVoiceController
import com.example.dinoroar.ui.person.components.PersonSelectChip
import com.example.dinoroar.ui.person.components.PersonTagChip
import com.example.dinoroar.ui.person.components.QuickCreateFormalPersonDialog
import com.example.dinoroar.utils.DateUtils
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonSelectScreen(
    repository: DataRepository,
    selectedUuids: List<String>,
    onNavigateBack: () -> Unit,
    onNavigateToPersonEdit: (String, Boolean, String?) -> Unit,
    syncManager: SyncManager? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var currentSelectedUuids by remember { mutableStateOf(selectedUuids.toSet()) }
    var activeCategoryUuid by remember { mutableStateOf("RECENT") }
    var showCreateFormalDialog by remember { mutableStateOf(false) }

    val searchVoiceController = rememberSingleFieldVoiceController(
        label = "搜索人物",
        isSearchField = true
    ) { recognized ->
        searchQuery = recognized
    }

    val allPersons by repository.allPersons.collectAsStateWithLifecycle(initialValue = emptyList())
    val allCategories by repository.allCategories.collectAsStateWithLifecycle(initialValue = emptyList())
    var recentPersons by remember { mutableStateOf<List<PersonEntity>>(emptyList()) }

    LaunchedEffect(Unit) {
        recentPersons = repository.getRecentPersons()
        if (syncManager != null) {
            try {
                syncManager.sync()
                recentPersons = repository.getRecentPersons()
            } catch (_: Exception) {
                // 静默失败，保持离线可用
            }
        }
    }

    LaunchedEffect(Unit) {
        PersonEditResultBus.editedPersonUuid.collect { savedUuid ->
            currentSelectedUuids = currentSelectedUuids + savedUuid
        }
    }

    val activeCategories = remember(allCategories) { allCategories.filter { !it.isDeleted } }
    val activeCategoryUuids = remember(activeCategories) { activeCategories.map { it.uuid }.toSet() }

    val rightPersons = remember(allPersons, recentPersons, searchQuery, activeCategoryUuid, activeCategoryUuids) {
        if (searchQuery.isNotBlank()) {
            allPersons.filter { person ->
                !person.isTemporary && !person.isDeleted &&
                    person.categoryUuid != null && activeCategoryUuids.contains(person.categoryUuid) &&
                    (person.name.contains(searchQuery, ignoreCase = true) ||
                        person.abbreviation.contains(searchQuery, ignoreCase = true))
            }
        } else {
            when (activeCategoryUuid) {
                "RECENT" -> recentPersons.filter { person ->
                    !person.isDeleted && !person.isTemporary &&
                        person.categoryUuid != null && activeCategoryUuids.contains(person.categoryUuid)
                }
                "ALL" -> allPersons.filter { person ->
                    !person.isTemporary && !person.isDeleted &&
                        person.categoryUuid != null && activeCategoryUuids.contains(person.categoryUuid)
                }
                else -> allPersons.filter { person ->
                    !person.isTemporary && !person.isDeleted &&
                        person.categoryUuid == activeCategoryUuid &&
                        activeCategoryUuids.contains(person.categoryUuid)
                }
            }
        }
    }

    val hasExactMatch = remember(allPersons, searchQuery, activeCategoryUuids) {
        searchQuery.isBlank() || allPersons.any {
            it.name.trim() == searchQuery.trim() && !it.isDeleted &&
                it.categoryUuid != null && activeCategoryUuids.contains(it.categoryUuid)
        }
    }

    fun confirmAndBack() {
        PersonSelectorState.onPersonsSelected?.invoke(currentSelectedUuids.toList())
        PersonSelectorState.onPersonsSelected = null
        onNavigateBack()
    }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = { Text("关联关系人物", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        IconButton(onClick = { onNavigateToPersonEdit("NEW", false, null) }) {
                            Text(text = "➕", fontSize = 18.sp)
                        }
                        TextButton(onClick = ::confirmAndBack) {
                            Text("完成 (${currentSelectedUuids.size})", fontWeight = FontWeight.Bold)
                        }
                    }
                )
            },
            bottomBar = {
                if (currentSelectedUuids.isNotEmpty()) {
                    SelectedPersonsBottomBar(
                        selectedPersons = remember(allPersons, currentSelectedUuids) {
                            allPersons.filter { currentSelectedUuids.contains(it.uuid) }
                        },
                        selectedCount = currentSelectedUuids.size,
                        onRemovePerson = { uuid -> currentSelectedUuids = currentSelectedUuids - uuid },
                        onConfirm = ::confirmAndBack
                    )
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .imePadding()
            ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("输入名字或首字母 (如 XM)") },
                leadingIcon = { Icon(imageVector = Icons.Default.Search, contentDescription = "搜索") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                shape = RoundedCornerShape(12.dp)
            )

            if (searchQuery.isNotBlank() && !hasExactMatch) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "没有找到 \"$searchQuery\"，快速将其新增为：",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = { showCreateFormalDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("正式关系人", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val leftCategories = remember(activeCategories) {
                    listOf(
                        PersonCategoryEntity(uuid = "RECENT", name = "最近常用", sortOrder = -3, createdAt = ""),
                        PersonCategoryEntity(uuid = "ALL", name = "全部", sortOrder = -2, createdAt = "")
                    ) + activeCategories
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 84.dp)
                ) {
                    items(leftCategories) { cat ->
                        val isSelected = activeCategoryUuid == cat.uuid
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { activeCategoryUuid = cat.uuid }
                                .background(if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent)
                                .padding(horizontal = 12.dp, vertical = 16.dp)
                        ) {
                            Text(
                                text = if (cat.uuid == "RECENT") "✨ ${cat.name}" else cat.name,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                VerticalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.12f)
                )

                if (rightPersons.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(3f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (searchQuery.isEmpty()) "此分类下暂无关系人哦" else "没有找到匹配的人物",
                            color = Color.Gray,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(1),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 84.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .weight(3f)
                            .fillMaxHeight()
                    ) {
                        items(rightPersons) { person ->
                            val isSelected = currentSelectedUuids.contains(person.uuid)
                            PersonSelectChip(
                                person = person,
                                isSelected = isSelected,
                                onClick = {
                                    currentSelectedUuids = if (isSelected) {
                                        currentSelectedUuids - person.uuid
                                    } else {
                                        currentSelectedUuids + person.uuid
                                    }
                                },
                                onEditClick = {
                                    onNavigateToPersonEdit(person.uuid, person.isTemporary, person.categoryUuid)
                                }
                            )
                        }
                    }
                }
            }
        }
        }

        DinoVoiceIslandOverlay(
            controller = searchVoiceController,
            visible = !showCreateFormalDialog,
            idleBottomPadding = if (currentSelectedUuids.isNotEmpty()) 76.dp else 14.dp
        )
    }

    if (showCreateFormalDialog) {
        QuickCreateFormalPersonDialog(
            initialName = searchQuery.trim(),
            activeCategories = activeCategories,
            onDismiss = { showCreateFormalDialog = false },
            onSave = { name, abbrev, relation, categoryUuid, colorTag ->
                coroutineScope.launch {
                    val pUuid = "p-" + UUID.randomUUID().toString()
                    val newPerson = PersonEntity(
                        uuid = pUuid,
                        name = name.trim(),
                        abbreviation = abbrev.uppercase(Locale.US),
                        relationship = relation.trim(),
                        categoryUuid = categoryUuid,
                        sortOrder = 0,
                        colorTag = colorTag,
                        isTemporary = false,
                        createdAt = DateUtils.nowIsoLocal()
                    )
                    repository.insertPerson(newPerson)
                    currentSelectedUuids = currentSelectedUuids + pUuid
                    showCreateFormalDialog = false
                    searchQuery = ""
                    Toast.makeText(context, "已新增关系人: ${newPerson.name}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

@Composable
private fun SelectedPersonsBottomBar(
    selectedPersons: List<PersonEntity>,
    selectedCount: Int,
    onRemovePerson: (String) -> Unit,
    onConfirm: () -> Unit
) {
    Surface(
        tonalElevation = 8.dp,
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            ) {
                items(selectedPersons) { p ->
                    PersonTagChip(
                        person = p,
                        showRelationship = false,
                        showRemoveIcon = true,
                        cornerRadius = 8.dp,
                        horizontalPadding = 8.dp,
                        verticalPadding = 4.dp,
                        fontSizeSp = 11,
                        onClick = { onRemovePerson(p.uuid) }
                    )
                }
            }

            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(40.dp)
            ) {
                Text("确定 ($selectedCount)")
            }
        }
    }
}
