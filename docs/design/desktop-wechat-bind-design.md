# 桌面端微信扫码绑定设计（第 1 期）

> 状态：**已实现**（代码完成，真机扫码待手工验）（2026-08-02）  
> 前置：`docs/design/desktop-main-shell-design.md`、`docs/design/desktop-agent-design.md`  
> 总目标拆分：身份绑定（本期）→ 历史同步 → 双向消息（后续）  
> 搁置：主界面「长期记忆」栏目（等真实微信用户身份落地后再做）

## 1. 目标

让桌面客户端通过「扫码 + 向 ClawBot 发送绑定口令」绑定到**微信 ClawBot 用户**（`from_user_id`），并**记住登录**；之后桌面聊天以该微信用户身份调用 Agent。

本期**不做**历史同步、微信↔桌面互推、长期记忆管理 UI。

## 2. 已确认决策

| 项 | 选择 |
|----|------|
| 总目标 | 身份绑定 + 历史同步 + 双向通道；**本期只做身份绑定** |
| 绑定形态 | 桌面出示绑定二维码 → 微信扫开 H5 说明 → 用户在 ClawBot 发送 `绑定 <ticket>` |
| 登录保持 | 本地持久化 `desktopToken`；支持退出后重新绑定 |
| 未登录聊天 | **必须先绑定再聊** |
| 为何多一步发消息 | 仅打开 H5 无法得到 iLink `from_user_id`；必须经机器人收消息确认身份 |

## 3. 用户流程（白话）

1. 打开桌面软件 → 未登录则显示绑定二维码与状态文案。  
2. 手机微信扫码 → 打开说明页：请打开 ClawBot，发送 `绑定 xxxx`（可复制）。  
3. 用户在微信对机器人发出该句 → 桌面轮询到成功 → 显示已登录。  
4. 重启桌面仍保持登录；侧栏可「退出绑定」。

## 4. 架构与数据流

```text
Desktop                     Backend                      WeChat ClawBot
  |-- POST /bind/session --> create ticket + QR URL
  |-- poll GET /bind/status
  |                         <-- H5 GET /bind/page?t=ticket
  |                         User sends "绑定 ticket" ------>|
  |                         Handler confirms ticket <-------|
  |-- poll → desktopToken
  |-- chat with Authorization: Bearer desktopToken
                            resolve → wechat userId → AgentDispatcher
```

### 4.1 身份模型

| 概念 | 说明 |
|------|------|
| `ticket` | 短时一次性绑定码（如 8 位），TTL 约 5～10 分钟 |
| `desktopToken` | 绑定成功后颁发的长期凭证（随机串），服务端映射到 `wechatUserId` |
| `wechatUserId` | 即 iLink `from_user_id`，与微信侧 Agent `userId` 一致 |
| 会话 `sessionId` | 桌面本地多会话仍可保留；**后端记忆/Skill 主键改为 wechatUserId** |

### 4.2 API（草案）

| 方法 | 路径 | 作用 |
|------|------|------|
| POST | `/api/desktop/bind/session` | 创建 ticket；返回 `{ ticket, bindPageUrl, expiresAt }` |
| GET | `/api/desktop/bind/status?ticket=` | `pending` / `confirmed`；confirmed 时返回 `desktopToken`、打码 userId |
| GET | `/bind` 或 `/api/desktop/bind/page?ticket=` | 手机端 H5 说明页（可复制绑定指令） |
| POST | `/api/desktop/bind/logout` | 可选：吊销当前 token |
| GET | `/api/desktop/bind/me` | 校验 token，返回绑定摘要 |

聊天：`DesktopChatRequest` 增加或改用 Header `Authorization: Bearer <desktopToken>`（或 body 字段）；**无有效 token 则拒绝聊天**。

配置：`desktop.bind.public-base-url`（手机可访问的后端根地址，如 `http://192.168.1.10:8080`），用于拼二维码 URL。**勿仅用 localhost。**

### 4.3 机器人侧

- 新 Handler（靠前 `@Order`）：匹配 `绑定` + ticket（大小写/空格宽松）。  
- 命中：`BindTicketStore.confirm(ticket, fromUserId)`；回复「绑定成功，请回到桌面」。  
- 无效/过期 ticket：友好提示。

### 4.4 存储（一期）

- `BindTicketStore`：内存或 Redis，ticket → status / wechatUserId / expire。  
- `DesktopAuthStore`：desktopToken → wechatUserId，落盘 `data/desktop-auth/tokens.json`（重启不丢）。  

- 桌面：`localStorage` 存 `desktopToken`（及展示用打码 id）。

### 4.5 前端

- `BindGate` / 登录页：二维码（可用后端返回 URL + 前端或已有 ZXing 出图；或后端直接返回 PNG）。  
- `HomeShell`：未登录只显示绑定页；已登录显示现有主界面 + 侧栏退出。  
- 快捷聊天窗：同样校验登录（无 token 提示去主界面绑定）。

## 5. 模块落点（符合架构规范）

| 层 | 落点 |
|----|------|
| 接入 | `controller`：bind API + H5；桌面聊天鉴权 |
| 领域服务 | `desktop/`：`DesktopBindService`、`DesktopAuthService` |
| Handler | `agent/handler/impl/DesktopBindHandler`（或等价命名） |
| Store | `agent/memory` 或 `desktop` 包内 Store（ticket / token） |
| 前端 | `desktop-app`：Bind 页、token 持久化、请求带 token |

第三方 iLink 扫码登录（`/qr` Bot 上线）**不复用**为本功能；那是 Bot 运营者登录，不是终端用户绑定。

## 6. 验收标准

1. 未登录桌面显示绑定二维码。  
2. 手机微信能打开说明页（依赖 `public-base-url` 可达）。  
3. ClawBot 收到正确「绑定 xxxx」后桌面变为已登录。  
4. 重启桌面保持登录；退出后需重新绑定。  
5. 登录后桌面聊天的后端 `userId` 为该微信用户 id。

## 7. 风险

| 风险 | 缓解 |
|------|------|
| 手机访问不到 localhost | 强制配置局域网 IP / 内网穿透；README 写清 |
| Ticket 被猜中 | 足够熵 + TTL + 一次性 |
| Token 泄露 | HTTPS（生产）；一期局域网可接受；支持退出吊销 |
| 用户发错会话 | 说明页写清「发给本 ClawBot」 |

## 8. 后续期（非本期）

- **第 2 期**：历史同步（短期 Redis 对话按 wechatUserId 拉取到桌面）。  
- **第 3 期**：双向通道（桌面消息进微信；微信来消息推桌面）。  
- **长期记忆栏目**：挂 wechatUserId 后恢复。
