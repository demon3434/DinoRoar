import apiClient from './client'

export interface PublicAppRelease {
  has_release: boolean
  version_code?: number | null
  version_name?: string | null
  package_name?: string | null
  abi_list: string[]
  file_name?: string | null
  file_size: number
  sha256?: string | null
  release_notes: string
  uploaded_at?: string | null
  download_url?: string | null
}

export interface AdminAppRelease extends PublicAppRelease {
  cert_sha256: string
  uploaded_by: string
  download_page_path: string
}

/** 免登录静默探测最新 Android 客户端版本信息 */
export async function fetchPublicLatestApp(): Promise<PublicAppRelease> {
  return apiClient.get('/api/app-update/latest', { silentError: true })
}

/** 管理员查询当前托管的安装包详情 */
export async function fetchAdminAppRelease(): Promise<AdminAppRelease> {
  return apiClient.get('/api/app-update/admin/current')
}

/** 管理员流式上传新版 APK（遇 409 版本不高于当前包时由调用方弹窗确认） */
export async function uploadAdminAppApk(
  file: File,
  releaseNotes: string,
  allowDowngrade: boolean,
  onProgress?: (percent: number) => void
): Promise<AdminAppRelease> {
  const formData = new FormData()
  formData.append('file', file)
  formData.append('release_notes', releaseNotes)
  formData.append('allow_downgrade', allowDowngrade ? 'true' : 'false')

  return apiClient.post('/api/app-update/admin/upload', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 600_000,
    silentError: true,
    onUploadProgress: (evt) => {
      if (!onProgress || !evt.total) return
      const pct = Math.min(100, Math.round((evt.loaded / evt.total) * 100))
      onProgress(pct)
    }
  })
}

/** 管理员单独更新版本说明 */
export async function updateAdminAppReleaseNotes(releaseNotes: string): Promise<AdminAppRelease> {
  return apiClient.patch('/api/app-update/admin/release-notes', {
    release_notes: releaseNotes
  })
}

/** 管理员下架并删除当前托管的安装包 */
export async function deleteAdminAppRelease(): Promise<{ deleted: boolean; message: string }> {
  return apiClient.delete('/api/app-update/admin/current')
}

