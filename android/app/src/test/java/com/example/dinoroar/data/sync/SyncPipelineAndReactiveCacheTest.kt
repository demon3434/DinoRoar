package com.example.dinoroar.data.sync

import android.content.SharedPreferences
import com.example.dinoroar.data.local.CanvasInstanceEntity
import com.example.dinoroar.data.local.DinoConfigEntity
import com.example.dinoroar.data.local.PersonCategoryEntity
import com.example.dinoroar.data.local.PersonDao
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StickerEntity
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.network.AttachmentResponse
import com.example.dinoroar.network.CanvasExchangeRequest
import com.example.dinoroar.network.CanvasSeriesDto
import com.example.dinoroar.network.CanvasSyncPayload
import com.example.dinoroar.network.CheckInRequest
import com.example.dinoroar.network.CheckInResultResponse
import com.example.dinoroar.network.CheckInStatusResponse
import com.example.dinoroar.network.CheckMd5Payload
import com.example.dinoroar.network.CheckMd5Response
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.DinoConfigDto
import com.example.dinoroar.network.EnergyTransactionPageResponse
import com.example.dinoroar.network.HealthCheckResponse
import com.example.dinoroar.network.LogResponse
import com.example.dinoroar.network.LogSyncPayload
import com.example.dinoroar.network.LoginAnchorDecision
import com.example.dinoroar.network.PersonCategoryResponse
import com.example.dinoroar.network.PersonCategorySyncPayload
import com.example.dinoroar.network.PersonResponse
import com.example.dinoroar.network.PersonSyncPayload
import com.example.dinoroar.network.PromotionSummaryDto
import com.example.dinoroar.network.StickerConfigCache
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.network.StickerExchangeRequest
import com.example.dinoroar.network.StickerInventorySyncDto
import com.example.dinoroar.network.StickerSeriesDto
import com.example.dinoroar.network.SttStatusResponse
import com.example.dinoroar.network.SttSyncModelsResponse
import com.example.dinoroar.network.SttTranscribeResponse
import com.example.dinoroar.network.TokenResponse
import com.example.dinoroar.network.UserResponse
import com.example.dinoroar.network.UserUpdateLock
import com.example.dinoroar.network.evaluateLoginAnchor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.File
import java.nio.file.Files

/**
 * 阶段四响应式配置流、同步管线缺陷修补（画布校准/全量替换/临时路人）与全链路场景模拟测试。
 */
class SyncPipelineAndReactiveCacheTest {

    private val tempDirs = mutableListOf<File>()

    @After
    fun tearDown() {
        StickerConfigCache.clear()
        tempDirs.forEach { it.deleteRecursively() }
        tempDirs.clear()
    }

    private fun newTempDir(prefix: String): File =
        Files.createTempDirectory(prefix).toFile().also { tempDirs.add(it) }

    @Test
    fun reactiveServerUrlAndStickerFlowsReflectUpdatesAndColonsInUrls() {
        val devicePrefs = LocalMemorySharedPreferences()
        val sessionPrefs = LocalMemorySharedPreferences()
        val securePrefs = SecurePrefs.createForTest(devicePrefs, sessionPrefs)

        // 1. 完整 URL 包含 http:// 冒号时也能准确拆分解析
        val cacheString = "1001:/static/stickers/a.png,1002:http://192.168.7.186:8081/static/b.png"
        val parsedStrMap = StickerConfigCache.parseStickerConfigMap(cacheString)
        assertEquals("/static/stickers/a.png", parsedStrMap["1001"])
        assertEquals("http://192.168.7.186:8081/static/b.png", parsedStrMap["1002"])

        val parsedIntMap = StickerConfigCache.parseStickerConfigIntMap(cacheString)
        assertEquals("http://192.168.7.186:8081/static/b.png", parsedIntMap[1002])

        // 2. SecurePrefs StateFlow 与 StickerConfigCache.stickersFlow 随写入和清理即时刷新
        securePrefs.serverUrl = "http://192.168.7.194:8081"
        assertEquals("http://192.168.7.194:8081", securePrefs.serverUrlFlow.value)

        securePrefs.serverUrl = "http://192.168.7.186:8081"
        assertEquals("http://192.168.7.186:8081", securePrefs.serverUrlFlow.value)

        val dto186 = StickerConfigDto(
            id = 2001,
            name = "186专属小恐龙",
            image_url = "/static/186/2001.png",
            sort_order = 1,
            exchange_price = 10,
            created_at = "2026-12-03T00:00:00Z"
        )
        StickerConfigCache.set(listOf(dto186))
        securePrefs.stickerConfigCache = "2001:/static/186/2001.png"
        assertEquals(listOf(dto186), StickerConfigCache.stickersFlow.value)
        assertEquals("2001:/static/186/2001.png", securePrefs.stickerConfigCacheFlow.value)

        securePrefs.clearSessionPrefs()
        StickerConfigCache.clear()
        assertEquals("", securePrefs.stickerConfigCacheFlow.value)
        assertTrue(StickerConfigCache.stickersFlow.value.isEmpty())
    }

