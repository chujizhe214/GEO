/* 与后端交互的唯一出口。CSRF 由会话接口下发，非 GET 请求自动携带。 */
export const API = {
  // 正式入口只接入后端，连接失败不加载样例。
  localDemo: false,
  csrf: null,
  onUnauthorized: null
}

export async function apiCall(path, options = {}) {
  const method = options.method || 'GET'
  const headers = new Headers(options.headers)
  if (options.body && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json')
  if (!['GET', 'HEAD'].includes(method) && API.csrf) headers.set(API.csrf.headerName, API.csrf.token)

  const res = await fetch(path, { ...options, headers })
  if (res.status === 204) return null
  if (res.ok) return res.json()

  const errorBody = await res.json().catch(() => null)
  const fallback = {
    400: '请检查输入后重试',
    401: '请重新登录',
    403: '当前账号无此操作权限',
    404: '找不到该记录',
    409: '记录状态已更新，请刷新后重试'
  }
  const error = new Error(errorBody?.detail || fallback[res.status] || '服务暂时不可用，请重试')
  error.status = res.status
  if (res.status === 401 && API.onUnauthorized) API.onUnauthorized(error.message)
  throw error
}
