# 发票验真/发票助手 设计文档

## 1. 背景与目标

用户通过微信发送发票图片，AI 助手使用百度 OCR 增值税发票识别接口提取结构化字段，并进行本地格式校验，返回发票信息和验证结果。

### 1.1 支持的流程

```
方式A: [发票图片] → "帮我查一下真假"
方式B: "帮我查一下真假" → [发票图片]
```

系统通过 `PendingImage` + 图片 bytes 缓存自动处理两种时序。

### 1.2 功能范围（两期）

| 期数 | 功能 | 依赖 |
|------|------|------|
| 第一期 | OCR 识别 + 字段提取 + 格式校验 | 百度 OCR（已配 key） |
| 第二期 | 对接第三方验真 API | 企业认证 / 付费 |

## 2. 技术选型

### 2.1 OCR：百度增值税发票识别

| 项目 | 说明 |
|------|------|
| 接口 | `POST https://aip.baidubce.com/rest/2.0/ocr/v1/vat_invoice` |
| 免费额度 | 1000次/月（个人实名认证） |
| 密钥 | `baidu.ocr.api.key` + `baidu.ocr.secret.key`（已配置） |
| 返回 | 28 个结构化字段（发票代码、号码、金额、日期、校验码、销方/购方信息等） |
| 认证 | OAuth 2.0 client_credentials → access_token（与语音复用模式） |

### 2.2 验真：百度 vat_invoice_verification

| 项目 | 说明 |
|------|------|
| 接口 | `POST https://aip.baidubce.com/rest/2.0/ocr/v1/vat_invoice_verification` |
| 免费额度 | 20次（个人）/ 50次（企业），超出 ¥0.2/次 |
| 输入 | OCR 提取的 6 要素：发票代码、号码、日期、类型代码、校验码后6位、金额 |
| 输出 | `VerifyResult=0001` 或 `VerifyMessage` 含「查验成功」为真；字段可能在根节点或 `words_result` 内；含作废/冲红标记、查验次数 |
| 认证 | 与 OCR 共用同一套 API Key/Secret → access_token |

## 3. 架构

```
用户: [发票图片]
  ↓
ImageFlowService.analyzeImage(bytes)
  ├── lastImageBytes.put(userId, bytes)  ← 新增：缓存原始图片
  └── → vision model → visualDesc → storePureImage
      → 回复: "图片分析完成，请继续发送消息"

用户: "帮我查一下真假"
  ↓
ChatHandler: 检测到 PendingImage → buildCombinedPrompt
  ↓
LLM: "用户要验发票" → 调用 invoice_verify Tool
  ↓
InvoiceVerifyTool.execute(userId, input)
  ↓
ImageFlowService.takeLastImageBytes(userId) → byte[]
  ↓
InvoiceService.verify(userId, imageBytes)
  ├── BaiduOcrService.recognize(imageBytes)
  │     ├── BaiduOcrTokenProvider.getAccessToken()
  │     ├── POST /rest/2.0/ocr/v1/vat_invoice + access_token + image(base64)
  │     └── 返回 InvoiceRecord(28字段)
  └── InvoiceFieldValidator.check(record)
        ├── 发票代码位数校验（10/12位）
        ├── 发票号码位数校验（8位）
        └── 校验码格式校验（6位）
  ↓
返回格式化结果给用户
```

## 4. 新增文件

### 4.1 BaiduOcrTokenProvider（~50行）
- 路径：`service/invoice/BaiduOcrTokenProvider.java`
- 读 `baidu.ocr.api.key` + `baidu.ocr.secret.key`
- OAuth client_credentials → access_token
- 30天有效期，内存缓存（同 BaiduAccessTokenProvider 模式）

### 4.2 BaiduOcrService（~80行）
- 路径：`service/invoice/BaiduOcrService.java`
- `recognize(byte[] imageBytes)` → 调用 vat_invoice API
- 图片 base64 编码，POST 带 access_token
- 解析返回 JSON，映射为 `InvoiceRecord`

### 4.3 InvoiceRecord（record）
- 路径：`service/invoice/InvoiceRecord.java`
- 字段：invoiceCode, invoiceNum, invoiceDate, totalAmount, checkCode,
  sellerName, sellerTaxNo, buyerName, buyerTaxNo, invoiceType,
  rawJson（原始返回）

### 4.4 InvoiceFieldValidator（~50行）
- 路径：`service/invoice/InvoiceFieldValidator.java`
- 静态方法：校验发票代码/号码/校验码格式
- 返回 List<String> 告警信息

### 4.5 InvoiceService（~80行）
- 路径：`service/invoice/InvoiceService.java`
- `verify(userId, imageBytes)` → 编排 OCR + 校验 + 格式化
- `formatResult(record, warnings)` → 用户可读文本

### 4.6 InvoiceVerifyTool（~80行）
- 路径：`agent/tool/impl/InvoiceVerifyTool.java`
- `name()`: `"invoice_verify"`
- `description()`: "验证发票真伪：识别发票图片，提取发票代码/号码/金额/日期等信息，校验格式"
- `parameters()`: 无必需参数（从缓存取图片）
- `execute(userId, input)` → InvoiceService.verify(userId, bytes)
- 如果无缓存图片 → 返回引导提示

## 5. 修改文件

### 5.1 ImageFlowService.java（+15行）
```java
// 新增字段
private final Map<String, byte[]> lastImageBytes = new ConcurrentHashMap<>();

// analyzeImage 方法加一行
lastImageBytes.put(userId, imageBytes);

// 新增方法
public byte[] takeLastImageBytes(String userId) {
    return lastImageBytes.remove(userId);
}
```

### 5.2 application.properties（已配好）
以下两行已存在，无需新增：
```properties
baidu.ocr.api.key=${BAIDU_OCR_API_KEY:}
baidu.ocr.secret.key=${BAIDU_OCR_SECRET_KEY:}
```

## 6. Tool 参数设计

```json
{
  "type": "object",
  "properties": {},
  "required": []
}
```

Tool 不需要参数——图片从缓存取。LLM 只需知道"有这个能力"即可。

## 7. 使用场景

```
用户: [发票图片]
系统: "图片已收到，正在分析，请稍候"
系统: "图片分析完成，包含文字：增值税电子普通发票..."

用户: "帮我查一下真假"
系统 调用 invoice_verify
系统:
"""
✅ 发票识别结果

发票代码: 3100232130
发票号码: 50912248
开票日期: 2026年07月15日
金额（不含税）: ¥11,320.75
校验码: 123456
销售方: 上海某某科技有限公司
购买方: 杭州某某信息有限公司
发票类型: 增值税电子普通发票

📋 格式校验: 通过

⚠️ 说明: 本结果仅为OCR识别+格式校验，未连接税务局验真系统。
如需确认真伪，请访问: https://inv-veri.chinatax.gov.cn
"""
```

## 8. 数据安全

| 数据 | 处理 |
|------|------|
| 发票图片 bytes | OCR 调用后从缓存删除（`remove`），不落盘 |
| OCR 返回的发票信息 | 仅内存中，不持久化 |
| 用户对话记录 | 走 Redis 短期记忆，2h TTL 后自然过期 |

## 9. 验证

1. 编译通过
2. 启动日志确认 `BaiduOcrTokenProvider` 配置
3. 微信发发票图片 → "帮我查一下真假"
4. 确认返回结构化字段
