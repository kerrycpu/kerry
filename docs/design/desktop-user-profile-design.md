# 桌面端个人资料编辑设计

> 状态：**已实现**（2026-08-03）  
> 前置：`docs/design/desktop-wechat-bind-design.md`、`docs/design/desktop-main-shell-design.md`

## 1. 目标

绑定微信后，用户可在桌面端编辑**显示名**与**头像**。资料按 `wechatUserId` 持久化在后端；侧栏、主窗气泡、浮窗气泡共用。

## 2. 已确认决策

| 项 | 选择 |
|----|------|
| 存储 | 后端落盘（`data/desktop-profiles/`），按微信用户 ID |
| 展示范围 | 侧栏 + 主窗气泡 + 浮窗气泡 |
| 可编辑字段 | 显示名、头像 |
| 退出绑定 | 吊销 `desktopToken`；服务端资料保留 |
| 不改微信侧昵称/头像 | 仅桌面展示 |

## 3. 用户流程

1. 点击侧栏左下角用户区 → 右侧切换为个人资料页。  
2. 改显示名 / 选头像 → 保存。  
3. 返回继续聊天；侧栏与气泡立即刷新。  
4. 资料页可「退出绑定」。

## 4. 存储

| 路径 | 内容 |
|------|------|
| `data/desktop-profiles/profiles.json` | `wechatUserId → { displayName, avatarFileName, updatedAt }` |
| `data/desktop-profiles/avatars/<file>` | 头像二进制（JPEG） |

`desktopToken` 落盘 `data/desktop-auth/tokens.json`（与资料解耦）；资料按用户 ID 落盘。

## 5. API

均需 `Authorization: Bearer <desktopToken>`（除未绑定场景）。

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/desktop/bind/me` | 扩展：`displayName`、`hasAvatar`、`wechatUserIdMasked` |
| POST | `/api/desktop/profile` | body：`displayName?`、`avatarBase64?`、`clearAvatar?`（用 POST 避免 PUT CORS 预检失败） |
| GET | `/api/desktop/profile/avatar` | 头像字节；无头像 404 |

约束：显示名 1–32 字符（trim）；头像 jpeg/png/webp，解码后约 ≤1MB。

## 6. 前端

- `desktopProfile.ts`：拉取 me、更新资料、本地缓存 + `storage` 同步 home/float  
- `ProfilePane.tsx`：编辑 UI  
- `HomeShell`：`view: chat | profile`；用户区可点  
- `App`：用户气泡用自定义头像

## 7. 边界

- 不做长期记忆 UI 联动  
- 未绑定仍走 BindGate  
- 后端换机需一并迁移 `data/desktop-profiles/`
