package com.example.dinoroar.ui.diary

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.platform.LocalContext
import com.example.dinoroar.data.local.ActivityStateTracker
import com.example.dinoroar.data.local.AttachmentEntity
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.media.AudioRecorder
import com.example.dinoroar.network.ActiveEnergyBoostSummaryResponse
import com.example.dinoroar.ui.main.StickerInfo
import java.io.File

enum class AttachmentType { IMAGE, VIDEO, AUDIO }

data class TempAttachment(
    val uuid: String,
    val sourceUri: Uri,
    val type: AttachmentType,
    val file: File? = null,
    val status: String = "compressing", // "compressing" | "ready" | "failed"
    val md5: String? = null,
    val title: String? = null
)

fun sanitizeMultilineText(input: String): String {
    if (input.isEmpty()) return ""
    return input.replace(Regex("(\\r?\\n)+"), "\n").trimEnd('\r', '\n')
}

/**
 * 日记编辑页全量 UI 渲染状态聚合体，消除 60+ 散装参数跨层透传。
 */
@Stable
data class LogCreateUiState(
    val selectedMoodDinoId: Int,
    val dinos: List<Triple<Int, Int, String>>,
    val showMoodSelectScreen: Boolean,
    val selectedPersons: List<PersonEntity>,
    val selectedPersonUuids: Set<String>,
    val title: String,
    val content: String,
    val ownThoughts: String,
    val stickers: SnapshotStateList<StickerInfo>,
    val stickerCacheMap: Map<Int, String>,
    val serverBaseUrl: String,
    val canvasInstanceId: Int?,
    val canvasAspectRatio: String,
    val canvasImageUrl: String?,
    val selectedImageUris: SnapshotStateList<Uri>,
    val selectedVideoUris: SnapshotStateList<Uri>,
    val recordedFiles: SnapshotStateList<File>,
    val isRecording: Boolean,
    val tempAttachments: SnapshotStateList<TempAttachment>,
    val initialAttachments: List<AttachmentEntity>,
    val isCompressing: Boolean,
    val showExitConfirmDialog: Boolean,
    val previewImageUri: Uri?,
    val hideMainVoiceIsland: Boolean = false,
    val isEditMode: Boolean = false,
    val activeBoostSummary: ActiveEnergyBoostSummaryResponse? = null,
    val showRestoredDraftBanner: Boolean = false
)

/**
 * 日记编辑页 UI 事件回调聚合体。
 */
@Stable
data class LogCreateCallbacks(
    val onMoodClick: () -> Unit,
    val onMoodSelected: (Int) -> Unit,
    val onMoodSelectBack: () -> Unit,
    val onNavigateToPersonSelect: () -> Unit,
    val onTitleChange: (String) -> Unit,
    val onContentChange: (String) -> Unit,
    val onOwnThoughtsChange: (String) -> Unit,
    val onSelectCanvasClick: () -> Unit,
    val onSelectStickerClick: () -> Unit,
    val onPickImage: () -> Unit,
    val onCaptureImage: () -> Unit,
    val onPickVideo: () -> Unit,
    val onCaptureVideo: () -> Unit,
    val onPickAudio: () -> Unit,
    val onToggleRecording: () -> Unit,
    val onPreviewImage: (Uri) -> Unit,
    val onRemoveImage: (Uri) -> Unit,
    val onRemoveVideo: (Uri) -> Unit,
    val onRemoveAudio: (File) -> Unit,
    val onSaveToBase: () -> Unit,
    val onSaveToTreehole: () -> Unit,
    val onExitConfirmDismiss: () -> Unit,
    val onExitConfirmSaveToBase: () -> Unit,
    val onExitConfirmSaveToTreehole: () -> Unit,
    val onExitConfirmDiscard: () -> Unit,
    val onPreviewImageDismiss: () -> Unit,
    val onBackClick: () -> Unit,
    val onDismissRestoredDraftBanner: () -> Unit = {},
    val onDiscardRestoredDraft: () -> Unit = {}
)

/**
 * 日记编辑页全量 ActivityResultLauncher 与系统跳出防锁屏护卫集合。
 */
