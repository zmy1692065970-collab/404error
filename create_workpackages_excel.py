#!/usr/bin/env python3
"""生成 404error 项目 4 等分工作包 Excel"""

from openpyxl import Workbook
from openpyxl.styles import (
    Font, PatternFill, Alignment, Border, Side
)
from openpyxl.utils import get_column_letter

# ── 样式定义 ──────────────────────────────────────────────
HEADER_FONT = Font(name="微软雅黑", bold=True, color="FFFFFF", size=11)
HEADER_FILL = PatternFill(start_color="2F5496", end_color="2F5496", fill_type="solid")
HEADER_ALIGN = Alignment(horizontal="center", vertical="center", wrap_text=True)

CATEGORY_FILL = PatternFill(start_color="D6E4F0", end_color="D6E4F0", fill_type="solid")
CATEGORY_FONT = Font(name="微软雅黑", bold=True, size=11, color="1F3864")

BODY_FONT = Font(name="微软雅黑", size=10)
BODY_ALIGN = Alignment(vertical="top", wrap_text=True)
CENTER_ALIGN = Alignment(horizontal="center", vertical="top", wrap_text=True)

DEP_FILL = PatternFill(start_color="FFF2CC", end_color="FFF2CC", fill_type="solid")  # 依赖标注高亮

THIN_BORDER = Border(
    left=Side(style="thin", color="B4C6E7"),
    right=Side(style="thin", color="B4C6E7"),
    top=Side(style="thin", color="B4C6E7"),
    bottom=Side(style="thin", color="B4C6E7"),
)

# ── 表头定义 ──────────────────────────────────────────────
HEADERS = [
    "序号", "任务分类", "具体任务", "前端/后端",
    "所属表", "关联用例", "依赖关系", "依赖说明"
]

COL_WIDTHS = [6, 14, 40, 10, 20, 18, 14, 36]

# ── 四个工作包的数据 ──────────────────────────────────────

