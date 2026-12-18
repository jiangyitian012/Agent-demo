// 所有请求发往本项目自身的服务端。
export async function request(path, options) {
  const response = await fetch('/api' + path, options)
  if (!response.ok) {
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

export function jsonRequest(method, data) {
  return {
    method: method,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(data)
  }
}
