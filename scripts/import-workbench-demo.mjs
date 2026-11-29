import { readFile } from 'node:fs/promises'
import { request } from './demo-api.mjs'

const samples = [
  { key: 'book', name: '线性代数习题册', category: 'cat-textbook', price: 16, description: '内页有少量铅笔批注，图书馆面交。' },
  { key: 'bag', name: '双肩运动包', category: 'cat-sports', price: 38, description: '拉链和肩带完好，体育馆门口面交。', claimItem: true },
  { key: 'lamp', name: '可调光阅读灯', category: 'cat-daily', price: 29, description: '商品页标注三个亮度档位。', issue: '模拟试用时只能切换两个亮度档位，请核对商品描述。' },
  { key: 'vocabulary', name: '英语词汇手册', category: 'cat-textbook', price: 12, description: '商品页标注附有配套练习册。', issue: '模拟交付清单里只有手册，缺少商品描述中的配套练习册。', claimReport: true },
]
const prefix = '【工作台测试】'
async function login(studentId, password) {
  return request('/auth/login', 'POST', null, { studentId, password })
}
async function upload(path, token, file) {
  const bytes = await readFile(new URL('./fixtures/workbench/' + file + '.png', import.meta.url))
  const form = new FormData()
  form.append('file', new Blob([bytes], { type: 'image/png' }), file + '.png')
  return request(path, 'POST', token, form)
}
const seller = await login('20230001', 'demo123')
const buyer = await login('20230002', 'demo123')
const auditor = await login('90000002', 'audit123')
const mine = await request('/me/items', 'GET', seller.token)
const reports = await request('/reports/mine', 'GET', buyer.token)
for (const sample of samples) {
  const title = prefix + sample.name
  let item = mine.find(row => row.title === title)
  if (item && item.description !== sample.description) {
    console.log('保留同名商品：' + title)
    continue
  }
  if (!item) item = await request('/items', 'POST', seller.token, {
    title, description: sample.description, price: sample.price, categoryId: sample.category,
    itemCondition: 'LIGHTLY_USED', deliveryMethod: 'IN_PERSON',
  })
  const path = '/items/' + item.id
  if (item.status === 'DRAFT') {
    const images = await request(path + '/images', 'GET', seller.token)
    if (!images.length) await upload(path + '/images', seller.token, sample.key)
    item = await request(path + '/submit', 'POST', seller.token)
  }
  const review = '/review-queue/' + item.id
  if (item.status === 'PENDING_REVIEW' && (sample.claimItem || sample.issue)) {
    if (!item.claimedBy) item = await request(review + '/claim', 'PUT', auditor.token, { expectedVersion: item.version })
    if (sample.issue && item.claimedBy === auditor.user.id)
      item = await request(review + '/approve', 'PUT', auditor.token, { expectedVersion: item.version })
  }
  let report = reports.find(row => row.targetType === 'ITEM' && row.targetId === item.id)
  if (sample.issue && !report && item.status === 'LISTED') {
    const photo = await upload('/reports/evidence', buyer.token, sample.key + '-evidence')
    report = await request('/reports', 'POST', buyer.token, {
      targetType: 'ITEM', targetId: item.id, reportType: 'FALSE_INFO', description: prefix + sample.issue, evidence: [photo.id],
    }, 'workbench-report-' + item.id)
  }
  // 已被领取、退回补证或处置过的记录保留原进度。
  if (sample.claimReport && report?.status === 'PENDING' && !report.evidenceDeadline && !report.evidenceRequestReason)
    report = await request('/admin/reports/' + report.id + '/claim', 'POST', auditor.token)
  console.log(title, item.id, report ? '举报 ' + report.id + ' ' + report.status : item.status)
}
