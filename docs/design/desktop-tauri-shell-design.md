# 桌面窗口（Tauri 壳）设计

> 状态：已确认  
> 分支：`feature/desktop-agent`  
> 前置：Phase B 浏览器聊天页 + `/api/desktop/chat/stream`

---

## 1. 目标（大白话）

把现有网页聊天变成 Windows 桌面窗口。  
用法：先手动开 Java 后端，再开桌面窗口，在窗口里流式聊天。

## 2. 范围

### 做

- 在 `desktop-app/` 增加 Tauri 壳（`src-tauri/`）
- 开发命令：`npm run tauri:dev` 弹出桌面窗口
- 复用现有 React 聊天 UI 与 NDJSON 流式接口
- 后端地址默认 `http://127.0.0.1:8080`
- 后端未启动时，界面给出明确错误提示

### 不做

- 不自动启动 / 关闭 Java 后端
- 不做语音、文件上传下载
- 不打 Windows 安装包 / 独立 exe 分发（后续再做）

## 3. 结构

```
desktop-app/
  src/                 # 现有 Vite + React 聊天页
  src-tauri/           # 新增：Tauri 桌面壳
  package.json         # 增加 tauri 依赖与 scripts
```

## 4. 运行方式

1. 终端 A：`mvn -pl claw-app -am spring-boot:run`（8080）

2. 终端 B：`cd desktop-app && npm run tauri:dev`
3. 弹出窗口，输入消息验证流式回复

## 5. 技术要点

- Tauri 2.x（与当前 Vite 6 / React 19 配套）
- 窗口加载本地前端；API 直连 `127.0.0.1:8080`（或沿用可配置的 `VITE_API_BASE_URL`）
- CORS：后端已放行 localhost / tauri 来源（`DesktopCorsConfig`）
- 环境：Node.js、Rust（`cargo`）、Windows WebView2

## 6. 验收

- [ ] `tauri:dev` 能打开桌面窗口（不是浏览器标签页）
- [ ] 后端已启动时，发送「你好」能看到流式文字
- [ ] 后端未启动时，有可读错误提示，而不是空白卡死
