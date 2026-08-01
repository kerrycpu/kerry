# Tool 扩展设计 — 6 个新工具

## 一、背景

当前项目有 16 个 Tool，覆盖出行、生活、信息、文件、语音五大类。为支持更丰富的工作流串联，新增 6 个查询类 Tool。所有 Tool 遵循项目现有模式：**免费 REST API → Service 层 → Tool 适配层**。

---

## 二、新增 Tool 总览

| # | Tool 名称 | 功能 | API 来源 | 免费额度 | 复杂度 |
|---|----------|------|---------|---------|--------|
| 1 | `news` | 每日新闻/热搜 | 天行数据 | 50次/天 | ⭐ 低 |
| 2 | `calendar` | 万年历/节假日 | 天行数据 | 100次/天 | ⭐ 低 |
| 3 | `joke` | 笑话/段子 | 天行数据 | 100次/天 | ⭐ 低 |
| 4 | `translation` | 中英互译 | 百度翻译 | 5万字符/月 | ⭐⭐ 中 |
| 5 | `stock` | 股票行情 | 新浪财经 | 无限制 | ⭐⭐ 中 |
| 6 | `exchange_rate` | 汇率转换 | ExchangeRate-API | 1500次/月 | ⭐ 低 |

---

## 三、各 Tool 详细设计

### 3.1 `news` — 每日新闻

```
API: https://api.tianapi.com/bulletin/index
参数: key(API Key)
返回: 每日新闻列表（标题、摘要、来源、时间）
```

**Tool 接口：**

```
name: "news"
description: "每日新闻简报，返回当天要闻列表"
parameters:
  - type: 新闻类型（可选），国内/国际/科技/体育/财经，默认国内
  - count: 返回条数（可选），默认 5，最大 10
```

**输出示例：**

```
【今日国内要闻】
1. xxx发布2026上半年经济数据：GDP增长5.2%
2. 杭州亚运场馆全面向公众开放
3. 国产大飞机C929完成首次载客试飞
...
```

### 3.2 `calendar` — 万年历/节假日

```
API: https://api.tianapi.com/jiejiari/index
参数: key, date(日期 yyyy-MM-dd)
返回: 农历日期、节假日名称、宜忌、生肖
```

**Tool 接口：**

```
name: "calendar"
description: "万年历：查询指定日期的农历、节假日、宜忌。输入日期 yyyy-MM-dd 或「今天」「明天」"
parameters:
  - date: 日期（必填），格式 yyyy-MM-dd
```

**输出示例：**

```
【2026-08-15 农历七月初三】
• 节假日：无（普通工作日）
• 生肖：马
• 宜：出行、签约、装修
• 忌：动土、搬家
• 距离春节还有 198 天
```

### 3.3 `joke` — 笑话/段子

```
API: https://api.tianapi.com/saylove/index
参数: key
返回: 随机笑话一条
```

**Tool 接口：**

```
name: "joke"
description: "随机笑话/段子，逗用户一乐"
parameters:
  - type: 类型（可选），text/voice/image，默认 text
```

> 注：天行的笑话接口是 `/saylove`，严格来说是「土味情话」。如果用户觉得不好笑，可以换成 `/caihongpi`（彩虹屁）或 `/wanan`（晚安语录）。

### 3.4 `translation` — 中英互译

```
API: https://fanyi-api.baidu.com/api/trans/vip/translate
参数: q(文本), from(源语言), to(目标语言), appid, salt, sign(MD5)
认证: MD5(appid + q + salt + secretKey)
```

**Tool 接口：**

```
name: "translation"
description: "中英互译。支持 auto/zh/en/ja/ko 等 28 种语言"
parameters:
  - text: 待翻译文本（必填），最大 6000 字符
  - from: 源语言（可选），默认 auto 自动检测
  - to: 目标语言（可选），默认 en
```

**输出示例：**

```
原文：创新是引领发展的第一动力
翻译（en）：Innovation is the primary driving force for development.
```

**签名生成（核心逻辑）：**

```java
private String generateSign(String appId, String text, String salt, String secretKey) {
    String raw = appId + text + salt + secretKey;
    try {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] digest = md.digest(raw.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02x", b));
        return sb.toString();
    } catch (NoSuchAlgorithmException e) {
        throw new RuntimeException(e);
    }
}
```

