// 所有请求发往本项目自身的服务端。
export async function request(path, options) {
  const response = await fetch('/api' + path, secureOptions(options))
  if (!response.ok) {
    if (response.status === 401 && !path.startsWith('/auth/')) window.dispatchEvent(new Event('aic4j:unauthorized'))
    let message = '请求失败（' + response.status + '）'
    try {
      const body = await response.json()
      message = body.message || message
    } catch (error) {
      // 非 JSON 错误保留状态码。
    }
    throw new Error(message)
  }
  if (response.status === 204 || response.headers.get('content-length') === '0') return null
  const text = await response.text()
  return text ? JSON.parse(text) : null
}

/** 管理端修改请求携带会话绑定的 CSRF 值，登录请求使用独立标记。 */
export function secureOptions(options) {
  const result = Object.assign({}, options || {})
  const headers = new Headers(result.headers || {})
  const method = String(result.method || 'GET').toUpperCase()
  const csrf = sessionStorage.getItem('aic4j:csrf')
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method) && csrf) headers.set('X-AIC4J-CSRF', csrf)
  result.headers = headers
  return result
}

export function jsonRequest(method, data) {
  return {
    method: method,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(data)
  }
}