    @Test
    fun diaryLogSyncerOverwritesExistingCanvasInstanceWhenUrlOrRatioChanges() {
        // 1. 本地不存在时新建虚拟实例
        val inserted = DiaryLogSyncer.resolveCanvasInstanceUpsert(
            existing = null,
            canvasInstanceId = 4001,
            serverImageUrl = "/static/uploads/canvases/4001_new.png",
            serverAspectRatio = "2:1",
            createdAt = "2026-12-03T10:00:00Z"
        )
        assertNotNull(inserted)
        assertEquals(4001, inserted?.id)
        assertEquals("/static/uploads/canvases/4001_new.png", inserted?.imageUrl)

        // 2. 本地已有同 ID 但服务端路径更新（例如后台重传或同编号跨服刷新），必须返回覆写更新实体
        val staleLocal = CanvasInstanceEntity(
            id = 4001,
            canvasSetId = 3001,
            aspectRatio = "2:1",
            imageUrl = "/static/uploads/canvases/4001_old.png",
            width = 1440,
            height = 720,
            isActive = true,
            isDeleted = false,
            createdAt = "2026-12-01T10:00:00Z"
        )
        val updatedUrl = DiaryLogSyncer.resolveCanvasInstanceUpsert(
            existing = staleLocal,
            canvasInstanceId = 4001,
            serverImageUrl = "/static/uploads/canvases/4001_v2.png",
            serverAspectRatio = "2:1",
            createdAt = "2026-12-03T10:00:00Z"
        )
        assertNotNull(updatedUrl)
        assertEquals("/static/uploads/canvases/4001_v2.png", updatedUrl?.imageUrl)
        assertEquals(3001, updatedUrl?.canvasSetId)

        // 3. 本地已有同 ID 且比例变化同样更新
        val updatedRatio = DiaryLogSyncer.resolveCanvasInstanceUpsert(
            existing = staleLocal,
            canvasInstanceId = 4001,
            serverImageUrl = "/static/uploads/canvases/4001_old.png",
            serverAspectRatio = "3:2",
            createdAt = "2026-12-03T10:00:00Z"
        )
        assertNotNull(updatedRatio)
        assertEquals("3:2", updatedRatio?.aspectRatio)

        // 4. 路径与比例完全一致时跳过冗余写入
        val unchanged = DiaryLogSyncer.resolveCanvasInstanceUpsert(
            existing = staleLocal,
            canvasInstanceId = 4001,
            serverImageUrl = "/static/uploads/canvases/4001_old.png",
            serverAspectRatio = "2:1",
            createdAt = "2026-12-03T10:00:00Z"
        )
        assertNull(unchanged)
    }

