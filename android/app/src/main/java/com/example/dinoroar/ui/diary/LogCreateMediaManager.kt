package com.example.dinoroar.ui.diary

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.mutableStateListOf
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.AttachmentEntity
import com.example.dinoroar.data.local.DiaryDraftAttachmentSnapshot
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.media.MediaCompressor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * 日记编辑页多媒体附件管理器：
 * 集中管理图片（上限 9）、视频（上限 3）、音频（上限 5）的导入、异步压缩、MD5 计算与移除。
 */
class LogCreateMediaManager(
    private val repository: DataRepository,
    private val mediaCompressor: MediaCompressor,
    private val securePrefs: SecurePrefs,
    private val scope: CoroutineScope
) {
    val selectedImageUris = mutableStateListOf<Uri>()
    val selectedVideoUris = mutableStateListOf<Uri>()
    val recordedFiles = mutableStateListOf<File>()
    val initialAttachments = mutableStateListOf<AttachmentEntity>()
    val tempAttachments = mutableStateListOf<TempAttachment>()

    fun hasCompressing(): Boolean = tempAttachments.any { it.status == "compressing" }

    fun hasAnyMedia(): Boolean =
        selectedImageUris.isNotEmpty() || selectedVideoUris.isNotEmpty() || recordedFiles.isNotEmpty()

    /**
     * 编辑既有日记时回填本地或缓存中的多媒体附件记录。
     */
    fun loadExistingAttachments(initialAtts: List<AttachmentEntity>, cacheDir: File) {
        initialAttachments.clear()
        tempAttachments.clear()
        initialAttachments.addAll(initialAtts)

        initialAtts.forEach { att ->
            val ext = att.mimeType.substringAfter("/")
            val file = StorageDirs.resolveUserMediaFile(
                baseOrScopedCacheDir = cacheDir,
                localFilePath = att.localFilePath,
                fileName = "${att.uuid}.$ext"
            )

            if (att.localFilePath == null) {
                scope.launch(Dispatchers.IO) {
                    repository.insertAttachment(att.copy(localFilePath = file.absolutePath))
                }
            }

            val type = when {
                att.mimeType.startsWith("image/") -> AttachmentType.IMAGE
                att.mimeType.startsWith("video/") -> AttachmentType.VIDEO
                else -> AttachmentType.AUDIO
            }
            tempAttachments.add(
                TempAttachment(
                    uuid = att.uuid,
                    sourceUri = Uri.fromFile(file),
                    type = type,
                    file = file,
                    status = "ready",
                    md5 = att.md5,
                    title = att.title
                )
            )

            when (type) {
                AttachmentType.IMAGE -> selectedImageUris.add(Uri.fromFile(file))
                AttachmentType.VIDEO -> selectedVideoUris.add(Uri.fromFile(file))
                AttachmentType.AUDIO -> recordedFiles.add(file)
            }
        }
    }

    /** 异步导入并压缩图片 */
    fun processAndAddImage(context: Context, uri: Uri) {
        if (selectedImageUris.size >= 9) {
            Toast.makeText(context, "图片最多只能上传 9 张哦！", Toast.LENGTH_SHORT).show()
            return
        }
        selectedImageUris.add(uri)
        val attUuid = UUID.randomUUID().toString()
        tempAttachments.add(
            TempAttachment(uuid = attUuid, sourceUri = uri, type = AttachmentType.IMAGE, status = "compressing")
        )
        scope.launch(Dispatchers.IO) {
            val compressed = mediaCompressor.compressImage(uri)
            updateCompressedAttachment(attUuid, compressed)
        }
    }

    /** 异步导入并压缩视频 */
    fun processAndAddVideo(context: Context, uri: Uri) {
        if (selectedVideoUris.size >= 3) {
            Toast.makeText(context, "视频最多只能上传 3 个哦！", Toast.LENGTH_SHORT).show()
            return
        }
        selectedVideoUris.add(uri)
        val attUuid = UUID.randomUUID().toString()
        tempAttachments.add(
            TempAttachment(uuid = attUuid, sourceUri = uri, type = AttachmentType.VIDEO, status = "compressing")
        )
        scope.launch(Dispatchers.IO) {
            val compressed = mediaCompressor.compressVideo(uri, securePrefs.globalVideoQuality)
            updateCompressedAttachment(attUuid, compressed)
        }
    }

    /** 异步导入录音 */
    fun processAndAddAudio(context: Context, file: File) {
        if (recordedFiles.size >= 5) {
            Toast.makeText(context, "语音留言最多导入 5 段哦！", Toast.LENGTH_SHORT).show()
            return
        }
        recordedFiles.add(file)
        val attUuid = UUID.randomUUID().toString()
        tempAttachments.add(
            TempAttachment(uuid = attUuid, sourceUri = Uri.fromFile(file), type = AttachmentType.AUDIO, status = "compressing")
        )
        scope.launch(Dispatchers.IO) {
            updateCompressedAttachment(attUuid, file)
        }
    }

    /** 异步拷贝并导入外链音频文件 */
    fun importAudio(context: Context, uri: Uri) {
        if (recordedFiles.size >= 5) {
            Toast.makeText(context, "语音留言最多导入 5 段哦！", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                val tempFile = File(StorageDirs.userMediaCacheDir(context), "imported_${UUID.randomUUID()}.m4a")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                withContext(Dispatchers.Main) {
                    processAndAddAudio(context, tempFile)
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "导入音频失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun removeImage(uri: Uri) {
        selectedImageUris.remove(uri)
        tempAttachments.removeAll { it.sourceUri == uri || (uri.scheme == "file" && it.file?.absolutePath == uri.path) }
    }

    fun removeVideo(uri: Uri) {
        selectedVideoUris.remove(uri)
        tempAttachments.removeAll { it.sourceUri == uri || (uri.scheme == "file" && it.file?.absolutePath == uri.path) }
    }

    fun removeAudio(file: File) {
        recordedFiles.remove(file)
        val fileUri = Uri.fromFile(file)
        tempAttachments.removeAll { it.sourceUri == fileUri || it.file?.absolutePath == file.absolutePath }
    }

    /**
     * 从 L3 新建日记自动草稿恢复本地仍存在的已就绪多媒体附件。
     */
    fun restoreDraftAttachments(snapshots: List<DiaryDraftAttachmentSnapshot>) {
        clear()
        snapshots.forEach { snap ->
            val file = File(snap.filePath)
            if (!file.exists() || file.length() <= 0L) return@forEach
            val type = when (snap.type) {
                AttachmentType.IMAGE.name -> AttachmentType.IMAGE
                AttachmentType.VIDEO.name -> AttachmentType.VIDEO
                AttachmentType.AUDIO.name -> AttachmentType.AUDIO
                else -> return@forEach
            }
            val uri = Uri.fromFile(file)
            tempAttachments.add(
                TempAttachment(
                    uuid = snap.uuid,
                    sourceUri = uri,
                    type = type,
                    file = file,
                    status = "ready",
                    md5 = snap.md5,
                    title = snap.title
                )
            )
            when (type) {
                AttachmentType.IMAGE -> selectedImageUris.add(uri)
                AttachmentType.VIDEO -> selectedVideoUris.add(uri)
                AttachmentType.AUDIO -> recordedFiles.add(file)
            }
        }
    }

    fun clear() {
        selectedImageUris.clear()
        selectedVideoUris.clear()
        recordedFiles.clear()
        initialAttachments.clear()
        tempAttachments.clear()
    }

    private suspend fun updateCompressedAttachment(attUuid: String, targetFile: File?) {
        val md5Val = targetFile?.let { mediaCompressor.calculateMd5(it) }
        withContext(Dispatchers.Main) {
            val index = tempAttachments.indexOfFirst { it.uuid == attUuid }
            if (index == -1) return@withContext
            tempAttachments[index] = if (targetFile != null) {
                tempAttachments[index].copy(
                    file = targetFile,
                    status = "ready",
                    md5 = md5Val
                )
            } else {
                tempAttachments[index].copy(status = "failed")
            }
        }
    }
}