# ====== 任务包A ======
PACK_A = [
    # (序号, 分类, 任务, 端, 表, 用例, 依赖, 依赖说明)
    # -- 后端基建 --
    (1, "后端基础设施", "创建 Spring Boot 项目骨架（pom.xml 依赖管理、application.yml 配置）", "后端", "—", "—", "无", ""),
    (2, "后端基础设施", "配置 MyBatis-Plus 代码生成器生成 Entity/Mapper/Service 基础代码", "后端", "全部 5 表", "—", "无", ""),
    (3, "后端基础设施", "统一响应体封装（Result<T>：code/message/data）、全局异常处理（@RestControllerAdvice）", "后端", "—", "—", "无", ""),
    (4, "后端基础设施", "CORS 跨域配置、请求拦截器（JWT Token 校验与会话管理）", "后端", "—", "—", "无", ""),
    (5, "后端基础设施", "密码加密（BCryptPasswordEncoder）与登录会话控制（30 分钟超时）", "后端", "user_account", "UC-01-01", "无", ""),

    # -- 用户注册 --
    (6, "用户注册", "注册接口：学号唯一校验、必填字段校验、创建 user_account（状态 UNVERIFIED）", "后端", "user_account", "UC-01-01", "无", ""),
    (7, "用户注册", "注册页面：学号/昵称/学院/联系方式表单 + 前端校验", "前端", "user_account", "UC-01-01", "无", ""),
    (8, "用户注册", "登录接口：学号+密码校验，签发 JWT Token，记录 last_login_at", "后端", "user_account", "—", "无", ""),
    (9, "用户注册", "登录页面 + token 本地存储 + 请求拦截器自动附加 Authorization 头", "前端", "user_account", "—", "无", ""),

    # -- 校园身份认证 --
    (10, "校园身份认证", "认证申请接口：创建 auth_application，调用 IF-01（模拟）校验学号/姓名/学院/在校状态", "后端", "auth_application", "UC-01-02", "无", ""),
    (11, "校园身份认证", "认证审核逻辑：IF-01 通过→user_account.auth_status=VERIFIED, account_status=ACTIVE；失败→failed_auth_count+1", "后端", "auth_application, user_account", "UC-01-02", "无", ""),
    (12, "校园身份认证", "连续 3 次失败回退逻辑（FR-02-04）：退回 UNVERIFIED，允许重新提交", "后端", "user_account", "UC-01-02", "无", ""),
    (13, "校园身份认证", "认证申请页面 + 认证状态展示（未提交/审核中/已通过/未通过）", "前端", "auth_application", "UC-01-02", "无", ""),

    # -- 个人资料 --
    (14, "个人资料", "个人资料查看/编辑接口（昵称/联系方式/常用交付地点可改，学号/姓名不可改）", "后端", "user_account", "UC-01-03", "无", ""),
    (15, "个人资料", "个人资料页 + 编辑弹窗", "前端", "user_account", "UC-01-03", "无", ""),
    (16, "个人资料", "他人用户主页（展示昵称/学院/认证状态/成交次数/平均评分/违规次数，隐藏学号联系方式）", "前端", "user_account, credit_profile", "UC-01-04", "依赖 D", "信用档案数据由 D 模块提供，需约定 credit_profile 查询接口格式"),

    # -- 信用档案 --
    (17, "信用档案", "信用档案查看接口（本人完整版/他人公开版）", "后端", "credit_profile", "UC-01-04", "依赖 D", "信用档案由 D 模块的评价服务更新，A 仅提供查询接口，需约定数据更新契约"),
    (18, "信用档案", "我的信用档案页面 + 信用摘要组件（复用在商品详情页等）", "前端", "credit_profile", "UC-01-04", "依赖 D", "信用数据来源依赖 D 模块的评价统计"),

    # -- 通知系统 --
    (19, "通知系统", "通知 CRUD 接口：创建通知、查询未读列表、标记已读、按类型/时间筛选", "后端", "notification", "FR-11", "无", ""),
    (20, "通知系统", "通知推送服务（供 B/C/D 模块调用：auditResult/orderUpdate/delivery/reportResult/appealResult）", "后端", "notification", "FR-11", "被 B/C/D 依赖", "提供统一 NotificationService.send() 接口，B/C/D 模块在关键事件触发时调用"),
    (21, "通知系统", "通知列表页面 + 未读小红点标记 + 站内信详情", "前端", "notification", "FR-11", "无", ""),

    # -- 状态变更日志 --
    (22, "审计日志", "状态变更日志记录服务：实体类型/ID/变更前状态/变更后状态/操作人/触发事件", "后端", "state_transition_log", "QA-14", "被 B/C/D 依赖", "提供统一 StateLogService.record() 接口，B/C/D 模块在状态变更时调用"),
    (23, "审计日志", "状态变更历史查询接口（按实体类型+ID 查询完整时间线）", "后端", "state_transition_log", "QA-14", "无", ""),
    (24, "审计日志", "订单/商品状态时间线组件（复用组件供 B/C/D 模块页面嵌入）", "前端", "state_transition_log", "QA-14", "无", ""),
]