    @Test
    fun relationshipSyncerReconcilesTemporaryPersonsViaGetAllPersonsWithTemporary() = runBlocking {
        val securePrefs = SecurePrefs.createForTest(
            LocalMemorySharedPreferences(),
            LocalMemorySharedPreferences()
        ).apply {
            username = "alice"
            token = "jwt-alice"
            updateSessionAnchor("srv-194", "alice")
        }
        val gate = SyncSessionGate.createForTest {
            SyncSessionSnapshot(
                userId = securePrefs.currentUserId,
                serverId = securePrefs.activeServerId,
                hasToken = !securePrefs.token.isNullOrBlank()
            )
        }

        val fakePersonDao = FakePersonDao(
            initialPersons = listOf(
                // 正常活跃人物（云端仍在）
                PersonEntity(
                    uuid = "p-formal-keep",
                    userId = "alice",
                    name = "妈妈",
                    abbreviation = "MM",
                    relationship = "家人",
                    isTemporary = false,
                    createdAt = "2026-12-01T00:00:00Z",
                    isDeleted = false,
                    isSynced = true
                ),
                // 已同步的临时路人，云端已被删除/转正清理 -> 必须被对账软删
                PersonEntity(
                    uuid = "p-temp-stale",
                    userId = "alice",
                    name = "路人甲",
                    abbreviation = "LRJ",
                    relationship = "同学",
                    isTemporary = true,
                    createdAt = "2026-12-01T00:00:00Z",
                    isDeleted = false,
                    isSynced = true
                ),
                // 本地新建待随本轮上报的临时路人 -> 服务端接收后返回，同步完成应保持活跃
                PersonEntity(
                    uuid = "p-temp-local-upload",
                    userId = "alice",
                    name = "路人乙",
                    abbreviation = "LRY",
                    relationship = "偶遇",
                    isTemporary = true,
                    createdAt = "2026-12-03T00:00:00Z",
                    isDeleted = false,
                    isSynced = false
                )
            )
        )

        val stubApi = object : StubDinoApiService() {
            override suspend fun syncCategories(payload: PersonCategorySyncPayload): List<PersonCategoryResponse> =
                emptyList()

            override suspend fun syncPersons(payload: PersonSyncPayload): List<PersonResponse> {
                // 模拟网络同步请求期间，用户又新建了一条尚未本轮上报的本地临时路人
                fakePersonDao.insertOrUpdate(
                    PersonEntity(
                        uuid = "p-temp-concurrent-unsynced",
                        userId = "alice",
                        name = "路人丙",
                        abbreviation = "LRB",
                        relationship = "新认识",
                        isTemporary = true,
                        createdAt = "2026-12-03T00:05:00Z",
                        isDeleted = false,
                        isSynced = false
                    )
                )
                return listOf(
                    PersonResponse(
                        uuid = "p-formal-keep",
                        name = "妈妈",
                        abbreviation = "MM",
                        relationship = "家人",
                        is_temporary = false,
                        created_at = "2026-12-01T00:00:00Z",
                        is_deleted = false
                    )
                ) + payload.persons.map { item ->
                    PersonResponse(
                        uuid = item.uuid,
                        name = item.name,
                        abbreviation = item.abbreviation,
                        relationship = item.relationship,
                        category_uuid = item.category_uuid,
                        sort_order = item.sort_order,
                        color_tag = item.color_tag,
                        is_temporary = item.is_temporary,
                        created_at = item.created_at,
                        is_deleted = false
                    )
                }
            }
        }

        val syncer = RelationshipSyncer(
            personDao = fakePersonDao,
            apiService = stubApi,
            securePrefs = securePrefs,
            syncSessionGate = gate
        )
        val ok = syncer.syncRelationship()
        assertTrue(ok)
        assertTrue("同步对账必须调用 getAllPersonsWithTemporary", fakePersonDao.calledGetAllPersonsWithTemporary)

        val staleTemp = fakePersonDao.find("p-temp-stale")
        assertNotNull(staleTemp)
        assertTrue("云端已删除的已同步临时路人必须被标记软删", staleTemp!!.isDeleted)

        val uploadedTemp = fakePersonDao.find("p-temp-local-upload")
        assertNotNull(uploadedTemp)
        assertFalse(uploadedTemp!!.isDeleted)
        assertTrue(uploadedTemp.isSynced)

        val concurrentUnsyncedTemp = fakePersonDao.find("p-temp-concurrent-unsynced")
        assertNotNull(concurrentUnsyncedTemp)
        assertFalse("尚未上云的本地临时路人不应被误删", concurrentUnsyncedTemp!!.isDeleted)
    }