### 3.5 `stock` — 股票行情

```
API: http://hq.sinajs.cn/list=<股票代码>
请求头: Referer: https://finance.sina.com.cn (必须)
编码: GBK
返回: JS 变量格式，逗号分隔的字段
```

**Tool 接口：**

```
name: "stock"
description: "查询 A 股实时行情。输入股票名称或代码（如 茅台、sh600519），返回现价、涨跌幅、成交量"
parameters:
  - code: 股票代码或名称（必填），如 sh600519、sz000001，或中文名「茅台」「平安银行」
  - count: 返回条数（可选），搜名称时返回多个匹配项时的数量
```

**输出示例：**

```
【贵州茅台 sh600519】
现价：¥1,856.20
涨跌：+12.30 (+0.67%)
今开：¥1,845.00
最高：¥1,862.50
最低：¥1,842.10
昨收：¥1,843.90
成交量：2,156,800 股
```

**股票代码映射表（硬编码）：**

```java
// 常见股票名 → 代码，用户输入中文时自动转换
private static final Map<String, String> STOCK_NAME_MAP = Map.of(
    "茅台", "sh600519",
    "腾讯", "hk00700",
    "阿里", "hk09988",
    "比亚迪", "sz002594",
    "宁德时代", "sz300750",
    "平安银行", "sz000001",
    ...
);
```

### 3.6 `exchange_rate` — 汇率转换

```
API: https://open.er-api.com/v6/latest/<baseCurrency>
返回: 所有货币对基准货币的汇率（JSON）
免费额度: 1500次/月，无需 Key
```

**Tool 接口：**

```
name: "exchange_rate"
description: "实时汇率查询与转换。查询指定金额的货币兑换结果"
parameters:
  - from: 源货币代码（必填），如 CNY、USD、EUR、JPY
  - to: 目标货币代码（必填）
  - amount: 金额（可选），默认 1
```

**输出示例：**

```
💱 CNY → USD
  1 CNY = 0.1373 USD
  100 CNY = 13.73 USD
  汇率更新时间：2026-08-15 10:30 UTC
```

---

## 四、工作流串联示例

### 4.1 每日早间简报

```
schedule_task「每天早上 7:00」
  → weather(杭州)
  → news(国内, 5条)
  → stock(茅台, 腾讯)
  → joke
  → email(发到用户邮箱)
```

用户收到：
```
☀️ 2026年8月15日 周五 早安！

【天气】杭州 26~35°C 晴转多云，建议短袖+防晒

【要闻】
1. 上半年GDP增长5.2%
2. ...
5. 杭州地铁18号线今日开通

【自选股】
• 茅台 1856.20 (+0.67%)
• 腾讯 385.40 (-1.23%)

【每日一笑】
程序员：我写了100行代码解决了问题
产品经理：那能简化成1行吗？
程序员：已经是最简了
产品经理：再压缩一下嘛

📬 以上简报已发送至你的邮箱
```

### 4.2 出差安排

```
TravelSkill: 目的地 → weather → train_ticket → didi_ticket
    → calendar(确认出发日是工作日)
    → exchange_rate(目的国换汇)
    → schedule_task(出发前1小时提醒)
```

### 4.3 盯盘提醒

```
schedule_task「每30分钟」
  → stock(自选股列表)
  → 涨跌幅 > 3% → translation(翻译公司公告) → 微信推送
```

---

## 五、技术实现

### 5.1 文件结构（每个 Tool）

```
service/<domain>/
├── <Domain>Service.java           # 接口
├── <Domain>Outcome.java           # 结果记录
└── impl/
    ├── <Domain>ApiClient.java     # HTTP 客户端
    └── <Domain>XxxService.java    # 实现

agent/tool/impl/
└── <Domain>Tool.java              # Tool 适配
```

> 天行数据系列的 3 个 Tool（news/calendar/joke）可以合用一个 `TianApiClient`，因为 API 格式完全一致（同一 Key、同一签名方式）。

### 5.2 配置项

