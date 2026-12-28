package com.example.dinoroar.ui.diary

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import com.example.dinoroar.PersonSelectorState
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.ActivityStateTracker
import com.example.dinoroar.data.local.EnergyBoostCacheStore
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.media.AudioRecorder
import com.example.dinoroar.media.MediaCompressor
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.stt.SttCoordinator
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.sticker.StickerPickerActivity
import com.example.dinoroar.utils.DateUtils
import java.io.File

// 进程内存级标志：避免用户拒绝预申请录音权限后，每次进入写日记页面都重复弹窗打扰
@Volatile
private var hasPreRequestedAudioPermissionInSession: Boolean = false

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogCreateScreen(
    repository: DataRepository,
    syncManager: SyncManager,
    audioRecorder: AudioRecorder,
    sttCoordinator: SttCoordinator,
    mediaCompressor: MediaCompressor,
    apiService: DinoApiService,
    securePrefs: SecurePrefs,
    editingLogUuid: String? = null,
    onNavigateBack: () -> Unit,
    onNavigateToPersonSelect: (List<String>) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sessionUuid = remember { editingLogUuid ?: "TEMP_DRAFT_KEY" }

    val viewModel: LogCreateViewModel = viewModel(
        factory = remember(repository, syncManager, audioRecorder, mediaCompressor, securePrefs, System.identityHashCode(apiService)) {
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return LogCreateViewModel(
                        repository = repository,
                        syncManager = syncManager,
                        audioRecorder = audioRecorder,
                        mediaCompressor = mediaCompressor,
                        securePrefs = securePrefs,
                        apiService = apiService
                    ) as T
                }
            }
        }
    )

    val serverBaseUrl by viewModel.serverBaseUrl.collectAsStateWithLifecycle()
    val stickerCacheMap by viewModel.stickerCacheMap.collectAsStateWithLifecycle()
    val boostStore = remember(securePrefs) { EnergyBoostCacheStore(securePrefs) }
    val activeBoostSummary by boostStore.summaryFlow.collectAsStateWithLifecycle(
        initialValue = boostStore.readCachedSummary()
    )

    var showMoodSelectScreen by remember { mutableStateOf(false) }
    var showExitConfirmDialog by remember { mutableStateOf(false) }
    var showCreatePersonDialog by remember { mutableStateOf(false) }

    val allPersons by repository.allPersons.collectAsStateWithLifecycle(initialValue = emptyList())
    val allDinoConfigs by repository.getAllActiveDinoConfigsFlow().collectAsStateWithLifecycle(initialValue = emptyList())

    val hasChanges = viewModel.title.isNotBlank() || viewModel.content.isNotBlank() ||
        viewModel.ownThoughts.isNotBlank() || viewModel.stickers.isNotEmpty() ||
        viewModel.canvasInstanceId != null || viewModel.selectedImageUris.isNotEmpty() ||
        viewModel.selectedVideoUris.isNotEmpty() || viewModel.recordedFiles.isNotEmpty() ||
        viewModel.selectedPersonUuids.isNotEmpty() || viewModel.selectedMoodDinoId != 1

    var tempPhotoUriStr by rememberSaveable { mutableStateOf<String?>(null) }
    var tempVideoUriStr by rememberSaveable { mutableStateOf<String?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var previewImageUri by remember { mutableStateOf<Uri?>(null) }

    var selectedPersons by remember { mutableStateOf<List<PersonEntity>>(emptyList()) }
    LaunchedEffect(viewModel.selectedPersonUuids, allPersons) {
        val list = mutableListOf<PersonEntity>()
        viewModel.selectedPersonUuids.forEach { uuid ->
            repository.getPersonByUuid(uuid)?.let { list.add(it) }
        }
        selectedPersons = list
    }

    val performSaveDiary = { skipSync: Boolean ->
        viewModel.saveDiary(context, skipSync) { success, msg ->
            if (!success && msg != null) {
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            } else if (success) {
                Toast.makeText(
                    context,
                    if (skipSync) {
                        "🎈 秘密已悄悄藏进小树洞啦！\n⚠️ 注意：这仅仅保存在手机临时缓存里，如果清理手机垃圾缓存，秘密会丢失哦，记得及时【存入秘密基地】妥善同步！"
                    } else {
                        msg ?: "✨ 秘密正在传送至秘密基地，小恐龙会在后台帮你安全存盘哦～"
                    },
                    Toast.LENGTH_LONG
                ).show()
                onNavigateBack()
            }
        }
    }

    LaunchedEffect(sessionUuid) {
        viewModel.setupSession(sessionUuid, editingLogUuid, StorageDirs.userMediaCacheDir(context))
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.persistDraftNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            ActivityStateTracker.resetSystemJumps()
        }
    }

    // 新建日记防抖自动保存草稿（避免拍照切出或系统低内存杀进程丢失内容）
    val draftReadyCount = viewModel.tempAttachments.count { it.status == "ready" }
    LaunchedEffect(
        editingLogUuid, viewModel.selectedMoodDinoId, viewModel.title, viewModel.content,
        viewModel.ownThoughts, viewModel.selectedPersonUuids, viewModel.stickers.size,
        viewModel.canvasInstanceId, viewModel.canvasAspectRatio, draftReadyCount
    ) {
        if (editingLogUuid != null) return@LaunchedEffect
        delay(600L)
        viewModel.persistDraftNow()
    }

    val dinos = remember(allDinoConfigs) { getDinoMoodList(allDinoConfigs) }
    val launchers = rememberLogCreateLaunchers(
        viewModel = viewModel,
        audioRecorder = audioRecorder,
        getPendingPhotoUri = { tempPhotoUriStr?.let(Uri::parse) },
        getPendingVideoUri = { tempVideoUriStr?.let(Uri::parse) },
        onRecordingStarted = { isRecording = true }
    )

    // 进入写日记页静默预申请录音权限（仅申请权限，不触发自动录音），并刷新加倍活动缓存
    LaunchedEffect(Unit) {
        if (editingLogUuid == null) {
            boostStore.refreshFromServerQuietly(apiService)
        }
        sttCoordinator.prepareForEditor()
        if (!hasPreRequestedAudioPermissionInSession && sttCoordinator.uiState.value.isFeatureEnabled) {
            val hasAudioPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasAudioPerm) {
                hasPreRequestedAudioPermissionInSession = true
                launchers.preRequestAudioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    BackHandler(enabled = showMoodSelectScreen) {
        showMoodSelectScreen = false
    }
    BackHandler(enabled = !showMoodSelectScreen && hasChanges) {
        showExitConfirmDialog = true
    }
    BackHandler(enabled = !showMoodSelectScreen && !hasChanges) {
        viewModel.clearSession()
        onNavigateBack()
    }

    val appColors = LocalAppColors.current
    val uiState = LogCreateUiState(
        selectedMoodDinoId = viewModel.selectedMoodDinoId,
        dinos = dinos,
        showMoodSelectScreen = showMoodSelectScreen,
        selectedPersons = selectedPersons,
        selectedPersonUuids = viewModel.selectedPersonUuids,
        title = viewModel.title,
        content = viewModel.content,
        ownThoughts = viewModel.ownThoughts,
        stickers = viewModel.stickers,
        stickerCacheMap = stickerCacheMap,
        serverBaseUrl = serverBaseUrl,
        canvasInstanceId = viewModel.canvasInstanceId,
        canvasAspectRatio = viewModel.canvasAspectRatio,
        canvasImageUrl = viewModel.canvasImageUrl,
        selectedImageUris = viewModel.selectedImageUris,
        selectedVideoUris = viewModel.selectedVideoUris,
        recordedFiles = viewModel.recordedFiles,
        isRecording = isRecording,
        tempAttachments = viewModel.tempAttachments,
        initialAttachments = viewModel.initialAttachments,
        isCompressing = viewModel.isCompressing,
        showExitConfirmDialog = showExitConfirmDialog,
        previewImageUri = previewImageUri,
        hideMainVoiceIsland = showCreatePersonDialog,
        isEditMode = viewModel.isEditMode,
        activeBoostSummary = activeBoostSummary,
        showRestoredDraftBanner = viewModel.showRestoredDraftBanner
    )

    val callbacks = LogCreateCallbacks(
        onMoodClick = { showMoodSelectScreen = true },
        onMoodSelected = {
            viewModel.selectedMoodDinoId = it
            showMoodSelectScreen = false
        },
        onMoodSelectBack = { showMoodSelectScreen = false },
        onNavigateToPersonSelect = {
            viewModel.persistDraftNow()
            PersonSelectorState.onPersonsSelected = { uuids ->
                viewModel.selectedPersonUuids = uuids.toSet()
            }
            onNavigateToPersonSelect(viewModel.selectedPersonUuids.toList())
        },
        onTitleChange = { viewModel.title = it },
        onContentChange = { viewModel.content = it },
        onOwnThoughtsChange = { viewModel.ownThoughts = it },
        onSelectCanvasClick = {
            viewModel.persistDraftNow()
            val intent = Intent(context, CanvasPickerActivity::class.java).apply {
                putExtra("current_canvas_instance_id", viewModel.canvasInstanceId ?: -1)
                putExtra("current_canvas_aspect_ratio", viewModel.canvasAspectRatio)
            }
            launchers.canvasPickerLauncher.launch(intent)
        },
        onSelectStickerClick = {
            viewModel.persistDraftNow()
            val currentIds = viewModel.stickers.map { it.dinoId }
            val intent = Intent(context, StickerPickerActivity::class.java).apply {
                putStringArrayListExtra("already_used_sticker_ids", ArrayList(currentIds))
                viewModel.canvasCollectionId?.let { cid ->
                    putExtra("current_canvas_collection_id", cid)
                }
            }
            launchers.stickerPickerLauncher.launch(intent)
        },
        onPickImage = {
            viewModel.persistDraftNow()
            launchers.launchSystemJump(false) { launchers.imagePickerLauncher.launch("image/*") }
        },
        onCaptureImage = {
            viewModel.persistDraftNow()
            val photoFile = File(StorageDirs.userMediaCacheDir(context), "CAP_${DateUtils.nowFileTimestamp()}.jpg")
            val uri = FileProvider.getUriForFile(context, "com.example.dinoroar.fileprovider", photoFile)
            tempPhotoUriStr = uri.toString()
            launchers.launchSystemJump(true) { launchers.cameraImageLauncher.launch(uri) }
        },
        onPickVideo = {
            viewModel.persistDraftNow()
            launchers.launchSystemJump(false) { launchers.videoPickerLauncher.launch("video/*") }
        },
        onCaptureVideo = {
            viewModel.persistDraftNow()
            val videoFile = File(StorageDirs.userMediaCacheDir(context), "CAP_${DateUtils.nowFileTimestamp()}.mp4")
            val uri = FileProvider.getUriForFile(context, "com.example.dinoroar.fileprovider", videoFile)
            tempVideoUriStr = uri.toString()
            launchers.launchSystemJump(true) { launchers.cameraVideoLauncher.launch(uri) }
        },
        onPickAudio = {
            viewModel.persistDraftNow()
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "audio/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    getInitialAudioUri()?.let { putExtra(DocumentsContract.EXTRA_INITIAL_URI, it) }
                }
            }
            launchers.launchSystemJump(false) { launchers.audioPickerLauncher.launch(intent) }
        },
        onToggleRecording = {
            if (isRecording) {
                val voiceFile = audioRecorder.stopRecording()
                isRecording = false
                if (voiceFile != null) {
                    if (viewModel.recordedFiles.size < 5) {
                        viewModel.processAndAddAudio(context, voiceFile)
                    } else {
                        Toast.makeText(context, "留言最多录制 5 段哦！", Toast.LENGTH_SHORT).show()
                        voiceFile.delete()
                    }
                }
            } else if (viewModel.recordedFiles.size >= 5) {
                Toast.makeText(context, "留言最多录制 5 段哦！", Toast.LENGTH_SHORT).show()
            } else {
                val hasPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPerm) {
                    isRecording = audioRecorder.startRecording() != null
                } else {
                    launchers.audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        },
        onPreviewImage = { previewImageUri = it },
        onRemoveImage = { viewModel.removeImage(it) },
        onRemoveVideo = { viewModel.removeVideo(it) },
        onRemoveAudio = { viewModel.removeAudio(it) },
        onSaveToBase = { performSaveDiary(false) },
        onSaveToTreehole = { performSaveDiary(true) },
        onExitConfirmDismiss = { showExitConfirmDialog = false },
        onExitConfirmSaveToBase = { showExitConfirmDialog = false; performSaveDiary(false) },
        onExitConfirmSaveToTreehole = { showExitConfirmDialog = false; performSaveDiary(true) },
        onExitConfirmDiscard = {
            viewModel.discardDraftAndClearSession()
            showExitConfirmDialog = false
            onNavigateBack()
        },
        onPreviewImageDismiss = { previewImageUri = null },
        onBackClick = {
            if (hasChanges) {
                showExitConfirmDialog = true
            } else {
                viewModel.clearSession()
                onNavigateBack()
            }
        },
        onDismissRestoredDraftBanner = { viewModel.dismissRestoredDraftBanner() },
        onDiscardRestoredDraft = { viewModel.discardRestoredDraft() }
    )

    LogCreateScreenContent(
        state = uiState,
        callbacks = callbacks,
        audioRecorder = audioRecorder,
        sttCoordinator = sttCoordinator,
        apiService = apiService,
        securePrefs = securePrefs,
        modifier = modifier
    )

    if (showCreatePersonDialog) {
        LogCreatePersonDialog(
            onDismiss = { showCreatePersonDialog = false },
            neonAmber = appColors.neonAmber,
            onCreatePerson = { name, abbrev, relation ->
                viewModel.createPerson(name, abbrev, relation) {
                    showCreatePersonDialog = false
                }
            }
        )
    }

    // Fetch-Before-Edit: 云端最新日记预拉取过渡提示
    if (viewModel.isRefreshingRemote) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = appColors.cardBg),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, appColors.neonBlue.copy(alpha = 0.5f)),
                elevation = CardDefaults.cardElevation(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = appColors.neonBlue,
                        strokeWidth = 2.5.dp
                    )
                    Text(
                        text = "☁️ 正在从秘密基地载入最新日记...",
                        color = appColors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