# ====== 任务包B ======
PACK_B = [
    # -- 前端基建 --
    (1, "前端基础设施", "Vue 3 + Vite 项目脚手架初始化、目录结构划分（views/components/api/router/store/utils）", "前端", "—", "—", "无", ""),
    (2, "前端基础设施", "集成 UI 组件库（Element Plus / Ant Design Vue）、配置按需导入", "前端", "—", "—", "无", ""),
    (3, "前端基础设施", "Axios 实例封装（baseURL / 超时 / 拦截器统一错误提示 / Token 自动附加）", "前端", "—", "—", "依赖 A", "需要 A 模块的 JWT Token 认证机制与统一响应格式 Result<T>"),
    (4, "前端基础设施", "Vue Router 配置（路由守卫：未认证→/login、已封禁→/appeal-only）、全局 layout（导航栏/页脚）", "前端", "—", "—", "依赖 A", "认证状态和账号状态判断依赖 A 模块的 user_account 状态字段"),
    (5, "前端基础设施", "Pinia 全局状态管理（userStore：当前登录用户信息、通知未读数）", "前端", "—", "—", "依赖 A", "用户信息来自 A 模块认证接口，通知未读数来自 A 模块通知接口"),

    # -- 商品分类 --
    (6, "商品分类", "分类 CRUD 接口 + 初始化数据（教材/电子产品/运动器材/生活用品/票券/其他）", "后端", "category", "UC-01-09", "无", ""),
    (7, "商品分类", "分类导航组件（首页顶部/筛选侧栏）", "前端", "category", "UC-01-09", "无", ""),

    # -- 商品发布 --
    (8, "商品发布", "发布商品接口：标题/分类/成色/价格/描述/交付方式校验 + 违禁关键词检测（BR-01/BR-04）", "后端", "item", "UC-01-05", "依赖 A", "需要验证卖家 user_account.account_status=ACTIVE，校验 BR-15 在售上限"),
    (9, "商品发布", "图片上传接口（模拟对象存储：本地文件存储 + 返回 URL，限制 1-9 张/≤5MB/JPEG-PNG-WebP）", "后端", "item_image", "UC-01-05", "无", ""),
    (10, "商品发布", "发布商品页面：结构化表单 + 图片拖拽上传/预览/排序 + 内联校验", "前端", "item, item_image", "UC-01-05", "依赖 A", "页面底部展示卖家在售商品数及上限（BR-15），数据来自 A 模块"),
    (11, "商品发布", "保存草稿功能：表单数据存入本地或后台，标记 status=DRAFT", "后端/前端", "item", "UC-01-06", "无", ""),

    # -- 商品编辑与上下架 --
    (12, "商品编辑", "编辑商品接口：草稿/已驳回/已上架/已下架状态可编辑，编辑后状态回待审核", "后端", "item", "UC-01-06", "无", ""),
    (13, "商品编辑", "编辑商品页面（回填发布表单）", "前端", "item", "UC-01-06", "无", ""),
    (14, "商品上下架", "上架/下架接口：已上架→已下架（手动）、下架后编辑→重新提交审核", "后端", "item", "UC-01-07", "依赖 A", "状态变更后需调用 A 模块的通知服务发送审核结果通知"),
    (15, "商品上下架", "我的商品列表页：按状态分类 Tab（草稿/待审核/已上架/已下架/已售出/已冻结）+ 操作按钮", "前端", "item", "UC-01-07", "无", ""),

    # -- 商品搜索 --
    (16, "商品搜索", "关键词搜索接口（MySQL FULLTEXT INDEX 全文检索 title+description）+ 分页", "后端", "item", "UC-01-08", "无", ""),
    (17, "商品搜索", "多条件筛选接口：分类/价格区间/成色/交付方式 + 排序（时间倒序/价格升序/价格降序）", "后端", "item", "UC-01-09", "无", ""),
    (18, "商品搜索", "搜索结果仅返回 status=LISTED 商品（FR-04-04），排除其他状态", "后端", "item", "UC-01-08/09", "无", ""),
    (19, "商品搜索", "商品首页（搜索框 + 分类导航 + 热门商品推荐）+ 搜索结果页（筛选侧栏 + 卡片网格 + 分页）", "前端", "item", "UC-01-08/09", "依赖 A", "商品卡片需展示卖家信用摘要组件（来自 A 模块的 credit_profile）"),

    # -- 商品详情 --
    (20, "商品详情", "商品详情接口（基本信息 + 图片列表 + 卖家信息 + 收藏数/咨询数/浏览数）", "后端", "item, item_image, user_account", "—", "依赖 A", "卖家信息来自 A 模块 user_account，信用摘要来自 credit_profile"),
    (21, "商品详情", "商品详情页：轮播图、描述、价格、成色、卖家卡片（信用摘要）、收藏/咨询/购买按钮", "前端", "item, item_image", "—", "依赖 A/C", "卖家信用数据来自 A，购买按钮跳转至 C 模块的下单页面"),

    # -- 收藏 --
    (22, "商品收藏", "收藏/取消收藏接口（唯一约束 user_id+item_id）+ 收藏计数", "后端", "favorite", "UC-01-10", "无", ""),
    (23, "商品收藏", "我的收藏页面（商品列表 + 状态标注：已下架/已售出/已冻结）", "前端", "favorite, item", "UC-01-10", "无", ""),

    # -- 咨询 --
    (24, "商品咨询", "创建咨询会话接口（buyer→seller，关联 item）+ 发送/接收消息接口", "后端", "consultation, consultation_message", "UC-01-11", "依赖 A", "需校验买家/卖家账号状态 ACTIVE"),
    (25, "商品咨询", "咨询消息列表接口（按会话分组，按时间倒序）", "后端", "consultation_message", "UC-01-11", "无", ""),
    (26, "商品咨询", "我的咨询列表页 + 咨询会话详情页（类聊天界面）", "前端", "consultation, consultation_message", "UC-01-11", "无", ""),
    (27, "商品咨询", '消息发送防骚扰提示（FR-05-05）："请勿在未确认身份前进行转账"', "前端", "—", "UC-01-11", "无", ""),
]