```properties
# 天行数据（已有 tian.api.key，news/calendar/joke 复用）
tian.api.key=${TIAN_API_KEY:}

# 百度翻译
baidu.translation.api.app-id=${BAIDU_TRANSLATION_APP_ID:}
baidu.translation.api.secret=${BAIDU_TRANSLATION_SECRET:}

# 汇率（无需 Key）
exchange-rate.api.base-url=https://open.er-api.com/v6

# 股票（无需 Key，但需注意 Referer）
stock.http.connect-timeout=5s
stock.http.read-timeout=10s
```

### 5.3 复用现有 Key

| 新 Tool | 使用的 Key | 是否需要新注册 |
|---------|-----------|--------------|
| `news` | `TIAN_API_KEY` | ❌ 已有 |
| `calendar` | `TIAN_API_KEY` | ❌ 已有 |
| `joke` | `TIAN_API_KEY` | ❌ 已有 |
| `translation` | 百度翻译 APP_ID + SECRET | ✅ 需新注册 |
| `stock` | 无需 Key | ❌ |
| `exchange_rate` | 无需 Key | ❌ |

> 6 个新 Tool 中只有 `translation` 需要注册新 API。其余 5 个要么复用已有 Key，要么免费无需 Key。

---

## 六、风险与缓解

| 风险 | 严重度 | 缓解 |
|------|--------|------|
| 新浪股票接口不官方，可能失效 | 🟡 中 | 备选腾讯接口 `qt.gtimg.cn`，格式类似，可快速切换 |
| ExchangeRate-API 有境外访问延迟 | 🟢 低 | 响应带缓存（10 分钟），减少重复请求 |
| 百度翻译 MD5 签名错误 | 🟢 低 | 单元测试覆盖签名算法，参考百度官方 Java SDK |
| 天行数据日限额不够 | 🟢 低 | news 50次/天够个人使用，超出可升级套餐 |
| 用户输入非标准股票名 | 🟡 中 | 维护常见股票名映射表 + 提示标准代码格式 |

---

## 七、文件清单

| 文件 | 操作 | 所属 Tool |
|------|------|----------|
| `service/news/NewsService.java` | 新增 | news |
| `service/news/NewsOutcome.java` | 新增 | news |
| `service/news/impl/TianNewsService.java` | 新增 | news |
| `service/calendar/CalendarService.java` | 新增 | calendar |
| `service/calendar/CalendarOutcome.java` | 新增 | calendar |
| `service/calendar/impl/TianCalendarService.java` | 新增 | calendar |
| `service/joke/JokeService.java` | 新增 | joke |
| `service/joke/JokeOutcome.java` | 新增 | joke |
| `service/joke/impl/TianJokeService.java` | 新增 | joke |
| `service/tian/TianApiClient.java` | 新增 | 天行公用 HTTP 客户端 |
| `service/translation/TranslationService.java` | 新增 | translation |
| `service/translation/TranslationOutcome.java` | 新增 | translation |
| `service/translation/impl/BaiduTranslationService.java` | 新增 | translation |
| `service/stock/StockService.java` | 新增 | stock |
| `service/stock/StockOutcome.java` | 新增 | stock |
| `service/stock/impl/SinaStockService.java` | 新增 | stock |
| `service/exchange/ExchangeRateService.java` | 新增 | exchange_rate |
| `service/exchange/ExchangeRateOutcome.java` | 新增 | exchange_rate |
| `service/exchange/impl/ErApiExchangeRateService.java` | 新增 | exchange_rate |
| `agent/tool/impl/NewsTool.java` | 新增 | news |
| `agent/tool/impl/CalendarTool.java` | 新增 | calendar |
| `agent/tool/impl/JokeTool.java` | 新增 | joke |
| `agent/tool/impl/TranslationTool.java` | 新增 | translation |
| `agent/tool/impl/StockTool.java` | 新增 | stock |
| `agent/tool/impl/ExchangeRateTool.java` | 新增 | exchange_rate |
| `application.properties` | 修改 | 新增配置 |
| `application-local.properties` | 修改 | 新 Key（仅百度翻译） |

> 共 **26 个文件**，其中 4 个天行 Tool 共用一个 `TianApiClient`。
