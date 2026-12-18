package com.example.dinoroar.data.local

import android.content.SharedPreferences
import com.example.dinoroar.network.ActiveEnergyBoostItemDto
import com.example.dinoroar.network.ActiveEnergyBoostSummaryResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/**
 * 蛋能量加倍活动 L3 缓存与客户端倍率估算单元测试，校验贴纸占位符剥离、向上取整及会话隔离重置。
 */
class EnergyBoostCacheStoreTest {

    @Test
    fun `stripStickerPlaceholders ignores sticker markup when counting length`() {
        val raw = "  今天好开心[sticker:1001:12.0,34.0,1.20,0.0,0,0][sticker:1002:50.0,50.0,1.00,0.0,0,0]呀  "
        assertEquals("今天好开心呀", EnergyBoostCacheStore.stripStickerPlaceholders(raw))
        assertEquals(6, EnergyBoostCacheStore.effectiveCharCount(raw))
    }

    @Test
    fun `ceilMultiply matches decimal rounding ceiling and selects highest multiplier`() {
        assertEquals(15, EnergyBoostCacheStore.ceilMultiply(10, 1.5))
        assertEquals(13, EnergyBoostCacheStore.ceilMultiply(10, 1.3))
        assertEquals(13, EnergyBoostCacheStore.ceilMultiply(10, 1.25))
        assertEquals(45, EnergyBoostCacheStore.ceilMultiply(30, 1.5))

        val now = LocalDateTime.of(2026, 12, 16, 12, 0)
        val c1 = ActiveEnergyBoostItemDto(
            id = 9001,
            name = "1.5倍日常",
            multiplier = 1.5,
            reward_scope = "DIARY_ALL",
            start_time = "2026-12-16T00:00:00",
            end_time = "2026-12-16T23:59:59"
        )
        val c2 = ActiveEnergyBoostItemDto(
            id = 9002,
            name = "3倍加赠",
            multiplier = 3.0,
            reward_scope = "DIARY_ALL",
            start_time = "2026-12-16T00:00:00",
            end_time = "2026-12-16T23:59:59",
            min_content_length = 10
        )
        val summary = ActiveEnergyBoostSummaryResponse(
            has_active = true,
            primary_campaign = c2,
            active_campaigns = listOf(c1, c2)
        )

        // 仅 5 字时，9002 字数未达标 -> 命中 9001 (1.5x)
        val estShort = EnergyBoostCacheStore.estimateDiaryReward("只有五个字", hasMedia = false, summary = summary, now = now)
        assertEquals(15, estShort.finalAmount)
        assertEquals(5, estShort.bonusAmount)
        assertEquals(9001, estShort.appliedCampaign?.id)

        // 写够 10 字（贴纸不计入）-> 自动命中最高的 9002 (3x)
        val estLong = EnergyBoostCacheStore.estimateDiaryReward(
            "今天和爸爸妈妈一起去公园逛了整整十个字[sticker:1001:10,20,1.0,0,0,0]",
            hasMedia = true,
            summary = summary,
            now = now
        )
        assertEquals(90, estLong.finalAmount)
        assertEquals(60, estLong.bonusAmount)
        assertEquals(9002, estLong.appliedCampaign?.id)
    }

    @Test
    fun `l3 boost cache resets on clearSessionPrefs while l1 serverUrl remains`() {
        val devicePrefs = InMemorySharedPrefs()
        val sessionPrefs = InMemorySharedPrefs()
        val securePrefs = SecurePrefs.createForTest(devicePrefs, sessionPrefs)
        securePrefs.serverUrl = "http://192.168.7.186:8081"
        securePrefs.username = "child_a"

        val store = EnergyBoostCacheStore(securePrefs)
        val c1 = ActiveEnergyBoostItemDto(
            id = 9001,
            name = "周末双倍",
            multiplier = 2.0,
            reward_scope = "DIARY_ALL",
            start_time = "2026-12-16T00:00:00",
            end_time = "2026-12-17T23:59:59"
        )
        store.saveSummary(
            ActiveEnergyBoostSummaryResponse(
                has_active = true,
                primary_campaign = c1,
                active_campaigns = listOf(c1)
            )
        )
        assertEquals(9001, store.readCachedSummary()?.primary_campaign?.id)

        securePrefs.clearSessionPrefs()
        assertNull(store.readCachedSummary())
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