# ====== 任务包C ======
PACK_C = [
    # -- 订单创建 --
    (1, "订单创建", "创建订单接口：校验买家已认证且账号正常(BR-06) / 非本人自购(BR-07) / 商品状态为 LISTED(BR-08)", "后端", "order_ticket, item", "UC-01-12", "依赖 A, B", "买家账号信息来自 A(user_account)；商品信息来自 B(item)，需校验商品状态"),
    (2, "订单创建", "下单后联动：商品状态 LISTED→RESERVED（SMI-01-ST-06），锁定其他下单请求（FR-06-03）", "后端", "item", "UC-01-12", "依赖 B", "需调用 B 模块的 itemService.updateStatus() 接口"),
    (3, "订单创建", "订单创建成功后通过 A 模块通知服务发送通知给卖家", "后端", "notification", "UC-01-12", "依赖 A", "调用 A 模块 NotificationService.send() 接口"),
    (4, "订单创建", "下单页面（确认商品信息、价格、选择约定交付时间）+ 提交按钮", "前端", "order_ticket", "UC-01-12", "依赖 B", "商品详情数据来自 B 模块的 item 接口"),
    (5, "订单创建", "不可自购提示、商品已被预订拦截、重复下单幂等处理", "后端", "order_ticket", "UC-01-12", "无", ""),

    # -- 卖家确认 --
    (6, "卖家确认", "卖家接受订单接口：填写约定交付时间/地点，订单状态→PENDING_HANDOVER", "后端", "order_ticket", "UC-01-13", "无", ""),
    (7, "卖家确认", "卖家拒绝订单接口：订单状态→CANCELLED，商品状态恢复 LISTED（SMI-01-ST-08）", "后端", "order_ticket, item", "UC-01-13", "依赖 B", "需调用 B 模块 itemService 恢复商品状态"),
    (8, "卖家确认", "超时未确认自动取消（定时器模拟：BR-10 候选值 24h，订单→CANCELLED，商品恢复 LISTED）", "后端", "order_ticket, item", "UC-01-14", "依赖 B", "超时触发同样需 B 模块恢复商品状态"),
    (9, "卖家确认", "卖家订单确认/拒绝页面 + 约定交付时间地点表单", "前端", "order_ticket", "UC-01-13", "无", ""),

    # -- 买家取消 --
    (10, "买家取消", "买家在卖家确认前主动取消订单接口：订单→CANCELLED，商品恢复 LISTED", "后端", "order_ticket, item", "UC-01-14", "依赖 B", "需 B 模块恢复商品状态"),
    (11, "买家取消", "取消订单原因记录（选填）", "后端", "order_ticket", "UC-01-14", "无", ""),

    # -- 交付登记 --
    (12, "交付登记", "卖家登记交付记录接口：实际交付时间/地点/方式 + 上传 1-3 张凭证图片", "后端", "handover_record, handover_evidence", "UC-01-15", "无", ""),
    (13, "交付登记", "登记交付后通过 A 模块发送通知给买家", "后端", "notification", "UC-01-15", "依赖 A", "调用 A 模块 NotificationService.send()"),
    (14, "交付登记", "交付登记页面（时间/地点/方式/凭证上传）", "前端", "handover_record, handover_evidence", "UC-01-15", "无", ""),

    # -- 确认收货 --
    (15, "确认收货", "买家确认收货接口：校验存在交付记录→订单 COMPLETED，商品 RESERVED→SOLD（SMI-01-ST-09）", "后端", "order_ticket, item, handover_record", "UC-01-16", "依赖 B", "需 B 模块将商品状态置为 SOLD"),
    (16, "确认收货", "确认收货后联动：开启评价入口（通知 A 模块更新信用档案计数 + 通知 D 模块可评价）", "后端", "credit_profile, review", "UC-01-16", "依赖 A, D", "通知 A 更新 credit_profile.total_transactions，通知 D 开启评价窗口"),
    (17, "确认收货", "确认收货幂等处理（FR-07-07）：重复点击只产生一次状态变更", "后端", "order_ticket", "UC-01-16", "无", ""),
    (18, "确认收货", "确认收货页面（展示交付记录详情 + 确认/发起退货按钮）", "前端", "handover_record", "UC-01-16", "无", ""),

    # -- 退货 --
    (19, "退货申请", "买家发起退货接口：填写理由，订单状态→RETURNING", "后端", "return_request, order_ticket", "UC-01-16", "无", ""),
    (20, "退货申请", "卖家响应退货接口：接受→取消交易（订单 CANCELLED，商品恢复 LISTED）；拒绝→纠纷中（DISPUTING）", "后端", "return_request, dispute_ticket, order_ticket, item", "UC-01-16", "依赖 B", "接受退货需恢复商品状态 LISTED"),
    (21, "退货申请", "退货申请/响应页面", "前端", "return_request", "UC-01-16", "无", ""),

    # -- 纠纷 --
    (22, "纠纷工单", "纠纷工单生成（卖家拒绝退货后自动创建），设置状态 OPEN", "后端", "dispute_ticket", "UC-01-16", "无", ""),
    (23, "纠纷工单", "管理员结案接口：填写结案结论，置为 RESOLVED，订单状态调整", "后端", "dispute_ticket, order_ticket", "UC-01-16", "无", ""),
    (24, "纠纷工单", "纠纷工单管理页面（管理员工作台）", "前端", "dispute_ticket", "UC-01-16", "无", ""),

    # -- 订单查询 --
    (25, "订单查询", "订单列表查询接口（按买家/卖家/状态/时间/关键词搜索）+ 订单详情接口", "后端", "order_ticket", "UC-01-17", "无", ""),
    (26, "订单查询", "我买到的 / 我卖出的列表页（按状态 Tab 分类）+ 订单详情页（状态时间线组件）", "前端", "order_ticket", "UC-01-17", "依赖 A", "状态时间线组件由 A 模块提供"),
]

