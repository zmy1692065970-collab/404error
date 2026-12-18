import { readFile } from 'node:fs/promises'
import { request } from './demo-api.mjs'

// 使用两位演示学生，让同一块求购板既有本人发布，也有可以回应的帖子。
const samples = [
  { owner: '小林', title: '收一本四级真题册', budget: 18, description: '主要想用听力原文和答案解析，听力音频还能获取就行。', closed: true },
  { owner: '小周', title: '求一套金属书立', budget: 12, description: '宿舍书架分格用，两片一组就够，颜色不限。', closed: true },
  { owner: '小林', title: '找一张折叠画架', budget: 65, description: '美术社周末写生用，能夹住 A3 画板，希望折起来能背着走。' },
  { owner: '小周', title: '收一个 USB-C 转 HDMI 转接头', budget: 35, description: '课程汇报接教室投影仪，能带电脑当面试一下最好。' },
  { owner: '小林', title: '求一副泳镜', budget: 30, description: '下学期游泳课用，希望镜带可以调节，镜片没有明显划痕。' },
  { owner: '小周', title: '想收一台记笔记用的 iPad Air 5', budget: 2800, description: '64G 就够，主要用来看课件、记笔记。想当面检查屏幕和充电口。', recommend: ['iPad Air 5 64G 紫色'] },
  { owner: '小林', title: '求《数据结构》C 语言版', budget: 28, description: '配合下学期的课预习，有划线没关系，希望树和图两章内页齐全。' },
  { owner: '小周', title: '求一只容量 20L 左右的双肩包', budget: 55, description: '平时从宿舍背电脑去图书馆，希望有独立电脑隔层，拉链顺畅。' },
  { owner: '小林', title: '收一辆通勤自行车', budget: 260, description: '南门到教学楼代步，普通车就行，希望刹车灵敏，可以在操场旁试骑。' },
  { owner: '小周', title: '求 42 码跑步鞋', budget: 150, description: '想找图里这种低帮系带跑鞋，平时上体育课穿，颜色不限。请发一下鞋舌尺码标和后跟鞋底的近照，合适的话想先试穿 42 码。', photos: ['running-shoe.jpg'], recommend: ['迪卡侬跑步鞋 42码'] },
  { owner: '小林', title: '想找一台科学计算器', budget: 45, description: '实验课做统计用，要能算标准差，不需要可编程功能。' },
  { owner: '小周', title: '求适合床头看书的阅读灯', budget: 40, description: '晚上读书用，希望亮度可调，能在宿舍楼下试亮再收。', recommend: ['【工作台测试】可调光阅读灯'] },
  { owner: '小林', title: '求可放进衣柜的收纳箱', budget: 20, description: '希望宽度不超过 35 厘米，有盖子。可以自己去宿舍区取。' },
  { owner: '小周', title: '求一副图书馆自习用的降噪耳机', budget: 1050, description: '想收图里这种包耳式耳机，自习久戴也舒服。颜色不限，希望耳罩没有掉皮、转轴能正常折叠；可以在图书馆门口试听降噪。', photos: ['headphones.jpg'], recommend: ['索尼 WH-1000XM4 降噪耳机'] },
  { owner: '小林', title: '收一个乒乓球拍套装', budget: 50, description: '两个人课后打球，想收一对横拍，胶皮贴合就行，带球更好。' },
  { owner: '小周', title: '求一个能装下 A3 图纸的画筒', budget: 25, description: '想找参考图里这种带背带的画筒。筒内可用长度希望至少 45 厘米，能放下卷好的 A3 图纸。第二张标了我想看的筒盖和带扣，方便的话请拍这两处。', photos: ['drawing-tube.jpg', 'drawing-tube-cap.jpg'] },
  { owner: '小林', title: '想收一把谱架', budget: 38, description: '排练室练吉他用，希望能调高低，夹子能固定住翻开的谱子。' },
  { owner: '小周', title: '求同济版高数教材', budget: 30, description: '想找一本配合老师板书复习的高数书，优先第七版。接受少量笔记，请推荐时说明版本。', recommend: ['高等数学同济第七版', '高等数学教材'] },
]

async function loadStudent(studentId) {
  const { token } = await request('/auth/login', 'POST', null, { studentId, password: 'demo123' })
  const posts = []
  for (let page = 1; ; page++) {
    const result = await request('/wanted?mine=true&page=' + page, 'GET', token)
    posts.push(...result.items)
    if (!result.hasMore) break
  }
  return { token, posts }
}

const seller = await loadStudent('20230001')
const buyer = await loadStudent('20230002')
const students = { 小林: seller, 小周: buyer }
const inventory = await request('/me/items', 'GET', seller.token)
let created = 0, replied = 0, closed = 0
for (const sample of samples) {
  const { token, posts } = students[sample.owner]
  let post = posts.find(row => row.title === sample.title)
  if (post && (post.description !== sample.description || Number(post.budget) !== sample.budget)) {
    console.log('保留已有同名求购：' + sample.title)
    continue
  }
  if (!post) {
    const { title, description, budget } = sample
    let body = { title, description, budget }
    if (sample.photos) {
      const upload = new FormData()
      upload.append('post', new Blob([JSON.stringify(body)], { type: 'application/json' }))
      for (const name of sample.photos) {
        const bytes = await readFile(new URL('./fixtures/wanted/' + name, import.meta.url))
        upload.append('images', new Blob([bytes], { type: 'image/jpeg' }), name)
      }
      body = upload
    }
    post = await request('/wanted', 'POST', token, body)
    created++
  }
  if (post.closed) continue
  const path = '/wanted/' + post.id
  if (sample.closed) {
    await request(path + '/close', 'PUT', token)
    closed++
  } else if (sample.recommend) {
    for (const title of sample.recommend) {
      const item = inventory.find(row => row.title === title && row.status === 'LISTED' && Number(row.price) <= sample.budget)
      if (!item) continue
      const thread = await request(path + '/consultations', 'POST', seller.token)
      const messagesPath = '/consultations/' + thread.id + '/messages'
      const messages = await request(messagesPath, 'GET', seller.token)
      if (messages.some(message => message.sharedItemId === item.id)) continue
      if (!messages.length) await request(messagesPath, 'POST', seller.token, { content: '我有这件闲置，可以聊聊成色和交付地点。' })
      if (!messages.some(message => message.senderId !== thread.sellerId))
        await request(messagesPath, 'POST', token, { content: '可以，请发商品详情给我核对。' })
      await request('/consultations/' + thread.id + '/items', 'POST', seller.token, { itemId: item.id })
      replied++
    }
  }
}
console.log('新增求购 ' + created + ' 条，新增商品回应 ' + replied + ' 条，结束示例求购 ' + closed + ' 条。')
