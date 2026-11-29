// 只向本机演示服务发送演示账号凭据。
const port = Number(process.argv[2] || 8081)
if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('请输入有效的后端端口')
const base = 'http://127.0.0.1:' + port + '/api'
export async function request(path, method = 'GET', token, body, idempotencyKey) {
  const headers = {}
  if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey
  if (token) headers.Authorization = 'Bearer ' + token
  if (body && !(body instanceof FormData)) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(body)
  }
  const response = await fetch(base + path, { method, headers, body, redirect: 'error', signal: AbortSignal.timeout(30000) })
  const result = await response.json()
  if (!response.ok || result.code !== 0) throw new Error(method + ' ' + path + '：' + (result.message || response.status))
  return result.data
}
