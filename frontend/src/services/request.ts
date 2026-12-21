/** 将本项目接口的响应包装成参考页面使用的格式。 */
async function request<T>(method: string, path: string, body?: unknown, params?: Record<string, unknown>) {
  const url = new URL('/api' + path, window.location.origin)
  if (params) for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== '') url.searchParams.set(key, String(value))
  }
  const isForm = body instanceof FormData
  const headers: Record<string, string> = {}
  if (body !== undefined && !isForm) headers['Content-Type'] = 'application/json'
  const csrf = sessionStorage.getItem('aic4j:csrf')
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method.toUpperCase()) && csrf) headers['X-AIC4J-CSRF'] = csrf
  const response = await fetch(url, {
    method,
    headers,
    body: body === undefined ? undefined : isForm ? body : JSON.stringify(body),
  })
  const content = await response.text()
  let data: any = null
  if (content) {
    try { data = JSON.parse(content) } catch { data = content }
  }
  if (!response.ok) {
    if (response.status === 401) window.dispatchEvent(new Event('aic4j:unauthorized'))
    throw new Error(data?.message || '请求失败，请稍后重试')
  }
  return { code: 200, data: data as T }
}
export function shouldIgnoreRequestError(error: unknown) {
  return error instanceof DOMException && error.name === 'AbortError'
}
export const http = {
  get<T>(path: string, params?: Record<string, unknown>) { return request<T>('GET', path, undefined, params) },
  getPage<T>(path: string, params?: Record<string, unknown>) { return request<{ list: T[], total: number }>('GET', path, undefined, params) },
  post<T>(path: string, body?: unknown) { return request<T>('POST', path, body) },
  postMultipart<T>(path: string, body: FormData) { return request<T>('POST', path, body) },
  put<T>(path: string, body?: unknown) { return request<T>('PUT', path, body) },
  delete<T>(path: string) { return request<T>('DELETE', path) },
  deleteBody<T>(path: string, body: unknown) { return request<T>('DELETE', path, body) },
}