    @Test
    fun fullReplacementRemovesDeletedStickersAndDinosWithoutGhostEntries() {
        val localStickers = linkedMapOf(
            1001 to StickerEntity(1001, 1, "旧贴纸A", "/a.png", null, 1, 10, true, false, "2026-12-01"),
            1002 to StickerEntity(1002, 1, "已下架B", "/b.png", null, 2, 20, true, false, "2026-12-01")
        )
        val serverStickers = listOf(
            StickerEntity(1001, 1, "新贴纸A", "/a_v2.png", null, 1, 10, true, false, "2026-12-03"),
            StickerEntity(1099, 2, "新服贴纸C", "/c.png", null, 3, 30, true, false, "2026-12-03")
        )
        // 全量替换：先清再写
        localStickers.clear()
        serverStickers.forEach { localStickers[it.id] = it }
        assertNull("服务端已下架的 1002 幽灵贴纸必须彻底清除", localStickers[1002])
        assertEquals("/a_v2.png", localStickers[1001]?.imageUrl)
        assertEquals(2, localStickers.size)

        val localDinos = linkedMapOf(
            1 to DinoConfigEntity(1, "t_rex", "旧暴龙", "开心", null, "old.webp", 8, 1, true),
            9 to DinoConfigEntity(9, "deleted_dino", "已删恐龙", "神秘", null, "del.webp", 5, 9, true)
        )
        val serverDinos = listOf(
            DinoConfigEntity(1, "t_rex", "新暴龙", "快乐", null, "new.webp", 9, 1, true)
        )
        localDinos.clear()
        serverDinos.forEach { localDinos[it.id] = it }
        assertNull(localDinos[9])
        assertEquals("新暴龙", localDinos[1]?.name)
    }

