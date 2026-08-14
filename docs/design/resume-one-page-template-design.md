# 一页简历模板生成（Resume One-Page）设计

> 状态：**一期已落地**（2026-08-13）  
> 决策：结果 1 — **预设模板填内容**，不追求还原原 PDF 像素级版式  
> **一期拍板**：① **1 套**单栏模板；② 引入依赖做 **HTML→PDF**；③ **独立 Resume Workflow**（Router 可识别）  
> 关联：`agent-capability-workflow-design.md`、`架构规范.md`；实现计划见 `docs/superpowers/plans/2026-08-13-resume-one-page-template.md`  
> 动机：用户上传 PDF 简历（常为两页/过宽），希望压成**一页且像简历**；现有 `file_read`→纯文本→`file_write`（UTF-8 假后缀）链路无法保版式，也不应假装生成 Word/PDF。

---

## 1. 目标与非目标

### 1.1 目标（一期）

1. 用户可：**上传旧简历 PDF**，或**口头/文字提供经历**，要求生成一页简历。  
2. 系统使用**预先设计好的 1 套印刷风单栏模板**填入内容，导出**真 PDF**并回传桌面端/微信文件通道。  
3. AI 负责：抽取/整理/按「一页」目标精简内容；**不负责**从零发明版式。  
4. 成品观感：一看就是简历（分区、紧凑、A4），不是网页文章/AI 仪表盘风。  
5. 明确能力边界话术：这是「套模板出新简历」，不是「原 PDF 挤成一页且长相不变」。

### 1.2 非目标（一期）

- 像素级还原用户原 PDF 的栏宽、装饰图、复杂背景（结果 2）。  
- 通用「改任意 PDF 保版式」编辑器。  
- 扫描件 OCR 精排（不做版式还原；文本层丢数字时会按页识图抄写电话/日期）。  
- 用 `file_write` 写假 `.docx` / `.pdf` 后缀。  
- 多模板商城、在线拖拽编辑器（二期）。

---

## 2. 用户可感知流程

```text
用户：发 PDF +「帮我压成一页简历」
  或：直接说经历，要求按模板出一页简历
        │
        ▼
Master 判定进入 **Resume Workflow**
        │
        ├─ 本轮若已粘贴完整简历正文 → 以粘贴为准（忽略仍挂着的旧 PDF）
        ├─ 否则有文件 → 解析器抽文本（复用 FileExtractionService）
        ├─ 若是 PDF 且文本层数字过少 → 前两页光栅化为 JPEG，走视觉模型抄写电话/日期
        ├─ LLM → ResumeContent JSON（结构化 + 按一页目标精简，可一轮完成）
        ├─ 固定模板 classic-single（一期仅一套）
        ├─ HTML→PDF 渲染引擎 → 真 PDF 字节
        └─ 外发文件 → 桌面下载 / 微信发文件
```

可选交互（一期最小集）：

- 默认直接出 PDF + 一句说明（模板重排、非原版式；若做了精简可简述）。  
- 若内容仍超一页：自动再精简一轮；仍超则文字提示用户删模块。

---

## 3. 模板约定（观感把握）

### 3.1 一期模板数量

- **仅一套：`classic-single`** — 校招实习单栏（姓名顶栏 → 教育背景含证书荣誉 → 专业技能 → 实习/工作 → 项目 → 自我评价）。  
- 第二套（双栏等）留二期。

样式：**A4、一页、印刷风** — 窄边距、紧凑行距、分区小标题 + 色条/细线；**禁止**大卡片、渐变紫、圆角按钮、仪表盘布局。

### 3.2 内容 JSON（示意）

版式对齐常见中文招聘简历：大姓名、联系方式一行、状态行（如「在读 | 南京 | Java | 5k-7k」）、蓝色圆形图标分区、日期右对齐。实习走 `internships`，正式工作走 `experience`。

```json
{
  "basics": {
    "name": "",
    "phone": "",
    "email": "",
    "city": "",
    "tagline": "",
    "summary": ""
  },
  "education": [{ "school": "", "degree": "", "major": "", "college": "", "city": "", "time": "", "bullets": [""] }],
  "internships": [{ "company": "", "title": "", "location": "", "time": "", "bullets": [""] }],
  "experience": [{ "company": "", "title": "", "location": "", "time": "", "bullets": [""] }],
  "projects": [{ "name": "", "time": "", "bullets": [""] }],
  "skills": [""],
  "certificates": [""],
  "languages": [""],
  "hobbies": [""],
  "awards": [""]
}
```

