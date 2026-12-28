@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.media3.common.util.UnstableApi::class)
package com.example.dinoroar.ui.diary

import android.net.Uri
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.AttachmentEntity
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.data.repository.AiPhotoPlayStore
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.data.sync.AiNotificationCoordinator
import com.example.dinoroar.data.sync.SyncManager
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.PhotoCompanionPlayOverlay
import com.example.dinoroar.ui.common.ZoomableImagePreviewDialog
import com.example.dinoroar.ui.diary.components.AiFeedbackSection
import com.example.dinoroar.ui.diary.components.LogDetailMoodCard
import com.example.dinoroar.ui.diary.components.LogDetailOwnThoughtsBox
import com.example.dinoroar.ui.diary.components.LogDetailTimestamps
import com.example.dinoroar.ui.main.getDinoMoodLabel
import com.example.dinoroar.ui.main.getDinoMoodTip
import com.example.dinoroar.ui.main.getDinoName
import com.example.dinoroar.ui.main.getDinoResource
import com.example.dinoroar.ui.person.components.PersonTagChip
import com.example.dinoroar.utils.DateUtils
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, UnstableApi::class, ExperimentalLayoutApi::class)
@Composable
fun LogDetailScreen(
    repository: DataRepository,
    syncManager: SyncManager,
    apiService: DinoApiService,
    securePrefs: SecurePrefs,
    aiRepository: AiRepository? = null,
    aiNotificationCoordinator: AiNotificationCoordinator? = null,
    logUuid: String,
    initialPhotoUuid: String? = null,
    initialPlayMode: String? = null,
    onNavigateBack: () -> Unit,
    onNavigateToEdit: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val viewModel: LogDetailViewModel = viewModel(
        key = "log_detail_$logUuid",
        factory = remember(repository, syncManager, System.identityHashCode(apiService), securePrefs, logUuid) {
            LogDetailViewModel.Factory(repository, syncManager, apiService, securePrefs, logUuid)
        }
    )

    LaunchedEffect(logUuid) {
        viewModel.refreshLog()
    }

    val allCategories by viewModel.allCategories.collectAsStateWithLifecycle()
    val attachments by viewModel.attachments.collectAsStateWithLifecycle()
    val associatedPersons by viewModel.associatedPersons.collectAsStateWithLifecycle()
    val logCanvas by viewModel.logCanvas.collectAsStateWithLifecycle()
    val canvasImageUrl by viewModel.canvasImageUrl.collectAsStateWithLifecycle()
    val serverBaseUrl by viewModel.serverBaseUrl.collectAsStateWithLifecycle()
    val stickersConfig by viewModel.stickersConfig.collectAsStateWithLifecycle()

    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var promoteTargetPerson by remember { mutableStateOf<PersonEntity?>(null) }
    var activePlayVideoAttachment by remember { mutableStateOf<AttachmentEntity?>(null) }
    var activePlayVideoUrl by remember { mutableStateOf<String?>(null) }

    val item = viewModel.logWithConfig ?: return
    val log = item.log
    val dinoConfig = item.dinoConfig

    val appColors = LocalAppColors.current
    val dinoResId = remember(dinoConfig, log.moodDinoId) {
        if (dinoConfig != null) {
            val resourceName = "mood_" + dinoConfig.legacyKey.lowercase(Locale.US)
            val resId = context.resources.getIdentifier(resourceName, "drawable", context.packageName)
            if (resId != 0) resId else getDinoResource(log.moodDinoId)
        } else {
            getDinoResource(log.moodDinoId)
        }
    }
    val dinoName = dinoConfig?.name ?: getDinoName(log.moodDinoId)
    val dinoMood = dinoConfig?.moodLabel ?: getDinoMoodLabel(log.moodDinoId)
    val moodTip = dinoConfig?.moodTip ?: getDinoMoodTip(log.moodDinoId)

    val imageAttachments = remember(attachments) { attachments.filter { it.mimeType.startsWith("image/") } }
    val videoAttachments = remember(attachments) { attachments.filter { it.mimeType.startsWith("video/") } }
    val audioAttachments = remember(attachments) { attachments.filter { it.mimeType.startsWith("audio/") } }
    val previewImageAttachment = remember(viewModel.previewingImageUuid, imageAttachments) {
        viewModel.previewingImageUuid?.let { uuid -> imageAttachments.firstOrNull { it.uuid == uuid } }
    }
    var deepLinkHandled by remember(logUuid, initialPhotoUuid, initialPlayMode) { mutableStateOf(false) }

    LaunchedEffect(initialPhotoUuid, initialPlayMode, imageAttachments) {
        if (deepLinkHandled || initialPhotoUuid.isNullOrBlank()) return@LaunchedEffect
        val target = imageAttachments.firstOrNull { it.uuid == initialPhotoUuid } ?: return@LaunchedEffect
        deepLinkHandled = true
        val file = StorageDirs.resolveUserMediaFile(context, target.localFilePath, "${target.uuid}_image.png")
        if (viewModel.ensureImageDownloaded(context, target, file)) {
            viewModel.openImagePreview(target.uuid, initialPlayMode)
        }
    }

    DisposableEffect(viewModel.previewingImageUuid, aiNotificationCoordinator) {
        aiNotificationCoordinator?.setActiveViewingPhoto(viewModel.previewingImageUuid)
        onDispose { aiNotificationCoordinator?.setActiveViewingPhoto(null) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "🦖 日记全文 🦕",
                        color = appColors.neonAmber,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = appColors.neonAmber
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { onNavigateToEdit(logUuid) }) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit",
                            tint = appColors.neonAmber
                        )
                    }
                    IconButton(onClick = { showDeleteConfirmDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = appColors.neonRed
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = appColors.darkBg)
            )
        },
        containerColor = appColors.darkBg,
        modifier = modifier
    ) { innerPadding ->
        val detailScrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(detailScrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 标题与时间展示
            val displayTitle = if (log.title.isNullOrBlank()) {
                "无标题"
            } else if (log.title.length > 10) {
                log.title.substring(0, 10) + "..."
            } else {
                log.title
            }
            Text(
                text = displayTitle,
                color = appColors.neonAmber,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )

            LogDetailTimestamps(
                incidentDate = log.incidentDate,
                updatedAt = log.updatedAt,
                version = log.version
            )

            // 心情与恐龙卡片
            LogDetailMoodCard(
                dinoResId = dinoResId,
                dinoMood = dinoMood,
                dinoName = dinoName,
                moodTip = moodTip,
                cardBg = appColors.cardBg,
                neonGreen = appColors.neonGreen,
                neonAmber = appColors.neonAmber,
                textSecondary = appColors.textSecondary
            )

            // 关联人物标签列表
            if (associatedPersons.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    associatedPersons.forEach { person ->
                        PersonTagChip(
                            person = person,
                            suffix = if (person.isTemporary) " (路人转正➔)" else "",
                            onClick = if (person.isTemporary) {
                                { promoteTargetPerson = person }
                            } else null
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.Gray.copy(alpha = 0.2f))

            // 正文与手账贴纸
            val stickersList = remember(log.content) { parseStickerList(log.content) }
            val displayContent = remember(log.content) { stripStickerTags(log.content) }
            val paragraphs = displayContent.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                paragraphs.forEach { paragraph ->
                    Text(
                        text = "\u3000\u3000$paragraph",
                        color = appColors.textPrimary,
                        fontSize = 15.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 22.sp
                    )
                }
            }

            StickerViewerCanvas(
                stickers = stickersList,
                stickersConfig = stickersConfig,
                serverBaseUrl = serverBaseUrl,
                cardBg = appColors.cardBg,
                neonBlue = appColors.neonBlue,
                canvasInstanceId = logCanvas?.canvasInstanceId,
                canvasAspectRatio = logCanvas?.canvasAspectRatio ?: "2:1",
                canvasImageUrl = canvasImageUrl
            )

            // 悄悄话
            if (!log.ownThoughts.isNullOrBlank()) {
                LogDetailOwnThoughtsBox(
                    ownThoughts = log.ownThoughts,
                    neonGreen = appColors.neonGreen,
                    textPrimary = appColors.textPrimary
                )
            }

            // 多媒体附件区
            LogDetailAttachmentsSection(
                imageAttachments = imageAttachments,
                videoAttachments = videoAttachments,
                audioAttachments = audioAttachments,
                isDownloadingMap = viewModel.isDownloadingMap,
                serverBaseUrl = serverBaseUrl,
                token = securePrefs.token,
                isDark = appColors.isDark,
                cardBg = appColors.cardBg,
                neonBlue = appColors.neonBlue,
                neonGreen = appColors.neonGreen,
                textPrimary = appColors.textPrimary,
                textSecondary = appColors.textSecondary,
                onEnsureImageDownloaded = { att, file -> viewModel.ensureImageDownloaded(context, att, file) },
                onPreviewImage = { viewModel.openImagePreview(it.uuid) },
                onPlayVideo = { att, file ->
                    activePlayVideoUrl = viewModel.resolveVideoPlayUrl(att, file)
                    activePlayVideoAttachment = att
                },
                onAudioPlaybackFinished = { att -> viewModel.cacheAudioAfterPlayback(att, StorageDirs.userMediaCacheDir(context)) }
            )

            // 写作伙伴只读建议卡/暖心回信（仅启用白名单或已有缓存时展示，原日记绝不被修改）
            if (aiRepository != null && aiNotificationCoordinator != null) {
                AiFeedbackSection(
                    logUuid = logUuid,
                    scrollState = detailScrollState,
                    aiRepository = aiRepository,
                    aiNotificationCoordinator = aiNotificationCoordinator,
                    isOnline = syncManager.isOnline(),
                    imageAttachments = imageAttachments,
                    onOpenPhotoPreview = { att -> viewModel.openImagePreview(att.uuid) }
                )
            }
        }
    }

    // 视频流媒体播放弹窗
    activePlayVideoAttachment?.let { att ->
        val playUrl = activePlayVideoUrl ?: return@let
        VideoPlayerDialog(
            videoUrl = playUrl,
            token = securePrefs.token,
            title = att.title,
            onDismiss = {
                activePlayVideoAttachment = null
                activePlayVideoUrl = null
                viewModel.cacheVideoInBackground(att, StorageDirs.userMediaCacheDir(context))
            }
        )
    }

    // 路人转正弹窗
    promoteTargetPerson?.let { person ->
        LogDetailPromotePersonDialog(
            person = person,
            allCategories = allCategories,
            onDismiss = { promoteTargetPerson = null },
            onConfirmPromote = { name, abbrev, relation, categoryUuid, colorTag ->
                viewModel.promoteTemporaryPerson(person, name, abbrev, relation, categoryUuid, colorTag) {
                    promoteTargetPerson = null
                    Toast.makeText(context, "人物已成功转正并归类！", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    // 图片全屏放大预览弹窗（挂载异步队列逗小恐龙浮层，切图/关图不取消后台任务）
    previewImageAttachment?.let { att ->
        val file = StorageDirs.resolveUserMediaFile(context, att.localFilePath, "${att.uuid}_image.png")
        val tasksByAtt by (aiRepository?.photoPlayStore?.tasksByAttachmentFlow?.collectAsStateWithLifecycle()
            ?: remember { mutableStateOf(emptyMap()) })
        val isPlayingThisImage = tasksByAtt[att.uuid]?.any { it.status in AiPhotoPlayStore.ACTIVE_STATUSES } == true
        ZoomableImagePreviewDialog(
            imageUri = Uri.fromFile(file),
            caption = att.title,
            keepScreenOn = isPlayingThisImage,
            onDismiss = { viewModel.closeImagePreview() },
            bottomOverlay = if (aiRepository != null) {
                {
                    PhotoCompanionPlayOverlay(
                        attachmentUuid = att.uuid,
                        caption = att.title,
                        aiRepository = aiRepository,
                        isOnline = syncManager.isOnline(),
                        state = viewModel.photoPlayState,
                        onStateChange = viewModel::updatePhotoPlayState,
                        onEnqueuePlay = { mode, forceRefresh, templateMode, templateId, companionName, canTriggerPlay ->
                            viewModel.enqueuePhotoPlay(
                                aiRepository = aiRepository,
                                aiNotificationCoordinator = aiNotificationCoordinator,
                                attachmentUuid = att.uuid,
                                mode = mode,
                                forceRefresh = forceRefresh,
                                isOnline = syncManager.isOnline(),
                                templateMode = templateMode,
                                templateId = templateId,
                                companionName = companionName,
                                canTriggerPlay = canTriggerPlay,
                                onToast = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
                            )
                        },
                        onCancelModeTask = { mode ->
                            viewModel.cancelPhotoPlayMode(aiRepository, att.uuid, mode) { msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onCancelAllPhotoTasks = {
                            viewModel.cancelAllPhotoPlayTasks(aiRepository, att.uuid) { msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onCancelLogTasks = { targetLogUuid ->
                            viewModel.cancelQueuedLogPhotoTasks(aiRepository, targetLogUuid) { msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            } else {
                null
            }
        )
    }

    // 删除确认弹窗
    if (showDeleteConfirmDialog) {
        LogDetailDeleteConfirmDialog(
            cardBg = appColors.cardBg,
            neonAmber = appColors.neonAmber,
            neonRed = appColors.neonRed,
            textSecondary = appColors.textSecondary,
            onDismiss = { showDeleteConfirmDialog = false },
            onConfirmDelete = {
                showDeleteConfirmDialog = false
                viewModel.deleteLog {
                    Toast.makeText(context, "日记已删除，将在下次同步时上报", Toast.LENGTH_SHORT).show()
                    onNavigateBack()
                }
            }
        )
    }
}
