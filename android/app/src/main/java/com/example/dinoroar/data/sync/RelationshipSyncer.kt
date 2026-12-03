package com.example.dinoroar.data.sync

import android.util.Log
import com.example.dinoroar.data.local.PersonDao
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.data.local.PersonCategoryEntity
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.PersonSyncItem
import com.example.dinoroar.network.PersonSyncPayload
import com.example.dinoroar.network.PersonCategorySyncItem
import com.example.dinoroar.network.PersonCategorySyncPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

import com.example.dinoroar.data.local.SecurePrefs
import kotlinx.coroutines.CancellationException

@Singleton
class RelationshipSyncer @Inject constructor(
    private val personDao: PersonDao,
    private val apiService: DinoApiService,
    private val securePrefs: SecurePrefs,
    private val syncSessionGate: SyncSessionGate
) {
    companion object {
        private const val TAG = "RelationshipSyncer"

        /**
         * 计算在云端已删除或转正清理、需在本地标记为软删的已同步人物集合（涵盖临时路人）。
         */
        internal fun findStaleLocalPersonsToSoftDelete(
            localPersonsWithTemporary: List<PersonEntity>,
            serverActiveUuids: Set<String>,
            userId: String
        ): List<PersonEntity> {
            return localPersonsWithTemporary
                .filter { it.isSynced && !serverActiveUuids.contains(it.uuid) }
                .map { it.copy(isDeleted = true, isSynced = true, userId = userId) }
        }
    }

    suspend fun syncRelationship(): Boolean = withContext(Dispatchers.IO) {
        val sessionToken = syncSessionGate.captureToken()
        val userId = sessionToken.userId
        var isSuccess = true
        // ==================== 阶段〇：同步关系人分类库 ====================
        Log.i(TAG, "Syncing person categories for user $userId...")
        val unsyncedCategories = personDao.getUnsyncedCategories(userId)
        val toSyncCategories = unsyncedCategories.filter { !it.isDeleted }.map {
            PersonCategorySyncItem(
                uuid = it.uuid,
                name = it.name,
                sort_order = it.sortOrder,
                created_at = it.createdAt
            )
        }
        val deletedCategoryUuids = unsyncedCategories.filter { it.isDeleted }.map { it.uuid }
        val categoryPayload = PersonCategorySyncPayload(categories = toSyncCategories, deleted_uuids = deletedCategoryUuids)
        
        try {
            val activeServerCategories = apiService.syncCategories(categoryPayload)
            syncSessionGate.ensureValid(sessionToken)

            // 标记本地已上报分类已同步
            unsyncedCategories.forEach {
                personDao.markCategorySynced(it.uuid)
            }

            // 将云端最新分类写入本地
            val categoryEntities = activeServerCategories.map { serverCat ->
                PersonCategoryEntity(
                    uuid = serverCat.uuid,
                    userId = userId,
                    name = serverCat.name,
                    sortOrder = serverCat.sort_order,
                    createdAt = serverCat.created_at ?: java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date()),
                    isDeleted = serverCat.is_deleted,
                    isSynced = true
                )
            }
            personDao.insertOrUpdateCategories(categoryEntities)
            
            // 逻辑同步：如果本地处于已同步且活跃状态但不在云端分类里，在本地将其置为已逻辑删除
            val serverCategoryUuids = activeServerCategories.map { it.uuid }.toSet()
            val currentLocalCats = personDao.getAllCategories(userId)
            val toDeleteCategories = currentLocalCats.filter { it.isSynced && !serverCategoryUuids.contains(it.uuid) }
                .map { it.copy(isDeleted = true, isSynced = true, userId = userId) }
            if (toDeleteCategories.isNotEmpty()) {
                personDao.insertOrUpdateCategories(toDeleteCategories)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Category synchronization failed gracefully: ${e.message}", e)
            isSuccess = false
        }

        // ==================== 阶段一：同步关系人物库 ====================
        Log.i(TAG, "Syncing person database for user $userId...")
        val unsyncedPersons = personDao.getUnsyncedPersons(userId)
        val toSyncPersons = unsyncedPersons.filter { !it.isDeleted }.map {
            PersonSyncItem(
                uuid = it.uuid,
                name = it.name,
                abbreviation = it.abbreviation,
                relationship = it.relationship,
                category_uuid = it.categoryUuid,
                sort_order = it.sortOrder,
                color_tag = it.colorTag,
                is_temporary = it.isTemporary,
                created_at = it.createdAt
            )
        }
        val deletedPersonUuids = unsyncedPersons.filter { it.isDeleted }.map { it.uuid }
        val personPayload = PersonSyncPayload(persons = toSyncPersons, deleted_uuids = deletedPersonUuids)
        
        try {
            val activeServerPersons = apiService.syncPersons(personPayload)
            syncSessionGate.ensureValid(sessionToken)

            // 标记本地人物已同步
            unsyncedPersons.forEach {
                personDao.markSynced(it.uuid)
            }
            
            // 将服务器下发的人物更新/插入本地
            val personEntities = activeServerPersons.map { serverPerson ->
                PersonEntity(
                    uuid = serverPerson.uuid,
                    userId = userId,
                    name = serverPerson.name,
                    abbreviation = serverPerson.abbreviation,
                    relationship = serverPerson.relationship,
                    categoryUuid = serverPerson.category_uuid,
                    sortOrder = serverPerson.sort_order,
                    colorTag = serverPerson.color_tag,
                    isTemporary = serverPerson.is_temporary,
                    createdAt = serverPerson.created_at,
                    isDeleted = serverPerson.is_deleted,
                    isSynced = true
                )
            }
            personDao.insertOrUpdateAll(personEntities)

            // 逻辑同步：覆盖正式人物与临时路人全集；若本地已同步但云端已缺失（删除或转正合并），标记为已逻辑删除
            val serverPersonUuids = activeServerPersons.map { it.uuid }.toSet()
            val allLocalPersons = personDao.getAllPersonsWithTemporary(userId)
            val toDeletePersons = findStaleLocalPersonsToSoftDelete(
                localPersonsWithTemporary = allLocalPersons,
                serverActiveUuids = serverPersonUuids,
                userId = userId
            )
            if (toDeletePersons.isNotEmpty()) {
                personDao.insertOrUpdateAll(toDeletePersons)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Person synchronization failed gracefully: ${e.message}", e)
            isSuccess = false
        }
        return@withContext isSuccess
    }
}
