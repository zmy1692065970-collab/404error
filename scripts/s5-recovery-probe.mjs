// Invoked by s5-clean-deploy.ps1 against its isolated demo instance.
import assert from 'node:assert/strict'
import { createHash, randomUUID } from 'node:crypto'
import { readFile, writeFile } from 'node:fs/promises'

const [mode, base, evidence] = process.argv.slice(2)
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
assert.ok(['seed', 'verify'].includes(mode))
const image = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP438AAAAQBAYDFKhhdAAAAAElFTkSuQmCC', 'base64')
const evidenceImage = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAIAAAABCAIAAAB7QOjdAAAAD0lEQVR4nGP4oGEjIjcNAAhtAh0DEbfUAAAAAElFTkSuQmCC', 'base64')
const digest = data => createHash('sha256').update(data).digest('hex')
async function api(method, path, token, body) {
  const headers = token ? { Authorization: 'Bearer ' + token } : {}
  if (!(body instanceof FormData)) headers['Content-Type'] = 'application/json'
  if (method === 'POST') headers['Idempotency-Key'] = randomUUID()
  const response = await fetch(base + '/api' + path, { method, headers, body: body instanceof FormData ? body : JSON.stringify(body) })
  const payload = await response.json()
  assert.ok(response.ok && Number(payload.code) === 0, [method, path, response.status, payload.message].join(' '))
  return payload.data
}
async function login(studentId, password) {
  return (await api('POST', '/auth/login', null, { studentId, password })).token
}
async function upload(path, token, bytes) {
  const form = new FormData()
  form.append('file', new Blob([bytes], { type: 'image/png' }), 'recovery.png')
  return (await api('POST', path, token, form)).id
}
const seller = await login('20230001', 'demo123')
const buyer = await login('20230002', 'demo123')
async function seed() {
  const auditor = await login('90000002', 'audit123')
  const admin = await login('90000001', 'admin123')
  const item = await api('POST','/items',seller,{categoryId:'cat-textbook',title:'恢复演练教材',description:'备份恢复业务核验用教材',price:32.50,itemCondition:'LIKE_NEW',deliveryMethod:'IN_PERSON'})
  const itemPath = '/items/' + item.id
  const imageId = await upload(itemPath + '/images', seller, image)
  const submitted = await api('POST', itemPath + '/submit', seller)
  const claimed = await api('PUT', '/review-queue/' + item.id + '/claim', auditor, { expectedVersion: submitted.version })
  await api('PUT', '/review-queue/' + item.id + '/approve', auditor, { expectedVersion: claimed.version })
  const order = await api('POST', '/orders', buyer, {itemId:item.id,agreedDeliveryPlace:'图书馆',agreedDeliveryTime:new Date(Date.now() + 2 * 86400000).toISOString().slice(0,19)})
  const evidenceId = await upload('/reports/evidence', buyer, evidenceImage)
  const report = await api('POST', '/reports', buyer, {targetType:'ITEM',targetId:item.id,reportType:'FALSE_INFO',description:'教材描述与实际情况不一致，请核实处理。',evidence:[evidenceId]})
  await api('POST', '/admin/reports/' + report.id + '/claim', auditor)
  await api('POST', '/admin/reports/' + report.id + '/sanction', admin, {type:'WARNING',basisItems:'BR-13',reason:'演练核实商品描述不准确'})
  for (let attempt = 0; attempt < 12; attempt++) {
    await api('POST','/admin/notifications/relay',admin)
    const notices = await api('GET','/notifications?page=1&pageSize=50',seller)
    const notice = notices.items.find(n => n.refId === order.id && n.templateCode === 'ORDER_CREATED' && !n.read)
    if (notice) return { itemId:item.id, orderId:order.id, reportId:report.id, imageId, reportEvidenceId:evidenceId, noticeId:notice.id }
    await new Promise(resolve => setTimeout(resolve, 500))
  }
  throw Error('Missing ORDER_CREATED notification')
}
async function objectDigest(link, expectedBytes) {
  const response = await fetch(link.url)
  assert.ok(response.ok)
  const bytes = Buffer.from(await response.arrayBuffer())
  assert.equal(digest(bytes),digest(expectedBytes))
  return {id:link.id, bytes:bytes.length, sha256:digest(bytes)}
}
async function observe(ids) {
  const item = (await api('GET', '/me/items', seller)).find(i => i.id === ids.itemId)
  const orders = await api('GET','/orders',buyer)
  const order = orders.find(o => o.id === ids.orderId)
  assert.equal(order?.status, 'PENDING_SELLER_CONFIRM')
  assert.equal(order.itemId, item.id)
  assert.equal(item.status, 'RESERVED')
  const sanctions = await api('GET','/me/sanctions',seller)
  const sanction = sanctions.find(s => s.reportId === ids.reportId)
  assert.equal(sanction?.status, 'ACTIVE')
  assert.equal(sanction.type, 'WARNING')
  const notice = (await api('GET','/notifications?page=1&pageSize=50',seller)).items.find(n => n.id === ids.noticeId)
  assert.equal(notice?.refId, ids.orderId)
  assert.equal(notice.read, false)
  const photo = (await api('GET','/items/' + item.id + '/images',seller)).find(p => p.id === ids.imageId)
  const auditor = await login('90000002', 'audit123')
  const reportEvidence = (await api('GET', '/admin/reports/' + ids.reportId + '/evidence', auditor)).find(e => e.id === ids.reportEvidenceId)
  return {
    ids,
    item: {id:item.id, title:item.title, price:item.price, status:item.status},
    order: {id:order.id, itemId:order.itemId, status:order.status, buyerId:order.buyerId, sellerId:order.sellerId},
    sanction, notice,
    image: await objectDigest(photo, image),
    reportEvidence: await objectDigest(reportEvidence, evidenceImage)
  }
}
if (mode === 'seed') {
  const snapshot = await observe(await seed())
  await writeFile(evidence, JSON.stringify(snapshot,null,2)+'\n', { flag:'wx' })
} else {
  const before = JSON.parse(await readFile(evidence,'utf8'))
  const after = await observe(before.ids)
  assert.deepEqual(after, before)
  await writeFile(evidence + '.verified.json', JSON.stringify({verifiedUtc:new Date().toISOString(), equal:true, before, after}, null, 2) + '\n', {flag:'wx'})
  console.log('Recovered the same reserved item, order, sanction, unread notice and signed object bytes.')
}
