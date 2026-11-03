# 拾光校园前端

Vue 3.5 + Element Plus 2.8 + Vite 5.4 的校园二手市场首版界面。页面覆盖集市搜索与筛选、商品详情、登录/注册、发布闲置、收藏、消息、订单、个人中心和管理员审核工作台。

## 本地运行

```bash
pnpm install
pnpm dev
pnpm build
```

默认 API 前缀是 `/api`，可通过 `VITE_API_BASE` 改成后端地址，例如 `VITE_API_BASE=http://localhost:8080/api pnpm dev`。后端不可用时，首页、收藏、发布、订单和登录仍可使用本地演示数据，方便先体验交互。

## API 假设

后端统一返回 `{ code, message, data }`，成功时 `code: 0`，使用 `Authorization: Bearer <token>`。前端客户端目前调用：

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| POST | `/auth/login` | 登录，返回 `{ token, user }` |
| POST | `/auth/register` | 注册 |
| GET | `/items` | 商品列表，支持 `q/category` 查询参数 |
| GET | `/items/:id` | 商品详情 |
| POST/DELETE | `/items/:id/favorite` | 收藏/取消收藏 |
| POST | `/items` | 发布商品，初始状态应为 `PENDING_REVIEW` |
| GET | `/orders` | 当前用户订单 |
| POST | `/orders` | 创建订单，body 为 `{ itemId, agreedDeliveryTime, agreedDeliveryPlace }` |
| GET | `/messages` | 会话列表 |
| GET | `/admin/items/pending` | 管理端待审核商品 |
| POST | `/admin/items/:id/audit` | 审核商品，body 为 `{ approved, rejectReason }` |

列表接口可以直接返回数组，也可以将数组放在 `data` 中。若后端采用不同字段命名，在 `src/api/client.js` 统一映射即可，页面组件已经将演示数据和远端数据解耦。

