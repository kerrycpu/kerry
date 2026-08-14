# 简历 PDF 中文字体

`ResumePdfRenderer` 渲染 `classic-single` 时需要可嵌入的中文字体（openhtmltopdf 内置拉丁字体不含 CJK）。

另会注册系统 Arial/Calibri 等西文字体画电话、日期里的 ASCII 数字；仅用黑体时数字经常显示成空白（`6k-8k` 变成 `k-k`）。

## 推荐放置（生产 / CI）

将 **Noto Sans SC**（或思源黑体）的 TrueType / OpenType 文件放入本目录，例如：

- `NotoSansSC-Regular.ttf`
- 或 `NotoSansSC-Regular.otf`（若引擎支持；优先 `.ttf`）

下载建议：

1. 优先下到 **D 盘**工具目录（如 `D:\dev\fonts\`），再拷贝到本目录。
2. 官方来源示例：[Google Fonts — Noto Sans SC](https://fonts.google.com/noto/specimen/Noto+Sans+SC) 或 [Adobe Source Han Sans](https://github.com/adobe-fonts/source-han-sans)。
3. **不要**把上百 MB 的全集字体强行提交进 git；可只放子集 Regular，或用 Git LFS / 构建时下载。

文件名匹配（任选其一即被 classpath 优先加载）：

- `NotoSansSC-Regular.ttf` / `.otf`
- `NotoSansSC.ttf` / `.otf`
- `SourceHanSansSC-Regular.ttf` / `.otf`
- `*.ttf` / `*.otf`（本目录下任意单个字体文件）

## 开发机回退

若 classpath 无字体，渲染器会依次尝试系统字体：

| 路径 | 说明 |
|------|------|
| `C:\Windows\Fonts\simhei.ttf` | 黑体（单文件 TTF，优先） |
| `C:\Windows\Fonts\msyh.ttc` | 微软雅黑 |
| `C:\Windows\Fonts\simsun.ttc` | 宋体 |
| `/usr/share/fonts/...` 常见 Noto/文泉驿路径 | Linux |

单测在无 classpath 字体时依赖上述系统字体；CI 若无 Windows 字体，请放入本目录的 NotoSansSC。
