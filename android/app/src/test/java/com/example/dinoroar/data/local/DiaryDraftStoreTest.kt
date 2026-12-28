package com.example.dinoroar.data.local

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 新建日记 L3 自动防丢草稿仓储单元测试：
 * 校验完整往返（含贴纸、画布、附件路径）、空内容自动清除、7 天过期丢弃、损坏 JSON 容错与 L3 隔离性。
 */
class DiaryDraftStoreTest {

    @Test
    fun `save and load draft round trip preserves text stickers canvas and attachments`() {
        val devicePrefs = InMemorySharedPrefs()
        val sessionPrefs = InMemorySharedPrefs()
        val securePrefs = SecurePrefs.createForTest(devicePrefs, sessionPrefs)
        securePrefs.serverUrl = "http://192.168.7.186:8081"
        securePrefs.username = "lirunyao"

        val store = DiaryDraftStore(securePrefs)
        val now = 1_700_000_000_000L
        val original = DiaryDraftSnapshot(
            selectedMoodDinoId = 3,
            title = "整理书桌",
            content = "今天我把书桌重新收拾了一遍。",
            ownThoughts = "以后要保持整洁！",
            selectedPersonUuids = listOf("p-1", "p-2"),
            stickers = listOf(
                DiaryDraftStickerSnapshot(
                    dinoId = "1001",
                    x = 12.5f,
                    y = 34.0f,
                    scale = 1.25f,
                    rotation = 15.0f,
                    flipH = true,
                    flipV = false
                )
            ),
            canvasInstanceId = 3001,
            canvasAspectRatio = "16:9",
            canvasImageUrl = "/static/uploads/canvases/bg.webp",
            attachments = listOf(
                DiaryDraftAttachmentSnapshot(
                    uuid = "att-1",
                    type = "IMAGE",
                    filePath = "/tmp/cap_1.jpg",
                    md5 = "abc123",
                    title = "书桌照片"
                )
            ),
            savedAtEpochMs = now
        )

        store.saveNewDraft(original)
        val loaded = store.loadNewDraft(nowMs = now + 10_000L)
        assertNotNull(loaded)
        assertEquals(original, loaded)
        // L1 设备区绝不含草稿键
        assertFalse(devicePrefs.all.keys.any { it.contains(DiaryDraftStore.KEY_NEW_DIARY_DRAFT) })
        assertTrue(sessionPrefs.all.keys.any { it.contains(DiaryDraftStore.KEY_NEW_DIARY_DRAFT) })
    }

    @Test
    fun `empty draft clears storage and expired or corrupted draft returns null`() {
        val devicePrefs = InMemorySharedPrefs()
        val sessionPrefs = InMemorySharedPrefs()
        val securePrefs = SecurePrefs.createForTest(devicePrefs, sessionPrefs)
        securePrefs.username = "lirunyao"
        val store = DiaryDraftStore(securePrefs)

        val now = 1_700_000_000_000L
        store.saveNewDraft(DiaryDraftSnapshot(title = "草稿", savedAtEpochMs = now))
        assertNotNull(store.loadNewDraft(nowMs = now + 1000L))

        // 保存空白内容应自动清理
        store.saveNewDraft(DiaryDraftSnapshot(savedAtEpochMs = now))
        assertNull(store.loadNewDraft(nowMs = now + 1000L))

        // 超过 7 天过期自动丢弃
        store.saveNewDraft(DiaryDraftSnapshot(content = "旧草稿", savedAtEpochMs = now))
        assertNull(store.loadNewDraft(nowMs = now + DiaryDraftStore.DRAFT_MAX_AGE_MS + 1L))

        // 损坏 JSON 容错返回 null
        securePrefs.writeUserSessionString(DiaryDraftStore.KEY_NEW_DIARY_DRAFT, "{broken-json")
        assertNull(store.loadNewDraft(nowMs = now))
    }

    @Test
    fun `clearSessionPrefs wipes draft while keeping l1 serverUrl and isolates users`() {
        val devicePrefs = InMemorySharedPrefs()
        val sessionPrefs = InMemorySharedPrefs()
        val securePrefs = SecurePrefs.createForTest(devicePrefs, sessionPrefs)
        securePrefs.serverUrl = "http://192.168.7.186:8081"
        securePrefs.username = "kid_a"

        val store = DiaryDraftStore(securePrefs)
        val now = 1_700_000_000_000L
        store.saveNewDraft(DiaryDraftSnapshot(title = "A的秘密", savedAtEpochMs = now))
        assertEquals("A的秘密", store.loadNewDraft(nowMs = now)?.title)

        // 换号互不串读
        securePrefs.username = "kid_b"
        assertNull(store.loadNewDraft(nowMs = now))

        // 切回清理会话后 L3 草稿清空、L1 地址保留
        securePrefs.username = "kid_a"
        assertEquals("A的秘密", store.loadNewDraft(nowMs = now)?.title)
        securePrefs.clearSessionPrefs()
        securePrefs.username = "kid_a"
        assertNull(store.loadNewDraft(nowMs = now))
        assertEquals("http://192.168.7.186:8081", securePrefs.serverUrl)
    }

    private class InMemorySharedPrefs : SharedPreferences {
        private val map = linkedMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = synchronized(map) { LinkedHashMap(map) }
        override fun getString(key: String?, defValue: String?): String? =
            synchronized(map) { (key?.let { map[it] } as? String) ?: defValue }
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            synchronized(map) { (key?.let { map[it] } as? Set<String>)?.toMutableSet() ?: defValues }
        override fun getInt(key: String?, defValue: Int): Int =
            synchronized(map) { (key?.let { map[it] } as? Int) ?: defValue }
        override fun getLong(key: String?, defValue: Long): Long =
            synchronized(map) { (key?.let { map[it] } as? Long) ?: defValue }
        override fun getFloat(key: String?, defValue: Float): Float =
            synchronized(map) { (key?.let { map[it] } as? Float) ?: defValue }
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            synchronized(map) { (key?.let { map[it] } as? Boolean) ?: defValue }
        override fun contains(key: String?): Boolean = synchronized(map) { key != null && map.containsKey(key) }
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private var clearAll = false
            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                if (key != null) pending[key] = values?.toSet()
            }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                synchronized(map) {
                    if (clearAll) map.clear()
                    pending.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v }
                }
            }
        }
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }
}

