import axios, { CanceledError } from 'axios'
import type { InternalAxiosRequestConfig } from 'axios'
import { getAuthContext, isAuthContextCurrent, clearToken } from '@/utils/auth'
import type { AuthContext } from '@/utils/auth'
import type { Result } from '@/types/api'
import router from '@/router'

// axios 封装:统一 baseURL / token 头 / 错误处理 / 401 跳登录
// baseURL 来自 .env.*(默认 /api 相对路径:开发走 vite 代理,生产走 nginx 反代)
const request = axios.create({
  baseURL: import.meta.env.VITE_API_BASE ?? '/api',
  timeout: 60000, // 聊天接口 LLM 生成可能较慢
})
const contexts = new WeakMap<InternalAxiosRequestConfig, AuthContext>()

function rejectStale(config?: InternalAxiosRequestConfig) {
  const context = config && contexts.get(config)
  if (context && !isAuthContextCurrent(context)) throw new CanceledError('Authentication session changed', config)
}

request.interceptors.request.use((config) => {
  const context = getAuthContext()
  contexts.set(config, context)
  const token = context.token
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
}, undefined, { synchronous: true })

request.interceptors.response.use(
  async (response) => {
    rejectStale(response.config)
    let res = response.data as Result
    // 下载也可能返回 JSON Result 错误；只按 MIME 判断，不解析 Markdown 正文。
    if (response.config.responseType === 'blob') {
      const mime = String(response.headers['content-type'] || response.data.type).split(';')[0].trim().toLowerCase()
      if (mime !== 'application/json') return response.data as any
      try {
        res = JSON.parse(await (response.data as Blob).text())
      } catch {
        res = { code: 500, message: '请求失败', data: null }
      }
      // Blob.text is async: neither a departed view nor an old auth generation owns its result.
      rejectStale(response.config)
      if (response.config.signal?.aborted) throw new CanceledError('Export canceled', response.config)
      if (!res || !res.code || res.code === 200) res = { code: 500, message: '请求失败', data: null }
    }
    // 业务错误(Result.code !== 200)
    if (res && res.code !== 200) {
      if (res.code === 401) {
        clearToken()
        router.push('/login')
      }
      ElMessage.error(res.message || '请求失败')
      return Promise.reject(new Error(res.message || '请求失败'))
    }
    // 拦截器解包 Result 返回给业务层,类型上不符合 AxiosResponse,此处 cast
    return res as any
  },
  (error) => {
    if (axios.isCancel(error)) return Promise.reject(error)
    // Transport errors without a bound config have no proven session ownership.
    rejectStale(error.config ?? error.response?.config)
    const status = error.response?.status
    if (status === 401) {
      clearToken()
      router.push('/login')
      ElMessage.error('登录已过期,请重新登录')
    } else if (error.code === 'ECONNABORTED') {
      ElMessage.error('请求超时,请稍后再试')
    } else {
      ElMessage.error(error.response?.data?.message || '网络错误')
    }
    return Promise.reject(error)
  },
)

export default request
