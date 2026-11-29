export const categories = [
  '全部',
  '数码电子',
  '书籍教材',
  '生活用品',
  '服饰鞋包',
  '运动户外',
  '美妆个护'
]

export const demoItems = [
  {
    id: 101,
    title: 'iPad Air 5 64G 紫色',
    category: '数码电子',
    price: 2699,
    originalPrice: 4399,
    location: '东校区 · 19号楼',
    seller: '林同学',
    sellerSchool: '计算机学院 2023级',
    condition: '9成新',
    views: 182,
    favorite: true,
    tags: ['可当面验机', '配件齐全'],
    image:
      'https://images.unsplash.com/photo-1544244015-0df4b3ffc6b0?auto=format&fit=crop&w=900&q=80',
    posted: '今天 09:24',
    description:
      '自用平板，主要用于记笔记和看网课，电池健康度 96%。含原装充电器、保护套和类纸膜。支持东校区图书馆当面验机。'
  },
  {
    id: 102,
    title: '小米智能电饭煲 3L',
    category: '生活用品',
    price: 89,
    originalPrice: 199,
    location: '北区 · 7号楼',
    seller: '周同学',
    sellerSchool: '外国语学院 2022级',
    condition: '95新',
    views: 76,
    favorite: false,
    tags: ['毕业出'],
    image:
      'https://images.unsplash.com/photo-1585515320310-259814833e62?auto=format&fit=crop&w=900&q=80',
    posted: '昨天 21:08',
    description: '毕业搬离，买来只用了不到十次，功能正常，无异味。容量 3L，适合宿舍使用。'
  },
  {
    id: 103,
    title: '高等数学同济第七版',
    category: '书籍教材',
    price: 22,
    originalPrice: 68,
    location: '南区 · 教学楼A',
    seller: '陈同学',
    sellerSchool: '土木学院 2024级',
    condition: '8成新',
    views: 54,
    favorite: false,
    tags: ['有少量笔记'],
    image:
      'https://images.unsplash.com/photo-1544947950-fa07a98d237f?auto=format&fit=crop&w=900&q=80',
    posted: '昨天 18:32',
    description: '高数上下册一起出，重点章节有荧光笔标注，适合备考复习。'
  },
  {
    id: 104,
    title: '迪卡侬跑步鞋 42码',
    category: '运动户外',
    price: 139,
    originalPrice: 299,
    location: '东校区 · 操场',
    seller: '阿哲',
    sellerSchool: '经管学院 2023级',
    condition: '9成新',
    views: 98,
    favorite: false,
    tags: ['尺码标准'],
    image:
      'https://images.unsplash.com/photo-1542291026-7eec264c27ff?auto=format&fit=crop&w=900&q=80',
    posted: '11-02',
    description: '穿着跑过五六次，鞋底磨损很少，鞋面干净，适合日常慢跑。'
  },
  {
    id: 105,
    title: 'MUJI 无印良品懒人沙发',
    category: '生活用品',
    price: 168,
    originalPrice: 399,
    location: '西区 · 3号楼',
    seller: '小鹿',
    sellerSchool: '设计学院 2022级',
    condition: '8.5成新',
    views: 121,
    favorite: false,
    tags: ['需自提'],
    image:
      'https://images.unsplash.com/photo-1555041469-a586c61ea9bc?auto=format&fit=crop&w=900&q=80',
    posted: '11-01',
    description: '宿舍空间改造出闲置，坐感柔软，建议自提或同校区帮忙搬运。'
  },
  {
    id: 106,
    title: '索尼 WH-1000XM4 降噪耳机',
    category: '数码电子',
    price: 999,
    originalPrice: 2299,
    location: '南区 · 12号楼',
    seller: 'Mia',
    sellerSchool: '新闻学院 2023级',
    condition: '9成新',
    views: 203,
    favorite: false,
    tags: ['支持验货', '降价'],
    image:
      'https://images.unsplash.com/photo-1546435770-a3e426bf472b?auto=format&fit=crop&w=900&q=80',
    posted: '10-30',
    description: '功能完好，耳罩有轻微使用痕迹，附收纳盒和飞机转接头。'
  }
]

// 消息页当前使用本地示例会话，示例消息不会写入后端。
export const demoMessages = [
  {
    id: 1,
    name: '林同学',
    preview: '好的，图书馆一楼可以吗？',
    time: '10:42',
    unread: 2,
    avatar: '林',
    status: '在线 · 东校区',
    date: '今天 10:36',
    messages: [
      { id: 101, from: 'them', text: '你好，想问下 iPad 还在吗？', time: '今天 10:36' },
      { id: 102, from: 'me', text: '还在的，可以在图书馆一楼当面验机～', time: '今天 10:38' },
      { id: 103, from: 'them', text: '好的，图书馆一楼可以吗？', time: '今天 10:42' }
    ]
  },
  {
    id: 2,
    name: '校园集市助手',
    preview: '你的商品「高数教材」已通过审核',
    time: '昨天',
    unread: 0,
    avatar: '集',
    status: '系统通知 · 官方',
    date: '昨天 16:20',
    messages: [
      {
        id: 201,
        from: 'them',
        text: '你的商品「高数教材」已通过审核，现在可以在集市中展示啦。',
        time: '昨天 16:20'
      },
      {
        id: 202,
        from: 'them',
        text: '建议补充清晰的实物照片，让同学更放心地了解商品状态。',
        time: '昨天 16:21'
      }
    ]
  },
  {
    id: 3,
    name: 'Mia',
    preview: '耳机还在的，支持当面验货',
    time: '周一',
    unread: 0,
    avatar: 'M',
    status: '在线 · 南区',
    date: '周一 14:02',
    messages: [
      { id: 301, from: 'me', text: '你好，索尼 WH-1000XM4 还在吗？', time: '周一 14:02' },
      { id: 302, from: 'them', text: '在的，配件和收纳盒都在。', time: '周一 14:16' },
      { id: 303, from: 'them', text: '耳机还在的，支持当面验货', time: '周一 14:20' }
    ]
  }
]

export const demoOrders = [
  {
    id: 'SG20261102001',
    title: 'iPad Air 5 64G 紫色',
    amount: 2699,
    status: '待交付',
    statusType: 'warning',
    buyer: '我',
    date: '2026-11-02',
    image: demoItems[0].image
  },
  {
    id: 'SG20261028018',
    title: '高等数学同济第七版',
    amount: 22,
    status: '已完成',
    statusType: 'success',
    buyer: '我',
    date: '2026-10-28',
    image: demoItems[2].image
  }
]

export const demoAudit = [
  {
    id: 'AUD-0182',
    title: 'iPad Air 5 64G 紫色',
    seller: '林同学',
    category: '数码电子',
    created: '今天 09:24',
    status: '待审核',
    image: demoItems[0].image
  },
  {
    id: 'AUD-0181',
    title: '全新未拆封游戏点卡',
    seller: '匿名用户',
    category: '其他',
    created: '今天 08:11',
    status: '待审核',
    image: demoItems[1].image
  },
  {
    id: 'AUD-0179',
    title: '考研政治资料包',
    seller: '周同学',
    category: '书籍教材',
    created: '昨天 23:05',
    status: '已通过',
    image: demoItems[2].image
  }
]