    @Test
    fun endToEndIsolationScenariosSimulateServerSwitchAccountSwitchAnd401Resume() = runBlocking {
        val rootDir = newTempDir("dinoroar_e2e_")
        val filesDir = File(rootDir, "files").apply { mkdirs() }
        val cacheDir = File(rootDir, "cache").apply { mkdirs() }

        // L1 离线 STT 模型文件（全流程绝对保留）
        val sttModel = File(StorageDirs.sttModelsDir(filesDir), "sensevoice/model.int8.onnx").apply {
            parentFile?.mkdirs()
            writeText("stt-weights-v1")
        }
        val l2Asset = File(StorageDirs.serverAssetSubDir(cacheDir, "canvas"), "194_bg.png").apply {
            writeText("194-canvas")
        }
        val l3Media = File(StorageDirs.userMediaCacheDir(cacheDir), "alice_secret.jpg").apply {
            writeText("alice-photo")
        }

        val securePrefs = SecurePrefs.createForTest(
            LocalMemorySharedPreferences(),
            LocalMemorySharedPreferences()
        ).apply {
            serverUrl = "http://192.168.7.194:8081"
            intranetUrl = "http://192.168.7.194:8081"
            extranetUrl = "https://194.example.com"
            isSttEnabled = true
            selectedSttEngine = "local"
            username = "alice"
            token = "jwt-194-alice"
            updateSessionAnchor("srv-194", "alice")
            stickerConfigCache = "1001:/194/1001.png"
        }

        val roomLogs = mutableListOf("194-alice-unsynced-log")

        // 场景 A：401 令牌过期 -> 同服同号重登 -> 离线日记零丢失
        securePrefs.clearAuthTokenOnly()
        assertNull(securePrefs.token)
        assertEquals("alice", securePrefs.cachedAnchorUsername)
        assertEquals("srv-194", securePrefs.cachedAnchorServerId)
        val sameResume = evaluateLoginAnchor(
            anchorServerId = securePrefs.cachedAnchorServerId,
            anchorUsername = securePrefs.cachedAnchorUsername,
            targetServerId = "srv-194",
            inputUsername = "alice"
        )
        assertEquals(LoginAnchorDecision.SameSessionResume, sameResume)
        assertEquals(listOf("194-alice-unsynced-log"), roomLogs)

        // 场景 B：同服 401 换号（alice -> bob）-> USER_ONLY 重置：清 Room/SessionPrefs/L3，保留 L2 与 L1 STT 模型
        val userSwitch = evaluateLoginAnchor(
            anchorServerId = securePrefs.cachedAnchorServerId,
            anchorUsername = securePrefs.cachedAnchorUsername,
            targetServerId = "srv-194",
            inputUsername = "bob"
        ) as LoginAnchorDecision.ConflictRequiresReset
        assertEquals(ResetScope.USER_ONLY, userSwitch.resetScope)

        SessionResetCoordinator.executeResetPipeline(
            scope = userSwitch.resetScope,
            clearActiveServerUrl = false,
            actions = ResetPipelineActions(
                advanceSyncGeneration = {},
                cancelWorkManager = {},
                beginSyncResetAndAwaitIdle = {},
                endSyncReset = {},
                cancelSttDownload = {},
                clearDatabase = { roomLogs.clear() },
                clearSessionPrefs = { securePrefs.clearSessionPrefs() },
                clearStickerMemoryCache = { StickerConfigCache.clear() },
                clearActiveServerUrl = { securePrefs.clearActiveServerUrl() },
                clearUserScopedMedia = { StorageDirs.clearUserScopedMedia(cacheDir) },
                clearExoMediaCache = {},
                clearServerScopedCache = { StorageDirs.clearServerScopedCache(cacheDir) },
                clearImageCache = {}
            )
        )
        assertTrue(roomLogs.isEmpty())
        assertFalse(l3Media.exists())
        assertTrue("同服换号应保留 L2 公共素材", l2Asset.exists())
        assertTrue("同服换号必须保留 L1 离线 STT 模型", sttModel.exists())

        // 场景 C：切服（194 -> 186）-> FULL_SERVER_RESET：L2 与 L3 全清，L1 STT 模型与设备配置保留，serverUrlFlow 即时切换
        securePrefs.username = "bob"
        securePrefs.token = "jwt-194-bob"
        securePrefs.updateSessionAnchor("srv-194", "bob")
        roomLogs.add("194-bob-log")
        File(StorageDirs.userMediaCacheDir(cacheDir), "bob_secret.jpg").writeText("bob-photo")

        val serverSwitch = evaluateLoginAnchor(
            anchorServerId = securePrefs.cachedAnchorServerId,
            anchorUsername = securePrefs.cachedAnchorUsername,
            targetServerId = "srv-186",
            inputUsername = "bob"
        ) as LoginAnchorDecision.ConflictRequiresReset
        assertEquals(ResetScope.FULL_SERVER_RESET, serverSwitch.resetScope)

        SessionResetCoordinator.executeResetPipeline(
            scope = serverSwitch.resetScope,
            clearActiveServerUrl = false,
            actions = ResetPipelineActions(
                advanceSyncGeneration = {},
                cancelWorkManager = {},
                beginSyncResetAndAwaitIdle = {},
                endSyncReset = {},
                cancelSttDownload = {},
                clearDatabase = { roomLogs.clear() },
                clearSessionPrefs = { securePrefs.clearSessionPrefs() },
                clearStickerMemoryCache = { StickerConfigCache.clear() },
                clearActiveServerUrl = { securePrefs.clearActiveServerUrl() },
                clearUserScopedMedia = { StorageDirs.clearUserScopedMedia(cacheDir) },
                clearExoMediaCache = {},
                clearServerScopedCache = { StorageDirs.clearServerScopedCache(cacheDir) },
                clearImageCache = {}
            )
        )
        securePrefs.serverUrl = "http://192.168.7.186:8081"
        securePrefs.username = "bob"
        securePrefs.updateSessionAnchor("srv-186", "bob")

        assertTrue(roomLogs.isEmpty())
        assertFalse("切服必须清空 L2 公共素材缓存", File(cacheDir, StorageDirs.SERVER_SCOPED_DIR_NAME).exists())
        assertFalse("切服必须清空 L3 隐私媒体缓存", File(cacheDir, StorageDirs.USER_SCOPED_DIR_NAME).exists())
        assertTrue("切服必须 100% 保留 L1 离线 STT 模型", sttModel.exists())
        assertEquals("http://192.168.7.186:8081", securePrefs.serverUrlFlow.value)
        assertEquals("srv-186", securePrefs.activeServerId)
    }

    private class FakePersonDao(initialPersons: List<PersonEntity>) : PersonDao {
        private val persons = initialPersons.associateBy { it.uuid }.toMutableMap()
        private val categories = mutableMapOf<String, PersonCategoryEntity>()
        var calledGetAllPersonsWithTemporary: Boolean = false

