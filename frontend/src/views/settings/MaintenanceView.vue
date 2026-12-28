<script setup lang="ts">
import { ref } from 'vue'
import apiClient from '@/api/client'
import { showConfirm } from '@/composables/useConfirm'
import AssetIoLimitCard from './components/AssetIoLimitCard.vue'

const loading = ref(false)
const cleanupResult = ref<{ success: boolean; totalDeleted?: number; sizeMB?: string; error?: string } | null>(null)

async function promptSystemCleanup() {
  const confirmed = await showConfirm({
    title: '系统清理确认',
    message: '确定要执行系统清理吗？此操作将扫描并彻底删除本地硬盘上未关联的废弃附件、孤立贴纸/画布及超时临时导入导出文件，以释放存储空间。',
    confirmText: '确认清理',
    type: 'warning'
  })
  if (confirmed) {
    await runSystemCleanup()
  }
}

async function runSystemCleanup() {
  if (loading.value) return
  loading.value = true
  cleanupResult.value = null

  const endpoints = ['/api/admin/cleanup_stickers', '/api/admin/cleanup_canvases', '/api/admin/cleanup']
  let totalDeleted = 0
  let totalFreed = 0

  try {
    for (const ep of endpoints) {
      try {
        const data: any = await apiClient.post(ep)
        totalDeleted += data.deleted_files ? data.deleted_files.length : 0
        totalFreed += data.freed_bytes || 0
      } catch {
        // 单个端点失败时继续清理其余目录
      }
    }
    const sizeMB = (totalFreed / 1024 / 1024).toFixed(2)
    cleanupResult.value = {
      success: true,
      totalDeleted,
      sizeMB
    }
  } catch {
    cleanupResult.value = {
      success: false,
      error: '清理过程发生异常，请检查服务器日志。'
    }
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="maintenance-view" style="width: 100%; gap: 18px;">
    <header style="width: 100%;">
      <h2 style="font-size: 1.4rem; font-weight: 800;">🧹 系统维护与传输限额</h2>
      <p style="font-size: 0.82rem; color: var(--text-muted); margin-top: 4px;">
        统一配置资产包导入导出文件体积上限，并深度维护底层物理存储与临时缓存
      </p>
    </header>

    <div class="maintenance-grid">
      <AssetIoLimitCard />

      <div class="card cleanup-card">
        <div class="card-title">磁盘维护与冗余清理</div>
        <p style="font-size: 0.88rem; color: var(--text-muted); margin-bottom: 22px; line-height: 1.6;">
          “孤儿文件清理”模块将主动扫描并彻底删除本地硬盘 <code>uploads/attachments/</code>、贴纸画布、合集封面及 <code>uploads/temp/</code> 中已无引用或超时的临时导入导出包，节省家庭服务器存储空间。
        </p>

        <button
          type="button"
          class="btn btn-primary-purple"
          :disabled="loading"
          style="display: inline-flex; align-items: center; gap: 8px;"
          @click="promptSystemCleanup"
        >
          <span>🧹</span>
          <span>{{ loading ? '正在深度扫描与清理...' : '执行系统清理' }}</span>
        </button>

        <div
          v-if="cleanupResult"
          style="margin-top: 22px; font-size: 0.9rem; padding: 15px; border-radius: 12px; background: rgba(255, 255, 255, 0.02); border: 1px solid var(--card-border); line-height: 1.6;"
          :style="{ color: cleanupResult.success ? 'var(--dino-green)' : 'var(--dino-red)' }"
        >
          <template v-if="cleanupResult.success">
            <strong style="font-size: 0.95rem;">✅ 清理完成！</strong><br />
            - 共删除无用文件: <code style="color:var(--text-main); font-weight:bold;">{{ cleanupResult.totalDeleted }}</code> 个<br />
            - 释放物理硬盘空间: <code style="color:var(--text-main); font-weight:bold;">{{ cleanupResult.sizeMB }} MB</code>
          </template>
          <template v-else>
            ❌ {{ cleanupResult.error }}
          </template>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.maintenance-view {
  display: flex;
  flex-direction: column;
}

.maintenance-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.55fr) minmax(300px, 0.95fr);
  gap: 20px;
  align-items: start;
  width: 100%;
}

.cleanup-card {
  width: 100%;
  min-width: 0;
  border: 1px solid var(--card-border);
}

@media (max-width: 1024px) {
  .maintenance-grid {
    grid-template-columns: 1fr;
  }
}
</style>
