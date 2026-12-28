package com.example.dinoroar.data.local

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 新建日记自动草稿中的单张贴纸快照。
 */
@Serializable
data class DiaryDraftStickerSnapshot(
    val dinoId: String,
    val x: Float,
    val y: Float,
    val scale: Float,
    val rotation: Float,
    val flipH: Boolean = false,
    val flipV: Boolean = false
)

/**
 * 新建日记自动草稿中的已就绪多媒体附件快照。
 */
@Serializable
data class DiaryDraftAttachmentSnapshot(
    val uuid: String,
    val type: String,
    val filePath: String,
    val md5: String? = null,
    val title: String? = null
)

/**
 * 新建日记自动防丢草稿快照（仅落 L3 会话明文区，按账号隔离）。
 */
@Serializable
data class DiaryDraftSnapshot(
    val selectedMoodDinoId: Int = 1,
    val title: String = "",
    val content: String = "",
    val ownThoughts: String = "",
    val selectedPersonUuids: List<String> = emptyList(),
    val stickers: List<DiaryDraftStickerSnapshot> = emptyList(),
    val canvasInstanceId: Int? = null,
    val canvasAspectRatio: String = "2:1",
    val canvasImageUrl: String? = null,
    val attachments: List<DiaryDraftAttachmentSnapshot> = emptyList(),
    val savedAtEpochMs: Long = 0L
)

/**
 * 判断草稿是否包含值得自动保护与恢复的有效内容。
 */
fun DiaryDraftSnapshot.hasMeaningfulContent(): Boolean =
    title.isNotBlank() ||
        content.isNotBlank() ||
        ownThoughts.isNotBlank() ||
        selectedMoodDinoId != 1 ||
        selectedPersonUuids.isNotEmpty() ||
        stickers.isNotEmpty() ||
        (canvasInstanceId != null && canvasInstanceId > 0) ||
        attachments.isNotEmpty()

/**
 * 新建日记 L3 自动草稿持久化仓储：
 * 严格隔离在 [SecurePrefs] 的会话明文区（退登/换号/切服随 `clearSessionPrefs()` 全清），
 * 防止拍照切出、系统低内存杀进程或意外重启导致未提交日记丢失。
 */
class DiaryDraftStore(
    private val securePrefs: SecurePrefs
) {
    companion object {
        const val KEY_NEW_DIARY_DRAFT = "diary_auto_draft_new"
        const val DRAFT_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000L

        private val jsonCodec = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    fun saveNewDraft(draft: DiaryDraftSnapshot) {
        if (!draft.hasMeaningfulContent()) {
            clearNewDraft()
            return
        }
        val toSave = if (draft.savedAtEpochMs > 0L) {
            draft
        } else {
            draft.copy(savedAtEpochMs = System.currentTimeMillis())
        }
        runCatching {
            securePrefs.writeUserSessionString(KEY_NEW_DIARY_DRAFT, jsonCodec.encodeToString(toSave))
        }
    }

    fun loadNewDraft(nowMs: Long = System.currentTimeMillis()): DiaryDraftSnapshot? {
        val raw = securePrefs.readUserSessionString(KEY_NEW_DIARY_DRAFT)
        if (raw.isBlank()) return null
        val parsed = runCatching {
            jsonCodec.decodeFromString<DiaryDraftSnapshot>(raw)
        }.getOrNull() ?: return null
        if (!parsed.hasMeaningfulContent()) {
            clearNewDraft()
            return null
        }
        if (parsed.savedAtEpochMs > 0L && nowMs - parsed.savedAtEpochMs > DRAFT_MAX_AGE_MS) {
            clearNewDraft()
            return null
        }
        return parsed
    }

    fun clearNewDraft() {
        securePrefs.writeUserSessionString(KEY_NEW_DIARY_DRAFT, "")
    }
}