class LogCreateLaunchers(
    private val context: Context,
    val imagePickerLauncher: ManagedActivityResultLauncher<String, List<Uri>>,
    val cameraImageLauncher: ManagedActivityResultLauncher<Uri, Boolean>,
    val videoPickerLauncher: ManagedActivityResultLauncher<String, List<Uri>>,
    val audioPickerLauncher: ManagedActivityResultLauncher<Intent, ActivityResult>,
    val cameraVideoLauncher: ManagedActivityResultLauncher<Uri, Boolean>,
    val preRequestAudioPermLauncher: ManagedActivityResultLauncher<String, Boolean>,
    val audioPermissionLauncher: ManagedActivityResultLauncher<String, Boolean>,
    val stickerPickerLauncher: ManagedActivityResultLauncher<Intent, ActivityResult>,
    val canvasPickerLauncher: ManagedActivityResultLauncher<Intent, ActivityResult>
) {
    /**
     * 受 [ActivityStateTracker] 保护的系统外部跳出统一封装，确保启动相册/相机/文档选择时不误触发恐龙锁屏。
     */
    fun launchSystemJump(isCamera: Boolean, launchBlock: () -> Unit) {
        if (isCamera) ActivityStateTracker.isCameraActive = true
        ActivityStateTracker.onSystemExternalJumpStarted()
        try {
            launchBlock()
        } catch (t: Throwable) {
            if (isCamera) ActivityStateTracker.isCameraActive = false
            ActivityStateTracker.onSystemExternalJumpFinished()
            Toast.makeText(context, "无法打开系统应用: ${t.localizedMessage ?: "未知错误"}", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun rememberLogCreateLaunchers(
    viewModel: LogCreateViewModel,
    audioRecorder: AudioRecorder,
    getPendingPhotoUri: () -> Uri?,
    getPendingVideoUri: () -> Uri?,
    onRecordingStarted: () -> Unit
): LogCreateLaunchers {
    val context = LocalContext.current

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        ActivityStateTracker.onSystemExternalJumpFinished()
        uris.forEach { viewModel.processAndAddImage(context, it) }
    }

    val cameraImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        ActivityStateTracker.isCameraActive = false
        ActivityStateTracker.onSystemExternalJumpFinished()
        if (success) {
            getPendingPhotoUri()?.let { viewModel.processAndAddImage(context, it) }
        }
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        ActivityStateTracker.onSystemExternalJumpFinished()
        uris.forEach { viewModel.processAndAddVideo(context, it) }
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        ActivityStateTracker.onSystemExternalJumpFinished()
        if (result.resultCode == Activity.RESULT_OK) {
            val intentData = result.data
            val uris = mutableListOf<Uri>()
            if (intentData != null) {
                val clipData = intentData.clipData
                if (clipData != null) {
                    for (i in 0 until clipData.itemCount) {
                        uris.add(clipData.getItemAt(i).uri)
                    }
                } else {
                    intentData.data?.let { uris.add(it) }
                }
            }
            uris.forEach { viewModel.importAudio(context, it) }
        }
    }

    val cameraVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        ActivityStateTracker.isCameraActive = false
        ActivityStateTracker.onSystemExternalJumpFinished()
        if (success) {
            getPendingVideoUri()?.let { viewModel.processAndAddVideo(context, it) }
        }
    }

    val preRequestAudioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            val voiceFile = audioRecorder.startRecording()
            if (voiceFile != null) {
                onRecordingStarted()
            }
        } else {
            Toast.makeText(context, "需要麦克风录音权限！", Toast.LENGTH_SHORT).show()
        }
    }

    val stickerPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val selectedIds = result.data?.getStringArrayListExtra("selected_sticker_ids") ?: emptyList()
            applyStickerPickerResult(selectedIds, viewModel.stickers) {
                Toast.makeText(context, "手账贴纸最多只能添加 ${STICKER_MAX_COUNT} 张哦！", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val canvasPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val returnedInstanceId = result.data?.getIntExtra("selected_canvas_instance_id", -1) ?: -1
            val returnedRatio = result.data?.getStringExtra("selected_canvas_aspect_ratio") ?: "2:1"
            val returnedImageUrl = result.data?.getStringExtra("selected_canvas_image_url")
            val validId = if (returnedInstanceId <= 0) null else returnedInstanceId
            viewModel.updateCanvas(
                instanceId = validId,
                ratio = returnedRatio,
                imageUrl = if (validId == null) null else returnedImageUrl
            )
        }
    }

    return remember(context, viewModel) {
        LogCreateLaunchers(
            context = context,
            imagePickerLauncher = imagePickerLauncher,
            cameraImageLauncher = cameraImageLauncher,
            videoPickerLauncher = videoPickerLauncher,
            audioPickerLauncher = audioPickerLauncher,
            cameraVideoLauncher = cameraVideoLauncher,
            preRequestAudioPermLauncher = preRequestAudioPermLauncher,
            audioPermissionLauncher = audioPermissionLauncher,
            stickerPickerLauncher = stickerPickerLauncher,
            canvasPickerLauncher = canvasPickerLauncher
        )
    }
}

