package com.example.dinoroar.ui.person

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.PersonCategoryEntity
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.data.sync.SyncState
import com.example.dinoroar.ui.person.components.ArchivedCategoriesCard
import com.example.dinoroar.ui.person.components.CategoryNameInputDialog
import com.example.dinoroar.ui.person.components.CategorySection
import com.example.dinoroar.ui.person.components.PersonActionConfirmDialog
import com.example.dinoroar.utils.DateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PersonCategoryManageScreen(
    repository: DataRepository,
    syncManager: SyncManager,
    onNavigateBack: () -> Unit,
    onNavigateToPersonEdit: (String, Boolean, String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val allPersons by repository.allPersons.collectAsStateWithLifecycle(initialValue = emptyList())
    val allCategories by repository.allCategories.collectAsStateWithLifecycle(initialValue = emptyList())
    val deletedPersons by repository.deletedPersons.collectAsStateWithLifecycle(initialValue = emptyList())
    val deletedCategories by repository.deletedCategories.collectAsStateWithLifecycle(initialValue = emptyList())

    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var showEditCategoryDialog by remember { mutableStateOf<PersonCategoryEntity?>(null) }
    var categoryToDelete by remember { mutableStateOf<PersonCategoryEntity?>(null) }
    var personToDelete by remember { mutableStateOf<PersonEntity?>(null) }
    var categoryToRestore by remember { mutableStateOf<PersonCategoryEntity?>(null) }
    var personToRestore by remember { mutableStateOf<PersonEntity?>(null) }

    var isReorderMode by remember { mutableStateOf(false) }
    var isDeletedListExpanded by remember { mutableStateOf(false) }
    val syncState by syncManager.syncState.collectAsStateWithLifecycle()
    val isSyncing = syncState is SyncState.Syncing

    val groupedPersons = remember(allPersons, deletedPersons) {
        (allPersons + deletedPersons).groupBy { it.categoryUuid }
    }

    fun <T> swapOrder(list: List<T>, from: Int, to: Int): List<T> {
        val mutable = list.toMutableList()
        val temp = mutable[from]
        mutable[from] = mutable[to]
        mutable[to] = temp
        return mutable
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("管理关系人与分类", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            coroutineScope.launch {
                                when (val result = syncManager.sync(isManual = true)) {
                                    is SyncState.Success ->
                                        Toast.makeText(context, "云端拉取同步成功！", Toast.LENGTH_SHORT).show()
                                    is SyncState.Error ->
                                        Toast.makeText(context, "同步失败: ${result.error}", Toast.LENGTH_LONG).show()
                                    else -> {}
                                }
                            }
                        },
                        enabled = !isSyncing
                    ) {
                        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "云端拉取同步",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    IconButton(onClick = { isReorderMode = !isReorderMode }) {
                        Icon(
                            imageVector = if (isReorderMode) Icons.Default.Done else Icons.Default.SwapVert,
                            contentDescription = "调整顺序",
                            tint = if (isReorderMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { showAddCategoryDialog = true }) {
                        Icon(imageVector = Icons.Default.CreateNewFolder, contentDescription = "添加分类")
                    }
                    IconButton(onClick = { onNavigateToPersonEdit("NEW", false, null) }) {
                        Icon(imageVector = Icons.Default.PersonAdd, contentDescription = "添加正式关系人")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = modifier
                .padding(innerPadding)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            if (isReorderMode) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "💡 排序模式已开启：使用右侧的 ▲ / ▼ 气泡微调分类和人物的顺序吧！",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                itemsIndexed(items = allCategories, key = { _, cat -> cat.uuid }) { index, category ->
                    val personsInCategory = groupedPersons[category.uuid] ?: emptyList()
                    CategorySection(
                        category = category,
                        persons = personsInCategory,
                        index = index,
                        totalCategories = allCategories.size,
                        isReorderMode = isReorderMode,
                        onEditCategory = { showEditCategoryDialog = category },
                        onDeleteCategory = { categoryToDelete = category },
                        onMoveCategoryUp = {
                            coroutineScope.launch {
                                repository.updateCategoriesOrder(swapOrder(allCategories, index, index - 1))
                                launch(Dispatchers.IO) { syncManager.sync() }
                            }
                        },
                        onMoveCategoryDown = {
                            coroutineScope.launch {
                                repository.updateCategoriesOrder(swapOrder(allCategories, index, index + 1))
                                launch(Dispatchers.IO) { syncManager.sync() }
                            }
                        },
                        onAddPersonToCategory = { onNavigateToPersonEdit("NEW", false, category.uuid) },
                        onEditPerson = { person -> onNavigateToPersonEdit(person.uuid, false, null) },
                        onDeletePerson = { person -> personToDelete = person },
                        onRestorePerson = { person -> personToRestore = person },
                        onMovePersonUp = { personIndex ->
                            coroutineScope.launch {
                                repository.updatePersonsOrder(swapOrder(personsInCategory, personIndex, personIndex - 1))
                                launch(Dispatchers.IO) { syncManager.sync() }
                            }
                        },
                        onMovePersonDown = { personIndex ->
                            coroutineScope.launch {
                                repository.updatePersonsOrder(swapOrder(personsInCategory, personIndex, personIndex + 1))
                                launch(Dispatchers.IO) { syncManager.sync() }
                            }
                        },
                        modifier = Modifier.animateItem()
                    )
                }

                if (deletedCategories.isNotEmpty()) {
                    item(key = "STATIC_DELETED_ARCHIVE") {
                        ArchivedCategoriesCard(
                            deletedCategories = deletedCategories,
                            allPersons = allPersons,
                            isExpanded = isDeletedListExpanded,
                            onToggleExpand = { isDeletedListExpanded = !isDeletedListExpanded },
                            onRestoreCategory = { categoryToRestore = it },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }
    }

    if (showAddCategoryDialog) {
        CategoryNameInputDialog(
            title = "新增人物分类",
            label = "分类名称 (例如: 家人, 死党)",
            onDismiss = { showAddCategoryDialog = false },
            onConfirm = { trimmedName ->
                coroutineScope.launch {
                    val cat = PersonCategoryEntity(
                        uuid = "cat-" + UUID.randomUUID().toString(),
                        name = trimmedName,
                        sortOrder = allCategories.size,
                        createdAt = DateUtils.nowIsoLocal()
                    )
                    repository.insertCategory(cat)
                    showAddCategoryDialog = false
                    Toast.makeText(context, "分类已创建", Toast.LENGTH_SHORT).show()
                    launch(Dispatchers.IO) { syncManager.sync() }
                }
            }
        )
    }

    showEditCategoryDialog?.let { category ->
        CategoryNameInputDialog(
            title = "修改分类名称",
            label = "分类名称",
            initialName = category.name,
            onDismiss = { showEditCategoryDialog = null },
            onConfirm = { trimmedName ->
                coroutineScope.launch {
                    repository.insertCategory(category.copy(name = trimmedName))
                    showEditCategoryDialog = null
                    Toast.makeText(context, "已更新", Toast.LENGTH_SHORT).show()
                    launch(Dispatchers.IO) { syncManager.sync() }
                }
            }
        )
    }

    categoryToDelete?.let { category ->
        PersonActionConfirmDialog(
            title = "确认停用分类 '${category.name}'？",
            message = "确定要停用这个分类吗？停用后该分类在日记选择和首页看板中将不再显示，但其下属人物的状态本身不受影响，以往的历史数据依然完整保留。",
            confirmText = "确认停用",
            onDismiss = { categoryToDelete = null },
            onConfirm = {
                categoryToDelete = null
                coroutineScope.launch {
                    repository.deleteCategory(category.uuid)
                    Toast.makeText(context, "分类已停用", Toast.LENGTH_SHORT).show()
                    launch(Dispatchers.IO) { syncManager.sync() }
                }
            }
        )
    }

    personToDelete?.let { person ->
        PersonActionConfirmDialog(
            title = "确认停用关系人 '${person.name}'？",
            message = "确定要停用该关系人吗？停用后此人在写日记和首页看板中将不可见。以前日记中的记录依然完整保留，您随时可以在其所属的分类中重新将其恢复启用。",
            confirmText = "确认停用",
            onDismiss = { personToDelete = null },
            onConfirm = {
                personToDelete = null
                coroutineScope.launch {
                    repository.insertPerson(person.copy(isDeleted = true, isSynced = false))
                    Toast.makeText(context, "关系人 '${person.name}' 已停用", Toast.LENGTH_SHORT).show()
                    launch(Dispatchers.IO) { syncManager.sync() }
                }
            }
        )
    }

    categoryToRestore?.let { category ->
        PersonActionConfirmDialog(
            title = "确认恢复启用分类 '${category.name}'？",
            message = "恢复启用后，该分类将重新显示在写日记和首页看板的分类列表中，其以往的历史数据均保持完整。",
            confirmText = "确认启用",
            confirmColor = Color(0xFF10B981),
            onDismiss = { categoryToRestore = null },
            onConfirm = {
                categoryToRestore = null
                coroutineScope.launch {
                    val maxSort = allCategories.maxOfOrNull { it.sortOrder } ?: -1
                    repository.insertCategory(category.copy(isDeleted = false, sortOrder = maxSort + 1))
                    Toast.makeText(context, "分类 '${category.name}' 已恢复启用！", Toast.LENGTH_SHORT).show()
                    launch(Dispatchers.IO) { syncManager.sync() }
                }
            }
        )
    }

    personToRestore?.let { person ->
        PersonActionConfirmDialog(
            title = "确认恢复启用关系人 '${person.name}'？",
            message = "恢复启用后，该人物将重新显示在写日记和首页看板的人员列表中，并在其原有的分类中可见。",
            confirmText = "确认启用",
            confirmColor = Color(0xFF10B981),
            onDismiss = { personToRestore = null },
            onConfirm = {
                personToRestore = null
                coroutineScope.launch {
                    val activePersonsInCat = allPersons.filter { it.categoryUuid == person.categoryUuid && !it.isDeleted }
                    val maxSort = if (activePersonsInCat.isEmpty()) -1 else activePersonsInCat.maxOf { it.sortOrder }
                    repository.insertPerson(person.copy(isDeleted = false, sortOrder = maxSort + 1, isSynced = false))
                    Toast.makeText(context, "关系人 '${person.name}' 已恢复启用！", Toast.LENGTH_SHORT).show()
                    launch(Dispatchers.IO) { syncManager.sync() }
                }
            }
        )
    }
}