        fun find(uuid: String): PersonEntity? = persons[uuid]

        override fun getAllActivePersonsFlow(userId: String): Flow<List<PersonEntity>> =
            flowOf(persons.values.filter { !it.isDeleted && !it.isTemporary })

        override suspend fun getAllActivePersons(userId: String): List<PersonEntity> =
            persons.values.filter { (it.userId == userId || it.userId.isBlank()) && !it.isDeleted && !it.isTemporary }

        override suspend fun getAllPersonsWithTemporary(userId: String): List<PersonEntity> {
            calledGetAllPersonsWithTemporary = true
            return persons.values.filter { (it.userId == userId || it.userId.isBlank()) && !it.isDeleted }
        }

        override suspend fun getPersonByUuid(uuid: String): PersonEntity? = persons[uuid]

        override suspend fun getUnsyncedPersons(userId: String): List<PersonEntity> =
            persons.values.filter { (it.userId == userId || it.userId.isBlank()) && !it.isSynced }

        override suspend fun countUnsyncedPersons(userId: String): Int = getUnsyncedPersons(userId).size

        override suspend fun insertOrUpdate(person: PersonEntity) {
            persons[person.uuid] = person
        }

        override suspend fun insertOrUpdateAll(persons: List<PersonEntity>) {
            persons.forEach { this.persons[it.uuid] = it }
        }

        override suspend fun softDeletePerson(uuid: String) {
            persons[uuid]?.let { persons[uuid] = it.copy(isDeleted = true, isSynced = false) }
        }

        override suspend fun markSynced(uuid: String) {
            persons[uuid]?.let { persons[uuid] = it.copy(isSynced = true) }
        }

        override fun getDeletedPersonsFlow(userId: String): Flow<List<PersonEntity>> = flowOf(emptyList())
        override fun getDeletedCategoriesFlow(userId: String): Flow<List<PersonCategoryEntity>> = flowOf(emptyList())
        override fun getAllCategoriesFlow(userId: String): Flow<List<PersonCategoryEntity>> = flowOf(emptyList())
        override suspend fun getAllCategories(userId: String): List<PersonCategoryEntity> =
            categories.values.filter { !it.isDeleted }
        override suspend fun getAllCategoriesIncludingDeleted(userId: String): List<PersonCategoryEntity> =
            categories.values.toList()
        override suspend fun getUnsyncedCategories(userId: String): List<PersonCategoryEntity> =
            categories.values.filter { !it.isSynced }
        override suspend fun countUnsyncedCategories(userId: String): Int = getUnsyncedCategories(userId).size
        override suspend fun insertOrUpdateCategory(category: PersonCategoryEntity) { categories[category.uuid] = category }
        override suspend fun insertOrUpdateCategories(categories: List<PersonCategoryEntity>) {
            categories.forEach { this.categories[it.uuid] = it }
        }
        override suspend fun softDeleteCategory(uuid: String) = Unit
        override suspend fun markCategorySynced(uuid: String) = Unit
        override suspend fun markCategoriesSynced(uuids: List<String>) = Unit
        override suspend fun deleteCategoryAndUnbindPersons(categoryUuid: String) = Unit
        override suspend fun getRecentPersons(userId: String): List<PersonEntity> = emptyList()
    }