# ====== 任务包D ======
PACK_D = [
    # -- 评价系统 --
    (1, "双向评价", "评价创建接口：订单 COMPLETED 后 7×24h 窗口内可评，评分 1-5 整数 + 文字 ≤500 字 + 匿名选填", "后端", "review", "UC-01-18", "依赖 C", "评价入口依赖 C 模块订单状态 COMPLETED；需约定 order_ticket.id 查询接口"),
    (2, "双向评价", "评价后自动更新信用档案（好评/差评计数、avg_rating 重新计算、成交次数+1）", "后端", "credit_profile", "UC-01-18", "依赖 A", "调用 A 模块 creditProfileService.updateAfterReview() 接口"),
    (3, "双向评价", "评价窗口届满自动关闭（定时器检查创建时间 > 7 天）", "后端", "review", "UC-01-18", "无", ""),
    (4, "双向评价", "评价不可修改/删除（FR-08-05），违规评价通过举报渠道处理", "后端", "review", "UC-01-18", "无", ""),
    (5, "双向评价", "评价页面（评分星星组件 + 文本框 + 匿名勾选）+ 我的评价页面", "前端", "review", "UC-01-18", "依赖 C", "需要 C 模块订单 ID 和商品信息来展示评价上下文"),

    # -- 商品审核 --
    (6, "商品审核", "商品审核列表接口：待审核商品队列（status=PENDING_REVIEW），领取审核人", "后端", "item, audit_record", "UC-01-21", "依赖 B", "商品数据来自 B 模块 item，审核后需更新 item.status"),
    (7, "商品审核", "商品审核操作接口：通过（APPROVED→LISTED）/ 驳回（REJECTED + 驳回理由必填）", "后端", "item, audit_record", "UC-01-21", "依赖 A, B", "通过需通知 A 模块发送通知给卖家；驳回需更新 B 模块商品状态"),
    (8, "商品审核", "审核记录写入 audit_record + 商品状态变更触发 state_transition_log", "后端", "audit_record, state_transition_log", "UC-01-21", "依赖 A", "状态日志调用 A 模块 StateLogService.record()"),
    (9, "商品审核", "商品审核工作台页面（待审核列表 + 商品详情预览 + 通过/驳回操作面板）", "前端", "item, audit_record", "UC-01-21", "依赖 B", "商品详情展示需要 B 模块的 item 数据"),

    # -- 举报系统 --
    (10, "举报系统", "举报提交接口：5 种类型/描述/证据上传 + BR-11 认证校验 + BR-12 24h 重复举报拦截", "后端", "report_ticket, report_evidence", "UC-01-19", "依赖 A", "需校验举报人 user_account 账号状态 ACTIVE"),
    (11, "举报系统", "举报单生成后通知被举报人（隐藏举报人身份 FR-09-03）+ 放入审核员队列", "后端", "notification", "UC-01-19", "依赖 A", "通知调用 A 模块 NotificationService.send()"),
    (12, "举报系统", "举报页面（类型选择/描述/证据上传）+ 我的举报列表", "前端", "report_ticket", "UC-01-19", "无", ""),

    # -- 举报处理 --
    (13, "举报处理", "举报受理列表接口：待受理/核实中举报，审核员领取", "后端", "report_ticket", "UC-01-22", "无", ""),
    (14, "举报处理", "举报初核接口：认定违规→走处置流程 / 不构成违规→置 DISMISSED", "后端", "report_ticket", "UC-01-22", "无", ""),
    (15, "举报处理", "举报处理工作台页面（待受理列表 + 举报详情/证据 + 初核操作面板）", "前端", "report_ticket", "UC-01-22", "依赖 B", "举报关联的商品信息来自 B 模块 item"),

    # -- 处置系统 --
    (16, "违规处置", "处置执行接口：按 BR-13 自动建议等级（1-4级），管理员确认后执行+强制填写依据条目", "后端", "sanction_record, item, user_account", "UC-01-23", "依赖 A, B", "下架/冻结需更新 B 模块 item.status；限权/封禁需更新 A 模块 user_account.account_status"),
    (17, "违规处置", "处置类型联动：WARNING→仅记录；DELIST_ITEM→商品下架；FREEZE_ITEM→冻结；RESTRICT_ACCOUNT→限权；BAN_ACCOUNT→封禁", "后端", "sanction_record, item, user_account", "UC-01-23", "依赖 A, B", "多种联动需 A 模块 userAccountService.updateStatus() 和 B 模块 itemService.updateStatus()"),
    (18, "违规处置", "处置后发送通知给被处置人 + 写入处置留痕 + 举报单状态→DISPATCHED", "后端", "notification, state_transition_log", "UC-01-23", "依赖 A", "通知和状态日志均调用 A 模块服务"),
    (19, "违规处置", "处置执行页面（系统建议等级 + 管理员确认 + 依据条目填写 + 起止期限）", "前端", "sanction_record", "UC-01-23", "依赖 A, B", "页面需展示被处置用户/商品信息"),

    # -- 申诉系统 --
    (20, "申诉系统", "申诉提交接口：被处置人 7 日内可申诉（BR-14），逾期拒绝", "后端", "appeal", "UC-01-20", "依赖 A", "需校验处置记录存在且未逾期"),
    (21, "申诉系统", "申诉复核接口：维持处置 / 改判（撤销或减轻），改判后同步恢复商品/账号状态", "后端", "appeal, sanction_record, item, user_account", "UC-01-20", "依赖 A, B", "改判需恢复 A/B 模块的商品/账号状态"),
    (22, "申诉系统", "申诉提交页面（被处置人）+ 申诉管理页面（管理员工作台）", "前端", "appeal", "UC-01-20", "无", ""),

    # -- 统计看板 --
    (23, "统计看板", "统计指标定时汇总服务（模拟定时器：汇总商品/订单/治理/用户 4 类指标）", "后端", "statistics_metric", "UC-01-24", "依赖 A, B, C", "商品数据来自 B、订单来自 C、用户来自 A、治理来自 D，需各模块提供统计查询接口"),
    (24, "统计看板", "商品统计：发布量/上架量/成交量/在售量（按日/周/月+分类维度）", "后端", "statistics_metric", "UC-01-24", "依赖 B", "商品统计数据来自 B 模块的 item 查询"),
    (25, "统计看板", "交易统计：订单创建量/完成量/取消量/纠纷量 + 转化率", "后端", "statistics_metric", "UC-01-24", "依赖 C", "交易统计数据来自 C 模块的 order_ticket 查询"),
    (26, "统计看板", "治理统计：举报量/受理量/违规量/处置量/申诉量/改判量", "后端", "statistics_metric", "UC-01-24", "无", "治理数据来自 D 模块自身的 report/sanction/appeal"),
    (27, "统计看板", "用户统计：注册量/认证量/日活跃/周活跃/限权数/封禁数", "后端", "statistics_metric", "UC-01-24", "依赖 A", "用户统计数据来自 A 模块的 user_account 查询"),
    (28, "统计看板", "统计看板页面（ECharts 图表：折线图/柱状图/饼图 + 指标卡片 + 时间筛选 + CSV 导出）", "前端", "statistics_metric", "UC-01-24", "依赖 A, B, C", "数据来源依赖所有模块的统计接口"),
]


