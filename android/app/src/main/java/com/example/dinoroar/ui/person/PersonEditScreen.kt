package com.example.dinoroar.ui.person

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.CategorySelectorState
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.ui.common.voice.DinoVoiceIslandOverlay
import com.example.dinoroar.ui.common.voice.VoiceInputController
import com.example.dinoroar.ui.common.voice.VoiceTargetSpec
import com.example.dinoroar.ui.common.voice.mergeFormVoiceText
import com.example.dinoroar.ui.person.components.PersonActionConfirmDialog
import com.example.dinoroar.ui.person.components.PersonColorDotSelector
import com.example.dinoroar.ui.person.components.PersonNameAbbrevFields
import com.example.dinoroar.ui.person.components.PersonRelationField
import com.example.dinoroar.utils.DateUtils
import com.example.dinoroar.utils.PinyinUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonEditScreen(
    personUuid: String,
    isTemp: Boolean,
    defaultCategoryUuid: String?,
    repository: DataRepository,
    syncManager: SyncManager,
    onNavigateBack: () -> Unit,
    onNavigateToCategorySelect: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val allCategories by repository.allCategories.collectAsStateWithLifecycle(initialValue = emptyList())
    val deletedCategories by repository.deletedCategories.collectAsStateWithLifecycle(initialValue = emptyList())

    var personName by rememberSaveable { mutableStateOf("") }
    var personAbbrev by rememberSaveable { mutableStateOf("") }
    var personRelation by rememberSaveable { mutableStateOf("") }
    var personCategoryUuid by rememberSaveable { mutableStateOf<String?>(null) }
    var personColor by rememberSaveable { mutableStateOf("red") }
    var isNewMode by rememberSaveable { mutableStateOf(true) }
    var existingPerson by remember { mutableStateOf<PersonEntity?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var hasLoadedInitial by rememberSaveable { mutableStateOf(false) }

    val latestPersonName by rememberUpdatedState(personName)
    val latestPersonRelation by rememberUpdatedState(personRelation)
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
                    val nextName = mergeFormVoiceText(latestPersonName, recognized)
                    personName = nextName
                    personAbbrev = PinyinUtils.getAbbreviation(nextName)
                }
                "RELATION" -> {
                    personRelation = mergeFormVoiceText(latestPersonRelation, recognized)
                }
            }
        }
    }

    LaunchedEffect(personUuid, defaultCategoryUuid) {
        if (!hasLoadedInitial) {
            if (personUuid != "NEW") {
                val p = repository.getPersonByUuid(personUuid)
                if (p != null) {
                    personName = p.name
                    personAbbrev = p.abbreviation
                    personRelation = p.relationship
                    personCategoryUuid = p.categoryUuid
                    personColor = p.colorTag ?: "red"
                    isNewMode = false
                }
            } else {
                isNewMode = true
                personCategoryUuid = defaultCategoryUuid
            }
            hasLoadedInitial = true
        }
    }

    // 独立持续追踪 existingPerson，防止从分类选择器返回重建时丢失原有实体
    LaunchedEffect(personUuid) {
        if (personUuid != "NEW") {
            existingPerson = repository.getPersonByUuid(personUuid)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = if (isNewMode) "新增关系人" else if (isTemp) "🌟 临时路人转正" else "编辑人物属性",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
            if (isTemp) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    Text(
                        text = "💡 转正提示：该人物转正后将移出“临时路人”折叠区，正式展现于您的日记点选和看板分类中！",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp),
                        lineHeight = 18.sp
                    )
                }
            }

            // 姓名与拼音缩写卡片
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    PersonNameAbbrevFields(
                        name = personName,
                        abbrev = personAbbrev,
                        onNameChange = { personName = it },
                        onAbbrevChange = { personAbbrev = it },
                        abbrevLabel = "拼音首字母缩写",
                        spacing = 14.dp,
                        onNameFocusChanged = { voiceController.onFieldFocusChanged("NAME", it) }
                    )
                }
            }

            // 关系描述与快捷推荐卡片
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PersonRelationField(
                        relation = personRelation,
                        onRelationChange = { personRelation = it },
                        labelText = "关系描述",
                        placeholderText = "例如: 爸爸, 英语老师, 同桌",
                        suggestionTitle = "常用快捷推荐:",
                        highlightSelected = true,
                        onRelationFocusChanged = { voiceController.onFieldFocusChanged("RELATION", it) }
                    )
                }
            }

            // 所属分类卡片
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("所属分类:", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)

                    val selectedCategoryName = remember(allCategories, deletedCategories, personCategoryUuid) {
                        val activeCat = allCategories.find { it.uuid == personCategoryUuid }
                        if (activeCat != null) {
                            activeCat.name
                        } else {
                            val deletedCat = deletedCategories.find { it.uuid == personCategoryUuid }
                            if (deletedCat != null) "${deletedCat.name} (已停用)" else "无分类"
                        }
                    }

                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                CategorySelectorState.onCategorySelected = { uuid, _ ->
                                    personCategoryUuid = uuid
                                }
                                onNavigateToCategorySelect(personCategoryUuid)
                            }
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("📂", fontSize = 16.sp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = selectedCategoryName,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(text = "点击修改", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(text = "➔", fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            // macOS Finder 圆形标色卡片
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        "高亮色彩标签 (仿 macOS 标色):",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    PersonColorDotSelector(
                        selectedColor = personColor,
                        onSelectColor = { personColor = it }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 底部单行操作按钮组
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isNewMode) {
                    val isCurrentlyDeleted = existingPerson?.isDeleted == true
                    Button(
                        onClick = {
                            if (isCurrentlyDeleted) {
                                coroutineScope.launch {
                                    existingPerson?.let { p ->
                                        val activePersons = repository.getAllActivePersons()
                                        val personsInCategory = activePersons.filter { it.categoryUuid == p.categoryUuid && !it.isDeleted }
                                        val maxSort = if (personsInCategory.isEmpty()) -1 else personsInCategory.maxOf { it.sortOrder }
                                        repository.insertPerson(p.copy(isDeleted = false, sortOrder = maxSort + 1, isSynced = false))
                                        Toast.makeText(context, "人物已重新启用！", Toast.LENGTH_SHORT).show()
                                        launch(Dispatchers.IO) { syncManager.sync() }
                                        onNavigateBack()
                                    }
                                }
                            } else {
                                showDeleteConfirm = true
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isCurrentlyDeleted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                            contentColor = if (isCurrentlyDeleted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer
                        ),
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (isCurrentlyDeleted) "启用" else "停用", fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("取消")
                }

                Button(
                    onClick = {
                        if (personName.isBlank()) {
                            Toast.makeText(context, "姓名不能为空！", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        coroutineScope.launch {
                            var targetCategoryUuid = personCategoryUuid
                            if (targetCategoryUuid == null && allCategories.isNotEmpty()) {
                                targetCategoryUuid = allCategories.firstOrNull { !it.isDeleted }?.uuid
                                    ?: allCategories.firstOrNull()?.uuid
                            }
                            if (targetCategoryUuid == null) {
                                Toast.makeText(context, "请先创建人物分类！所有正式关系人必须落座分类。", Toast.LENGTH_LONG).show()
                                return@launch
                            }

                            val activePersons = repository.getAllActivePersons()
                            val personsInCategory = activePersons.filter { it.categoryUuid == targetCategoryUuid && !it.isDeleted }
                            val maxSort = if (personsInCategory.isEmpty()) -1 else personsInCategory.maxOf { it.sortOrder }

                            val p = existingPerson?.copy(
                                name = personName.trim(),
                                abbreviation = personAbbrev.uppercase(Locale.US),
                                relationship = personRelation.trim(),
                                categoryUuid = targetCategoryUuid,
                                sortOrder = if (existingPerson?.isTemporary == true) (maxSort + 1) else (existingPerson?.sortOrder ?: (maxSort + 1)),
                                colorTag = personColor,
                                isTemporary = false,
                                isSynced = false
                            ) ?: PersonEntity(
                                uuid = UUID.randomUUID().toString(),
                                name = personName.trim(),
                                abbreviation = personAbbrev.uppercase(Locale.US),
                                relationship = personRelation.trim(),
                                categoryUuid = targetCategoryUuid,
                                sortOrder = maxSort + 1,
                                colorTag = personColor,
                                isTemporary = false,
                                createdAt = DateUtils.nowIsoLocal(),
                                isDeleted = false,
                                isSynced = false
                            )
                            repository.insertPerson(p)
                            PersonEditResultBus.postPersonSaved(p.uuid)
                            Toast.makeText(context, if (isNewMode) "添加成功！" else "保存成功", Toast.LENGTH_SHORT).show()
                            launch(Dispatchers.IO) { syncManager.sync() }
                            onNavigateBack()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1.2f).height(46.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (isTemp) "转正并保存" else "保存", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(84.dp))
        }
        }

        DinoVoiceIslandOverlay(
            controller = voiceController,
            visible = !showDeleteConfirm
        )
    }

    if (showDeleteConfirm) {
        PersonActionConfirmDialog(
            title = "确认停用该关系人？",
            message = "停用后，他们将不再出现在选择名单中。您以前的日记记录依然会挂着他们的名字标签，且您可以随时在“已停用名单”中恢复他们。",
            confirmText = "确认停用",
            onDismiss = { showDeleteConfirm = false },
            onConfirm = {
                showDeleteConfirm = false
                coroutineScope.launch {
                    existingPerson?.let {
                        repository.softDeletePerson(it.uuid)
                        Toast.makeText(context, "人物已停用", Toast.LENGTH_SHORT).show()
                        launch(Dispatchers.IO) { syncManager.sync() }
                        onNavigateBack()
                    }
                }
            }
        )
    }
}
