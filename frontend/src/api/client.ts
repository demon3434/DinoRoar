import axios, { type AxiosResponse } from 'axios'
import { showToast } from '@/utils/toast'

declare module 'axios' {
  interface AxiosRequestConfig {
    silentError?: boolean
  }
}

const apiClient = axios.create({
  baseURL: '',
  timeout: 15000,
  headers: {
    'Content-Type': 'application/json'
  }
})

// Request Interceptor: Attach Token
apiClient.interceptors.request.use(
  (config) => {
    const token = localStorage.getItem('dinoroar_token') || localStorage.getItem('token')
    if (token && config.headers) {
      config.headers.Authorization = `Bearer ${token}`
    }
    return config
  },
  (error) => Promise.reject(error)
)

function extractDetailMessage(data: any, fallback: string): string {
  const dataDetail = data?.detail
  if (typeof dataDetail === 'string') return dataDetail
  if (Array.isArray(dataDetail) && dataDetail.length > 0) {
    return dataDetail
      .map((d: any) => `${d.loc ? d.loc.join('.') + ': ' : ''}${d.msg || ''}`)
      .join('; ')
  }
  if (dataDetail && typeof dataDetail === 'object') {
    return dataDetail.msg || JSON.stringify(dataDetail)
  }
  return data?.message || fallback
}

// Response Interceptor: Global Error Handling & Toast
apiClient.interceptors.response.use(
  (response: AxiosResponse) => response.data,
  async (error) => {
    const status = error.response?.status
    let responseData = error.response?.data

    if (responseData instanceof Blob && responseData.type?.includes('json')) {
      try {
        const text = await responseData.text()
        responseData = JSON.parse(text)
      } catch {
        // 忽略非合法 JSON Blob
      }
    }

    const message = extractDetailMessage(
      responseData,
      error.message || '网络请求失败，请稍后重试'
    )

    if (status === 401) {
      localStorage.removeItem('dinoroar_token')
      localStorage.removeItem('token')
      localStorage.removeItem('dinoroar_user')
      if (!window.location.pathname.includes('/login')) {
        showToast('登录状态已失效，请重新登录', 'warning')
        window.location.href = '/login'
      }
    } else if (!error.config?.silentError) {
      showToast(message, 'error')
    }

    return Promise.reject(error)
  }
)

export default apiClient