模板只绑定这些字段；原稿里没有的装饰用模板自带图标，不搬运原 PDF 插画。抽取时尽量保留原文用词，不要改写成另一份经历。

### 3.3 头像（一期）

- **一期不做头像**；二期再考虑另传头像嵌入。

---

## 4. 在架构中的位置

按规范：这是**强步骤、要出合规产物**的流程 → **独立 Resume Workflow**（已拍板）。

一期形态：

| 层 | 职责 |
|----|------|
| Master / Router | `ResumeRouteContributor` 识别「做/优化/压一页简历」→ `AgentRoute.RESUME` |
| `ResumeWorkflowExecutor`（`claw-domain`） | 抽结构 → 精简 → 渲染 PDF → 直接 `sendFile`；粘贴正文优先于旧文件；PDF 文本层数字过少时光栅化前两页走视觉抽取 |
| `claw-infra` | `ResumePdfRenderer`（openhtmltopdf）+ `classic-single` HTML/CSS + 中文字体；禁止 Handler 直调 |
| 文件读入 | Workflow 内调 `FileExtractionService`；有 pending 文件则用之，否则用用户文字 |

**禁止**：让 LLM 通过 `file_write` 生成 `.pdf`/`.docx` 文件名冒充二进制。

同步小改（建议同一迭代或紧随其后）：

- `file_write`：白名单后缀（`.txt` `.md` `.csv` `.json` 等）；拒绝 `.pdf` `.docx`；成功后可 `disableAfterFirstSuccess`。  
- Prompt：说明「一页简历请走简历能力；file_write 只能发纯文本附件」。

---

## 5. 渲染技术选型（一期）

| 方案 | 说明 | 一期建议 |
|------|------|----------|
| HTML 模板 + 打印转 PDF | 已拍板：引入 **openhtmltopdf**（基于已有 PDFBox） | **一期采用** |
| Word 模板 + POI 填再转 PDF | 备选，本期不用 | — |
| 纯 POI 画 docx | 不优先 | — |

约束：依赖放 `claw-infra`；模板 `classpath:resume/templates/classic-single.html`；字体 `classpath:resume/fonts/`（如 Noto Sans SC，下载优先放到 D 盘工具链后再拷入仓库或本地 path）。  
中文字体必须可嵌入，单测断言 PDF 非空且页数可测。

「是否一页」检测：渲染后用 PDFBox 读页数；`>1` 则触发再精简或收紧 CSS（一期先再精简内容）。

---

## 6. 验收标准

1. 上传一份两页文字型 PDF 简历 +「压成一页」→ 收到 **真 PDF**，用阅读器打开为 **1 页**，分区像简历。  
2. 不上传文件，文字描述经历 + 「按模板做一页简历」→ 同样出 PDF。  
3. 打开文件不是空白、不是乱码假 docx。  
4. 用户问「能不能和我原来那份长得一模一样」→ 回复说明：当前是模板重排，不保证原版式。  
5. 普通「导出一段 md」仍可走 `file_write`，不被简历流程劫持。

---

## 7. 风险与边界

| 风险 | 缓解 |
|------|------|
| 内容太多压不成一页 | LLM 强制精简 bullets；超页再跑一轮；仍超则提示用户删模块 |
| 抽结构不准 | JSON schema + 校验；失败则追问缺项 |
| 中文 PDF 字体 | 内置字体；渲染测试用例 |
| 与 file_write 冲突 | 后缀白名单 + Prompt 分流 |
| 扫描件 / 文本层丢数字 | 文本层 ASCII 数字 &lt; 8 时将前两页打成 JPEG，走视觉模型抄写电话、邮箱、日期、薪资 |

---

## 8. 分期

| 期 | 范围 |
|----|------|
| **一期** | 1 套模板 + 上传PDF/纯文本 → 结构 JSON → 精简 → 真 PDF 外发；file_write 约束 |
| 二期 | 第二套模板、头像、桌面预览选模板、页数可视化对比 |
| 三期 | 若仍要「像原件」再评估外部保版式服务（结果 2），与本能力并列而非替代 |

---

## 9. 已确认决策（2026-08-13）

- [x] 一期模板：**1 套**（`classic-single`）  
- [x] 渲染：**HTML→PDF**，引入 openhtmltopdf  
- [x] 入口：**独立 Resume Workflow** + Router  

实现前无需再确认上述三项；实现计划见 `docs/superpowers/plans/2026-08-13-resume-one-page-template.md`。
