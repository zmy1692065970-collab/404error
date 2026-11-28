import { demoItems } from '../frontend/src/data/demo.js'

// 只向本机演示服务发送演示账号凭据。
const port = Number(process.argv[2] || 8081)
if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('请输入有效的后端端口')
const base = 'http://127.0.0.1:' + port + '/api'
const categories = { 数码电子: 'cat-electronics', 书籍教材: 'cat-textbook', 生活用品: 'cat-daily', 运动户外: 'cat-sports' }
const conditions = { '9成新': 'LIKE_NEW', '95新': 'LIKE_NEW', '8成新': 'LIGHTLY_USED', '8.5成新': 'LIGHTLY_USED' }

async function request(path, method = 'GET', token, body) {
  const headers = {}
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

async function importItem(sample, seller, auditor, existing) {
  const description = sample.description + '\n交付地点：' + sample.location + '。课程演示商品，配图为示意图。'
  let item = existing.find(row => row.title === sample.title)
  // 同名商品优先保留。重试只继续本脚本之前创建的草稿或待审商品。
  if (item && (item.description !== description || !['DRAFT', 'PENDING_REVIEW'].includes(item.status))) return false
  if (item?.status !== 'PENDING_REVIEW') {
    const photos = item ? await request('/items/' + item.id + '/images', 'GET', seller.token) : []
    let upload
    if (!photos.length) {
      const url = new URL(sample.image)
      url.searchParams.delete('auto')
      url.searchParams.set('fm', 'jpg')
      const response = await fetch(url, { signal: AbortSignal.timeout(30000) })
      if (!response.ok) throw new Error('示例图下载失败：' + sample.title)
      upload = new FormData()
      upload.append('file', await response.blob(), sample.id + '.jpg')
    }
    if (!item) {
      item = await request('/items', 'POST', seller.token, {
        title: sample.title, description, price: sample.price, categoryId: categories[sample.category],
        itemCondition: conditions[sample.condition], deliveryMethod: 'IN_PERSON',
      })
    }
    if (upload) await request('/items/' + item.id + '/images', 'POST', seller.token, upload)
    item = await request('/items/' + item.id + '/submit', 'POST', seller.token)
  }
  const review = '/review-queue/' + item.id
  if (!item.claimedBy) item = await request(review + '/claim', 'PUT', auditor.token, { expectedVersion: item.version })
  await request(review + '/approve', 'PUT', auditor.token, { expectedVersion: item.version })
  return true
}

const seller = await request('/auth/login', 'POST', null, { studentId: '20230001', password: 'demo123' })
const auditor = await request('/auth/login', 'POST', null, { studentId: '90000002', password: 'audit123' })
const existing = await request('/me/items', 'GET', seller.token)
let added = 0
for (const sample of demoItems) {
  if (await importItem(sample, seller, auditor, existing)) {
    console.log('已上架：' + sample.title)
    added++
  }
}
console.log('本次上架 ' + added + ' 件，保留 ' + (demoItems.length - added) + ' 件已有商品。')