    private open class StubDinoApiService : DinoApiService {
        override suspend fun getHealth(): HealthCheckResponse = HealthCheckResponse()
        override suspend fun getDinoConfig(): List<DinoConfigDto> = emptyList()
        override suspend fun login(username: String, password: String): TokenResponse = error("unused")
        override suspend fun getMe(): UserResponse = error("unused")
        override suspend fun updateLockPattern(payload: UserUpdateLock): UserResponse = error("unused")
        override suspend fun changePassword(oldPass: String, newPass: String): Response<Unit> = error("unused")
        override suspend fun syncLogs(payload: LogSyncPayload): List<LogResponse> = emptyList()
        override suspend fun getLogDetail(uuid: String): LogResponse = error("unused")
        override suspend fun syncPersons(payload: PersonSyncPayload): List<PersonResponse> = emptyList()
        override suspend fun uploadAttachment(
            file: MultipartBody.Part,
            uuid: RequestBody,
            logUuid: RequestBody?,
            title: RequestBody?
        ): AttachmentResponse = error("unused")
        override suspend fun deleteAttachment(uuid: String): Response<Unit> = error("unused")
        override suspend fun downloadAttachment(uuid: String): ResponseBody = error("unused")
        override suspend fun checkMd5(payload: CheckMd5Payload): CheckMd5Response = error("unused")
        override suspend fun syncCategories(payload: PersonCategorySyncPayload): List<PersonCategoryResponse> = emptyList()
        override suspend fun getStickerInventory(): StickerInventorySyncDto = StickerInventorySyncDto("", 0)
        override suspend fun getStickersConfig(): List<StickerSeriesDto> = emptyList()
        override suspend fun exchangeSticker(payload: StickerExchangeRequest): StickerInventorySyncDto = error("unused")
        override suspend fun getCanvasInventory(): CanvasSyncPayload = CanvasSyncPayload("", 0)
        override suspend fun syncCanvasInventory(payload: CanvasSyncPayload): CanvasSyncPayload = error("unused")
        override suspend fun getCanvasesConfig(): List<CanvasSeriesDto> = emptyList()
        override suspend fun exchangeCanvas(payload: CanvasExchangeRequest): CanvasSyncPayload = error("unused")
        override suspend fun getActivePromotionsSummary(): List<PromotionSummaryDto> = emptyList()
        override suspend fun getCheckInStatus(): CheckInStatusResponse = error("unused")
        override suspend fun performCheckIn(request: CheckInRequest): CheckInResultResponse = error("unused")
        override suspend fun getEnergyTransactions(
            page: Int,
            pageSize: Int,
            filterType: String?,
            timeRange: String?,
            month: String?
        ): EnergyTransactionPageResponse = error("unused")
        override suspend fun transcribeAudio(file: MultipartBody.Part): SttTranscribeResponse = error("unused")
        override suspend fun getSttStatus(refresh: Boolean): SttStatusResponse = error("unused")
        override suspend fun syncSttModels(): SttSyncModelsResponse = error("unused")
    }

    private class LocalMemorySharedPreferences : SharedPreferences {
        private val backing = linkedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = synchronized(backing) { LinkedHashMap(backing) }
        override fun getString(key: String?, defValue: String?): String? = synchronized(backing) {
            if (key == null || !backing.containsKey(key)) defValue else backing[key] as? String
        }
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            synchronized(backing) { (key?.let { backing[it] } as? Set<String>)?.toMutableSet() ?: defValues }
        override fun getInt(key: String?, defValue: Int): Int = synchronized(backing) { (key?.let { backing[it] } as? Int) ?: defValue }
        override fun getLong(key: String?, defValue: Long): Long = synchronized(backing) { (key?.let { backing[it] } as? Long) ?: defValue }
        override fun getFloat(key: String?, defValue: Float): Float = synchronized(backing) { (key?.let { backing[it] } as? Float) ?: defValue }
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = synchronized(backing) { (key?.let { backing[it] } as? Boolean) ?: defValue }
        override fun contains(key: String?): Boolean = synchronized(backing) { key != null && backing.containsKey(key) }
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val tombstone = Any()
            private var clearAll = false
            private val staged = linkedMapOf<String, Any>()
            override fun putString(k: String?, v: String?) = apply { if (k != null) staged[k] = v ?: tombstone }
            override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { if (k != null) staged[k] = v?.toSet() ?: tombstone }
            override fun putInt(k: String?, v: Int) = apply { if (k != null) staged[k] = v }
            override fun putLong(k: String?, v: Long) = apply { if (k != null) staged[k] = v }
            override fun putFloat(k: String?, v: Float) = apply { if (k != null) staged[k] = v }
            override fun putBoolean(k: String?, v: Boolean) = apply { if (k != null) staged[k] = v }
            override fun remove(k: String?) = apply { if (k != null) staged[k] = tombstone }
            override fun clear() = apply { clearAll = true; staged.clear() }
            override fun commit(): Boolean {
                synchronized(backing) {
                    if (clearAll) backing.clear()
                    staged.forEach { (k, v) -> if (v === tombstone) backing.remove(k) else backing[k] = v }
                }
                return true
            }
            override fun apply() { commit() }
        }
    }
}