def make_sheet(ws, title, data, pack_label):
    """填充一个工作包 sheet"""
    # 标题行
    ws.merge_cells(start_row=1, start_column=1, end_row=1, end_column=8)
    title_cell = ws.cell(row=1, column=1, value=f"📦 {title}")
    title_cell.font = Font(name="微软雅黑", bold=True, size=14, color="1F3864")
    title_cell.alignment = Alignment(horizontal="left", vertical="center")
    ws.row_dimensions[1].height = 32

    # 表头
    for col_idx, header in enumerate(HEADERS, 1):
        cell = ws.cell(row=2, column=col_idx, value=header)
        cell.font = HEADER_FONT
        cell.fill = HEADER_FILL
        cell.alignment = HEADER_ALIGN
        cell.border = THIN_BORDER
    ws.row_dimensions[2].height = 28

    # 数据行
    for row_idx, row_data in enumerate(data, 3):
        seq, category, task, side, tables, usecases, dep, dep_desc = row_data
        values = [seq, category, task, side, tables, usecases, dep, dep_desc]
        for col_idx, val in enumerate(values, 1):
            cell = ws.cell(row=row_idx, column=col_idx, value=val)
            cell.font = BODY_FONT
            cell.border = THIN_BORDER
            if col_idx in (1, 4, 7):
                cell.alignment = CENTER_ALIGN
            else:
                cell.alignment = BODY_ALIGN

            # 依赖关系列高亮（黄色）
            if col_idx == 7 and val and val != "无":
                cell.fill = DEP_FILL
            # 依赖说明列高亮
            if col_idx == 8 and dep_desc:
                cell.fill = DEP_FILL

        ws.row_dimensions[row_idx].height = 36 if not dep_desc else 44

    # 设置列宽
    for col_idx, width in enumerate(COL_WIDTHS, 1):
        ws.column_dimensions[get_column_letter(col_idx)].width = width

    # 冻结窗格（表头）
    ws.freeze_panes = "A3"

    # 自动筛选
    ws.auto_filter.ref = f"A2:H{2 + len(data)}"


def main():
    wb = Workbook()

    # Sheet 1: 任务包A
    ws_a = wb.active
    ws_a.title = "任务包A-账号与信用"
    make_sheet(ws_a, "任务包A —— 账号与信用 + 通知系统", PACK_A, "A")

    # Sheet 2: 任务包B
    ws_b = wb.create_sheet("任务包B-商品与检索")
    make_sheet(ws_b, "任务包B —— 商品与检索", PACK_B, "B")

    # Sheet 3: 任务包C
    ws_c = wb.create_sheet("任务包C-交易与交付")
    make_sheet(ws_c, "任务包C —— 交易与交付", PACK_C, "C")

    # Sheet 4: 任务包D
    ws_d = wb.create_sheet("任务包D-评价与治理")
    make_sheet(ws_d, "任务包D —— 评价与治理 + 统计看板", PACK_D, "D")

    output_path = r"C:\Users\mill\Desktop\software\404error\404error-工作包分工明细.xlsx"
    wb.save(output_path)
    print(f"Excel 已生成: {output_path}")


if __name__ == "__main__":
    main()