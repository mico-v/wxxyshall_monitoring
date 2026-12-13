# 学校移动服务平台与校园卡 Android 开发交接

本文是 2026-12-13 对苏州科技大学移动服务平台、校园卡子应用、宿舍购电和网费入口的调研交接。目标是让后续开发者在**不重新登录学校账号**的情况下，继续实现 Android 端校园卡、账单、消费趋势和其他只读服务。

本文不包含账号、密码、真实 token、完整卡号、姓名、身份证、手机号、银行流水号或学校应用密钥。真实响应样本保存在被 Git 忽略的 `.local-elec-probe-*/data/`，不得提交。

相关文档：

- 宿舍购电订单、支付和退款：[`CHARGE_RECHARGE_API.md`](CHARGE_RECHARGE_API.md)
- 现有 Go Web 校园卡实现：[`CAMPUS_CARD_SERVICES.md`](CAMPUS_CARD_SERVICES.md)
- Android 主说明：[`../android/README.md`](../android/README.md)

生产基础地址：

```text
https://wxxyshall.usts.edu.cn
```

## 0. 给后续 AI 的直接指令

后续实现者请先阅读本文、`docs/fixtures/school-api/`、`SchoolLoginClient.kt`、`SchoolChargeClient.kt`、`AppViewModel.kt` 和 `AppNavigation.kt`。默认任务是实现**只读**校园卡余额、月度汇总、每日趋势、消费分类和分页流水。

不要要求用户再次提供账号或 token，不要调用真实支付、充值、取消订单、银行卡绑定、修改密码和查询他人卡接口。不要提交 `.local-elec-probe-*/`、真实响应、截图中的账号信息或任何凭据。

## 1. 当前结论

已确认可用：

- 学校 OAuth access token 登录。
- 移动服务平台服务清单和首页结构。
- 校园卡余额查询。
- 校园卡月度收入、支出、每日支出、分类汇总。
- 校园卡分页交易流水。
- 交易类型、消费类型和标签元数据。
- 宿舍购电和网费项目入口。
- 宿舍购电查询、订单、支付接口已有独立文档和 Android 实现。

本轮新增并已验证：

- Web 端 `/user/card` 校园卡账单页。
- Go 只读代理 `/api/user/card/overview` 和 `/api/user/card/transactions`。
- Android 可直接调用学校接口，不依赖 Go 服务。

未完成或未验证：

- 校园卡交易详情页对应的精确 API。
- 非 `type=0` 的一卡通余额计算规则实测。
- 校园卡充值签名、银行卡支付、数字人民币支付。
- 网费账户状态和支付流程真机验证。
- “账户余额”“总资产”组件使用的隐藏接口。

## 2. 接入约束

### 2.1 会话

- 学校同一账号只保留一个设备会话。
- Android 登录会让其他设备或服务器的旧 token 失效。
- OAuth token 当前有效期约 `6047999` 秒，约 70 天。
- refresh token 续期不可用，过期后必须重新登录。
- 读取 token 前应保留 10 分钟失效缓冲。

### 2.2 请求节拍

- 默认全局限流建议继续使用 `30 次/分钟`，即每次真实 HTTP 请求至少间隔约 2 秒。
- 复用现有 `RequestPacer`。
- 不要并发探测校园卡接口。
- 页面首屏建议先请求余额和月度汇总，再请求交易流水。
- 只读接口可使用短时内存缓存，余额和月度汇总建议 60 秒，交易分页建议 60 秒。

### 2.3 敏感数据

必须过滤：

- 完整卡号，只显示尾部 4 位。
- `name`、`sno`、身份证、手机号、银行卡尾号。
- `remark`，其中可能包含 `bankNo`、POS 号、商户订单号。
- 订单号只显示尾部。
- `getAllApps` 响应可能包含 `apiKey`、`secretKey`，不得原样转发或记录。
- `singleFeeitem` 的厂商配置可能包含内部主机、用户名和密码，不得展示或记录。

金额：

- 学校校园卡和收费接口金额通常使用“分”。
- 建议 Android 领域层内部使用 `Long?` 或 `BigDecimal` 保存分值，UI 再格式化为元。
- 不要把 0.18、1.02 等小额截断成整数。

## 3. 登录与 token

现有 Android 实现在：

- `android/app/src/main/java/com/micov/wxxyshall/data/remote/SchoolLoginClient.kt`
- `android/app/src/main/java/com/micov/wxxyshall/security/SecureSessionStore.kt`

登录流程：

1. `GET /berserker-app/frontInfo?synAccessSource=h5` 建立 Cookie。
2. `GET /berserker-secure/keyboard?type=Standard&order=0&synAccessSource=h5`。
3. 页面在本地按安全键盘映射密码。
4. `POST /berserker-auth/oauth/token`。
5. 将 token 用 Android Keystore + AES/GCM 加密保存。

OAuth token 请求：

```http
POST /berserker-auth/oauth/token
Authorization: Basic <现有 Android SchoolLoginClient 中的固定 Basic>
Content-Type: application/x-www-form-urlencoded
```

表单：

```text
username=<sno>
password=<mappedPassword>$1$<keyboardUUID>
logintype=snoNew
grant_type=password
scope=all
loginFrom=h5
device_token=h5
synAccessSource=h5
```

成功字段：

```json
{
  "access_token": "<redacted>",
  "refresh_token": "<optional>",
  "expires_in": 6047999,
  "sno": "<sno>"
}
```

登录错误码：

- `8000`：账号或密码错误。
- `8001`：匹配到多个学号。
- `8002`、`8003`：需要验证码。
- HTTP `400`、`401`：通常按凭据错误处理。

移动服务平台只读接口通常只需要：

```http
synjones-auth: bearer <access_token>
synAccessSource: h5
```

本轮实测 `getAllApps`、用户信息、校园卡余额、统计和流水均未要求 `Authorization: Basic`。不要把电荷子系统的 Basic 头误用到平台接口。

电荷子系统仍然要求：

```http
Authorization: Basic Y2hhcmdlOmNoYXJnZV9zZWNyZXQ=
synjones-auth: bearer <access_token>
synAccessSource: h5
```

并需要现有 `toAppitem`、`caslogin_userxx` 和 Cookie 会话建立流程。

## 4. 基础配置

### 4.1 frontInfo

```http
GET /berserker-app/frontInfo?synAccessSource=h5
```

本轮确认的关键配置：

```json
{
  "getEcardConfig": {
    "freezeRecharge": "1",
    "showSno": "2",
    "type": "0",
    "showLost": "1",
    "manageFee": "0",
    "msCardFlag": "0"
  },
  "getFrontConfig": {
    "plat": "https://wxxyshall.usts.edu.cn/plat/",
    "campusCard": "https://wxxyshall.usts.edu.cn/campus-card/",
    "payment": "https://wxxyshall.usts.edu.cn/payment/",
    "merchant": "https://wxxyshall.usts.edu.cn/merchant/",
    "applications": "https://wxxyshall.usts.edu.cn/applications/",
    "recharge": "401",
    "scan": "407",
    "paySettings": "101",
    "payResult": "https://wxxyshall.usts.edu.cn/plat/payResult",
    "passwordRule": "A/a/Num/#/leng_6-18"
  }
}
```

`getFrontConfig` 在响应中是 JSON 字符串，需要二次解析。

当前一卡通配置：

- `type=0`
- 主卡与电子账户余额合并展示
- 支持挂失/冻结状态
- 不展示主副卡筛选
- 不额外计算管理费

一卡通餐次配置：

```json
[
  {"meal_id": "0", "meal_name": "早餐", "times": "00:00-09:59"},
  {"meal_id": "1", "meal_name": "午餐", "times": "10:00-15:59"},
  {"meal_id": "2", "meal_name": "晚餐", "times": "16:00-20:59"},
  {"meal_id": "3", "meal_name": "夜宵", "times": "21:00-23:59"}
]
```

退款周期配置 `ecard_refund_time=0` 表示当天可退；`-1` 表示不支持退款。Android 校园卡只读页暂时不需要使用这两个配置。

语言包初始化接口：

```http
GET /berserker-app/frontInit?platType=mobile&language=cn
```

当前支持 `cn`、`hk`、`fr`。Android 原生页面不需要调用，除非后续实现学校 H5 容器。

### 4.2 校园卡余额公式

学校前端确认：

```text
type=0: balance = db_balance + unsettle_amount + sum(accinfo[].balance)
type=1: balance = sum(accinfo[].balance)
type=2: balance = db_balance + unsettle_amount
```

结果均需除以 100 转为元。

`debitamt` 为负时不是待缴金额，只有正值才可作为待缴/欠费展示。

## 5. 服务清单

```http
GET /berserker-app/app/getAllApps?platType=h5&userType=user
```

本轮返回 24 个服务。服务清单可能随学校配置变化，Android 不应把所有路径写成不可变业务规则，但可以据此实现导航入口。

| 服务 | appCode | H5 路径 | 说明 |
|---|---|---|---|
| 挂失·解挂 | `card-lost` | `/campus-card/?name=cardOperation` | 敏感账户操作 |
| 银行卡绑定 | `bind-bank-card` | `/campus-card/?name=addBankCard` | 高风险 |
| 修改密码 | `change-password` | `/campus-card/?name=cardSetPwd` | 高风险 |
| 天气 | `tianqi` | `/weather/selectCity` | 外部高德 API |
| 搜索 | `sousuo` | `/plat?name=search` | 全平台搜索 |
| 日程 | `richeng` | `/schedule/schedule` | `webApi` 返回日程计数 |
| 扫一扫 | `scan` | 无直接 URL | 依赖客户端能力 |
| 付款 | `pay-code` | `/plat?name=pay` | 资金操作 |
| 认证码 | `auth-code` | `/plat?name=cardcode` | 校园卡动态码 |
| 卡包 | `card-bag` | `/campus-card/?name=campusCard` | 卡片列表 |
| 校园卡绑定 | `bind-campus-card` | `/campus-card/?name=bindCampusCard` | 高风险 |
| 账单 | `bill` | `/campus-card/?name=billList` | 本轮核心 |
| 银行卡 | `yinhangka` | `/campus-card/?name=bankCard` | 敏感账户 |
| 帮助中心 | `help-center` | `/plat?name=help` | 静态帮助 |
| 账户余额 | `zhanghuyue` | 无 | 首页金融组件 |
| 商户账单 | `billMercacc` | `/merchant/?name=billList1` | 商户中心 |
| 统计查询 | `statistics` | `/merchant/merchantM?name=statistics` | 商户中心 |
| 充值校园卡 | `card-recharge` | `/campus-card/?name=cardRecharge` | 资金操作 |
| 总资产 | `totalAssets` | 无 | 首页金融组件 |
| 人脸采集 | 动态 appCode | `https://face.usts.edu.cn/h5/#/login` | 第三方系统 |
| 缴网费 | `internet` | `/charge/feeitem/toAppitem?feeitemid=408` | 锐捷网络 |
| 宿舍购电 | `electricity` | `/charge/feeitem/toAppitem?feeitemid=409` | 已有实现 |
| 合作酒店 | 动态 appCode | `https://wxxyshall.usts.edu.cn/hotel` | 独立 H5 |
| AI 助手 | `campusAssistant` | `/ai-chat/chat` | 独立 H5 |

首页结构：

```http
GET /berserker-app/appScheme/info?type=user&serviceType=h5
```

当前底部菜单为“首页、动态、我的”。不要硬编码 `schemeId=2`，应由响应决定。

全平台搜索：

```http
GET /berserker-search/search/global?info=<keyword>&source=app
```

返回结果按 `app`、`new`、`message` 分组。Android 原生实现可暂缓，优先完成校园卡只读页。

## 6. 用户信息

```http
GET /berserker-base/user
```

可用于获取：

- `sno`
- `name`
- `departmentName`
- `professionName`
- `className`
- `cardAccount`
- `cardId`

仅使用当前页面需要的字段。Android 校园卡页已经能从本地会话获得 `sno`，不需要调用此接口。

禁止展示或持久化：

- `idNumber`
- `mobile`
- `identityCode`
- 银行卡信息
- 头像以外不必要的个人资料

## 7. 校园卡余额

### 7.1 queryCard

```http
GET /berserker-app/ykt/tsm/queryCard?synAccessSource=h5
```

响应示例已脱敏：

```json
{
  "code": 200,
  "msg": "操作成功",
  "data": {
    "retcode": "0",
    "card": [
      {
        "cardname": "校园卡",
        "account": "******1234",
        "sno": "<sno>",
        "db_balance": 6916,
        "unsettle_amount": -3970,
        "debitamt": -5,
        "lostflag": 0,
        "freezeflag": 0,
        "accinfo": [
          {
            "name": "电子账户",
            "type": "9",
            "balance": 500
          }
        ]
      }
    ]
  }
}
```

字段：

- `db_balance`：卡余额，分。
- `unsettle_amount`：未结算金额，分，可为负。
- `debitamt`：欠费/待缴候选，分，负数不能直接展示为待缴。
- `lostflag=1`：挂失。
- `freezeflag=1`：冻结。
- `accinfo`：电子账户列表。

### 7.2 getCampusCards

```http
GET /berserker-app/ykt/tsm/getCampusCards?synAccessSource=h5
```

本轮实测与 `queryCard` 的卡片基础字段兼容，可用于账单页“按卡筛选”下拉框。卡片数量不超过 1 时，Android 页面不需要展示切换器。

### 7.3 查询他人卡

充值代他人页面使用：

```http
GET /berserker-app/ykt/tsm/idtypeQueryCard?idtype=<type>&id=<value>
```

支持类型来自前端：

- `sno`：学工号
- `acc`：一卡通号
- `id`：身份证号
- `cardid`：卡号
- `phone`：手机号

本轮未授权测试该接口。校园卡只读账单功能不应调用，避免输入或保存他人敏感身份信息。

## 8. 交易枚举

### 8.1 交易类型

```http
GET /berserker-search/search/turnoverType
```

本轮返回：

| id | 名称 | icon |
|---|---|---|
| 1 | 消费 | `consume` |
| 2 | 充值 | `recharge` |
| 3 | 退款 | `refund` |
| 4 | 二维码支付 | `qrCode-payment` |
| 5 | 补助 | `subsidy` |

### 8.2 消费类型

```http
GET /berserker-search/search/consumeType
```

本轮返回：

| code | 名称 |
|---|---|
| 300 | 补助 |
| 301 | 奖学金 |
| 303 | 误餐补助 |
| 304 | 其它补助 |
| 305 | 单边账 |
| 400 | 扣款 |
| 500 | 消费 |
| 800 | 正式卡 |
| 801 | 临时卡 |
| 802 | 消费卡 |
| 803 | 手机卡 |

### 8.3 标签

```http
GET /berserker-search/label
```

本轮账号返回空数组。Android 应允许空标签，不展示标签筛选项。

## 9. 月度汇总

### 9.1 收入/支出总额

```http
GET /berserker-search/statistics/turnover/count
  ?timeFrom=2026-12-01%2000:00:00
  &timeTo=2026-12-31%2023:59:59
```

响应：

```json
{
  "code": 200,
  "data": {
    "income": 100,
    "expenses": 22715
  }
}
```

金额单位：分。

必须显式传月份范围。省略范围会返回全部历史累计值。

### 9.2 每日支出

```http
GET /berserker-search/statistics/turnover/sum/user
  ?dateStr=2026-12
  &dateType=month
  &statisticsDateStr=day
  &type=2
```

响应：

```json
{
  "code": 200,
  "data": {
    "2026-12-01": 1909,
    "2026-12-02": 2630,
    "2026-12-31": 0
  }
}
```

当前月会返回全月键，未来日期通常为 0。UI 图表建议只展示到今天。

`type=2` 为支出，`type=1` 为收入。

### 9.3 支出分类

```http
GET /berserker-search/statistics/turnover
  ?type=2
  &timeFrom=2026-12-01%2000:00:00
  &timeTo=2026-12-31%2023:59:59
```

响应：

```json
{
  "code": 200,
  "data": [
    {
      "turnoverType": "二维码支付",
      "amount": 20200,
      "typeId": "4",
      "icon": "qrCode-payment"
    },
    {
      "turnoverType": "消费",
      "amount": 2515,
      "typeId": "1",
      "icon": "consume"
    }
  ]
}
```

同样必须传月份范围，否则会返回全部历史分类。

## 10. 交易流水

```http
GET /berserker-search/search/personal/turnover
  ?size=20
  &current=1
  &timeFrom=2026-12-01%2000:00:00
  &timeTo=2026-12-31%2023:59:59
```

支持参数：

| 参数 | 说明 |
|---|---|
| `size` | 每页条数，本地代理限制 `1..50` |
| `current` | 页码，从 1 开始 |
| `time` | 单日 |
| `timeFrom` / `timeTo` | 时间范围，格式 `YYYY-MM-DD HH:mm:ss` |
| `typeId` | 交易类型，见 `turnoverType` |
| `amountFrom` / `amountTo` | 金额范围，分 |
| `labelId` | 标签 ID |
| `consumeType` | 消费类型 code |
| `account` | 校园卡 account |
| `msCard` | 主卡/副卡，当前账号配置未启用 |
| `info` | 搜索关键字 |
| `sortFields` | 例如 `tranamt` |
| `sortType` | `asc` / `desc` |

响应：

```json
{
  "code": 200,
  "data": {
    "current": 1,
    "size": 20,
    "pages": 3,
    "total": 49,
    "records": [
      {
        "orderId": "<redacted>",
        "jndatetimeStr": "2026-12-13 18:12:03",
        "effectdateStr": "2026-12-13 18:12:05",
        "tranamt": 1200,
        "feeAmt": 0,
        "typeId": "4",
        "typeFrom": "2",
        "resume": "石湖二食堂学生二餐厅-支付宝缴费",
        "remark": "<must-not-expose>",
        "consumeTypeName": null,
        "labelName": "",
        "msCard": ""
      }
    ]
  }
}
```

字段解释：

- `effectdateStr`：入账时间，缺失时用 `jndatetimeStr`。
- `tranamt`：金额，分。
- `feeAmt`：管理费，分，当前账号为 0。
- `typeFrom=1`：收入；`typeFrom=2`：支出。
- `typeId`：交易类型，与 `turnoverType.id` 对应。
- `resume`：商户/项目。
- `consumeTypeName`：细消费分类，可能为空。
- `labelName`：用户标签。
- `remark`：可能含敏感流水信息，不能进入领域模型、日志或 UI。

分类展示优先级：

1. `consumeTypeName`
2. `typeId` 映射：`1=消费`、`2=充值`、`3=退款`、`4=二维码支付`、`5=补助`
3. `typeFrom`：收入/支出

## 11. 错误、504 与重试

平台响应通常为：

```json
{"code":200,"success":true,"msg":"操作成功","data":{}}
```

错误判断：

- HTTP `401`、`403` 或 body `code=401/403/1001`：登录失效。
- `code != 200`：业务错误或学校维护。
- HTTP `408/429/500/502/503/504`：临时不可用。
- 504 不是 token 失效。
- 非 JSON：`BAD_RESPONSE`，不要直接清 token。

学校 CDN/WAF 行为：

- 并发请求比串行更容易触发 504。
- 短生命周期会话、缺少 Cookie/Referer、非浏览器请求头会增加风险。
- 只读请求可重试 3 次，使用 1.5 秒、3 秒退避和少量随机抖动。
- 尊重 `Retry-After`。
- 支付请求绝不自动重试。
- Android 现有 `SchoolChargeClient` 已实现这些规则，新校园卡客户端应复用相同模式。

## 12. 网费项目

入口：

```text
/charge/feeitem/toAppitem?feeitemid=408
```

项目信息：

```http
GET /charge/feeitem/singleFeeitem?feeitemid=408
```

该接口属于 charge 子系统。Android 应复用 `SchoolChargeClient` 的 charge 请求头和会话建立流程，不要只带平台 token 直接调用。

本轮确认：

```json
{
  "feeitemid": 408,
  "name": "缴网费",
  "layout": "50",
  "chargeunit": "56321",
  "pay_productid": 64,
  "impl_interface": "iECRedgiantServiceImpl",
  "expanddata": "{\"quickpayid\":65}",
  "bindStatus": 0
}
```

使用说明原文要点：

- 有线上网范围：教学区教室、学院办公室、实验室、图书馆、敬文书院。
- 无线 `USTS` 范围：石湖行政楼、石湖/江枫图书馆。
- 缴费前必须先登录过出校上网认证。
- 学生宿舍网络使用运营商套餐。

未验证：

- `getThirdData` 在该项目中的账户查询表单。
- 是否必须先完成锐捷认证。
- 支付后多久到账。

不要把 `feeitem.feeitemImplBean.value` 写入客户端、文档或日志，其中可能含厂商内部凭据。

## 13. 宿舍购电

已有完整文档和 Android 实现：

- 项目入口：`/charge/feeitem/toAppitem?feeitemid=409&appId=34&loginFrom=h5`
- 现有 Go：`internal/charge`
- 现有 Android：`SchoolChargeClient.kt`
- 详细接口：[`CHARGE_RECHARGE_API.md`](CHARGE_RECHARGE_API.md)

本轮确认的校区：

```json
[
  {"value": "2jf", "name": "苏州科技大学江枫校区"},
  {"value": "2sh", "name": "苏州科技大学石湖校区"},
  {"value": "3tp", "name": "苏州科技大学天平校区"}
]
```

江枫校区楼栋：

```json
[
  {"value": "2007", "name": "10号楼"},
  {"value": "1", "name": "1号楼"},
  {"value": "145", "name": "2号楼"},
  {"value": "152", "name": "3号楼"},
  {"value": "153", "name": "4号楼"},
  {"value": "154", "name": "5号楼"},
  {"value": "155", "name": "6号楼"},
  {"value": "156", "name": "7号楼"},
  {"value": "251", "name": "8号楼"},
  {"value": "2001", "name": "9号楼"}
]
```

校区和楼栋值可能变化。Android 应以接口发现结果为准，只在离线缓存中保存已确认值。

## 14. 本轮本地 Web 实现

### 14.1 Go 客户端

`internal/campuscard/client.go`：

- `QueryCard`
- `QuerySummary`
- `ListTransactions`
- 统一错误类型 `AuthError`、`APIError`
- 金额分转元
- 卡号脱敏
- 不返回 `remark`

### 14.2 Go Web 代理

```http
GET /api/user/card/overview?month=2026-12
GET /api/user/card/transactions?month=2026-12&current=1&size=20
```

要求：

```http
X-School-Token: <browser school token>
```

overview 返回：

```json
{
  "month": "2026-12",
  "card": {
    "cards": [
      {
        "name": "校园卡",
        "account": "******1234",
        "balance": 34.46,
        "card_balance": 69.16,
        "pending_amount": -39.7,
        "debt_amount": 0,
        "lost": false,
        "frozen": false,
        "accounts": [
          {
            "name": "电子账户",
            "type": "9",
            "balance": 5
          }
        ]
      }
    ],
    "total_balance": 34.46,
    "total_debt": 0
  },
  "summary": {
    "month": "2026-12",
    "income": 0,
    "expenses": 227.15,
    "daily": [
      {
        "date": "2026-12-01",
        "amount": 19.09
      }
    ],
    "categories": [
      {
        "name": "二维码支付",
        "amount": 202
      }
    ]
  }
}
```

transactions 返回：

```json
{
  "current": 1,
  "size": 20,
  "pages": 3,
  "total": 49,
  "records": [
    {
      "time": "2026-12-13 18:12:05",
      "amount": 12,
      "direction": "expense",
      "type": "二维码支付",
      "merchant": "石湖二食堂学生二餐厅-支付宝缴费"
    }
  ]
}
```

### 14.3 前端

`frontend/src/routes/user-card.tsx`：

- 月份切换。
- 余额卡。
- 收入、支出指标。
- 每日支出曲线。
- 消费分类条形图。
- 分页交易记录。
- 桌面表格和移动端两行列表。
- 首屏先加载 overview，成功后再加载 transactions。

## 15. Android 接入方案

### 15.1 新增文件建议

```text
android/app/src/main/java/com/micov/wxxyshall/data/remote/SchoolCardClient.kt
android/app/src/main/java/com/micov/wxxyshall/domain/CampusCardModels.kt
android/app/src/main/java/com/micov/wxxyshall/data/CampusCardRepository.kt
android/app/src/main/java/com/micov/wxxyshall/data/cache/CampusCardCache.kt
android/app/src/main/java/com/micov/wxxyshall/ui/screens/CampusCardScreen.kt
```

可复用：

- `RequestPacer`
- `HttpSupport.kt`
- `SchoolException`
- `SecureSessionStore`
- `SchoolDisplayCache` 的文件缓存模式
- `Panel`、`MetricTile`、`StatusPill`、`EmptyBlock`、`PageTopBar`

### 15.2 客户端职责

`SchoolCardClient` 建议只负责 HTTP 和上游 JSON 解析：

```kotlin
class SchoolCardClient(
    baseUrl: String,
    token: String,
    pacer: RequestPacer,
    client: OkHttpClient,
    json: Json,
) {
    suspend fun queryCard(): CampusCardOverview
    suspend fun querySummary(month: String): CampusCardSummary
    suspend fun listTransactions(
        month: String,
        current: Int,
        size: Int,
    ): CampusCardTransactionPage
}
```

请求头：

```kotlin
Request.Builder()
    .header("User-Agent", CARD_USER_AGENT)
    .header("Accept", "application/json, text/plain, */*")
    .header("synjones-auth", "bearer $token")
    .header("synAccessSource", "h5")
```

每次请求附带：

```text
synAccessSource=h5
```

客户端不需要 Basic Authorization，也不需要先建立 charge 子系统会话。

### 15.3 领域模型

建议金额字段先用分值：

```kotlin
data class CampusCardBalance(
    val name: String,
    val maskedAccount: String,
    val balanceCents: Long,
    val cardBalanceCents: Long,
    val pendingCents: Long,
    val debtCents: Long,
    val lost: Boolean,
    val frozen: Boolean,
    val accounts: List<CampusCardAccount>,
)

data class CampusCardSummary(
    val month: String,
    val incomeCents: Long,
    val expensesCents: Long,
    val daily: List<DailyAmount>,
    val categories: List<TurnoverCategory>,
)

data class CampusCardTransaction(
    val time: String,
    val amountCents: Long,
    val direction: TransactionDirection,
    val typeLabel: String,
    val merchant: String,
)

enum class TransactionDirection {
    INCOME,
    EXPENSE,
}
```

不要在领域模型中增加 `rawRemark`。

### 15.4 ViewModel 状态

建议：

```kotlin
data class CampusCardUiState(
    val month: String = YearMonth.now().toString(),
    val overview: CampusCardOverview? = null,
    val transactions: CampusCardTransactionPage? = null,
    val loadingOverview: Boolean = false,
    val loadingTransactions: Boolean = false,
    val error: String? = null,
    val loadedAt: Long? = null,
)
```

AppViewModel 方法：

```kotlin
fun ensureCampusCardLoaded()
fun refreshCampusCard()
fun selectCampusCardMonth(month: String)
fun loadCampusCardTransactions(page: Int)
```

加载顺序：

1. `queryCard`
2. `turnover/count`
3. `turnover/sum/user`
4. `statistics/turnover`
5. `search/personal/turnover`

月份变化时重置页码并重新加载 overview。翻页只加载流水。

### 15.5 页面入口

现有底部导航只有“总览、订单、设置”。有两种实现：

推荐：

- 新增第 4 个底部页“校园卡”，图标 `CreditCard`。
- 路由 `campus-card`。
- 放在“订单”和“设置”之间。

备选：

- 不增加底部页。
- 从订单页或设置页进入 `campus-card` 子页面。

若新增底部页，需要同步修改：

- `AppNavigation.kt` 的 `BOTTOM_DESTINATIONS`
- `Routes`
- `MainTabPager` 内容分页
- `NavigationRail`
- 相关 Compose UI 测试

### 15.6 UI 结构

推荐页面：

1. 顶部：月份前后切换、刷新。
2. 指标：校园卡余额、本月支出、本月收入。
3. 卡片：脱敏卡号、状态、卡余额、未结算。
4. 图表：每日支出。
5. 分类：横向比例条。
6. 流水：分页列表。
7. 移动端流水不用四列表格，使用两行列表：
   - 第一行：商户、金额。
   - 第二行：时间、分类。

空态：

- 无卡片：显示“学校未返回校园卡信息”。
- 无交易：显示“本月暂无交易记录”。
- 无分类：显示“本月暂无分类数据”。

### 15.7 缓存

建议：

- 内存缓存：余额和汇总 60 秒，流水 60 秒。
- 可选文件/Room 缓存：按 `sno + month` 保存脱敏展示数据。
- 退出登录、切换账号、token 失效时清理。
- 不缓存 token、完整卡号、`remark`、身份证、手机号。

离线模式：

- 可显示上次成功获取的脱敏余额和月度汇总。
- 流水缓存可选。
- 不使用旧缓存执行任何支付或充值操作。

## 16. 建议实现顺序

1. 新增领域模型和 `SchoolCardClient`。
2. 使用 fixture 编写 JVM 单元测试。
3. 接入 `AppViewModel`，实现 overview 和月份切换。
4. 实现余额、指标、每日曲线和分类 UI。
5. 接入分页流水。
6. 增加缓存和离线展示。
7. 增加入口和导航测试。
8. 真机验证方向切换、深色模式、大字体、窄屏。

## 17. 测试要求

无需账号的 JVM 测试至少覆盖：

- 分值转元。
- `type=0/1/2` 余额公式。
- 卡号脱敏。
- `retcode != "0"`。
- HTTP 401/403 和 body 401/403/1001。
- `code != 200`。
- 504 不当作鉴权失效。
- 日期范围生成，特别是 1 月、12 月、闰年 2 月。
- 每日数据排序。
- 分类金额。
- 分页 current、pages、total。
- `typeFrom=1/2`。
- 分类优先级。
- `remark` 永不进入模型。
- 标签为空。
- 空卡片、空流水、未来日期的 0 值。

UI/仪器测试：

- 月份切换触发 overview 重新加载。
- overview 成功后流水才开始加载。
- 翻页不会重复加载 overview。
- 退出登录清理缓存。
- 401 回到登录页。
- 窄屏不截断金额。
- 大字体下指标卡不重叠。

## 18. 验收标准

- Android 不需要 Go 服务即可查询校园卡。
- 不登录时不显示真实余额，只显示本地脱敏缓存或登录提示。
- 登录后不要求用户打开学校 H5。
- 首屏不并发轰炸学校接口。
- 所有金额精确到分。
- 桌面/网页和 Android 展示规则一致。
- 卡号、个人资料和 `remark` 不进入日志。
- 只读功能不会触发支付、充值、取消订单或修改账户。

## 19. 脱敏 fixtures

已提供：

```text
docs/fixtures/school-api/query-card.json
docs/fixtures/school-api/turnover-count.json
docs/fixtures/school-api/turnover-sum-user.json
docs/fixtures/school-api/turnover-categories.json
docs/fixtures/school-api/turnover-list-page.json
docs/fixtures/school-api/turnover-types.json
docs/fixtures/school-api/consume-types.json
docs/fixtures/school-api/campuses.json
docs/fixtures/school-api/buildings-2jf.json
docs/fixtures/school-api/catalog-sanitized.json
```

fixture 使用假卡号、假金额和假商户，字段结构与学校接口一致。

## 20. 交接检查清单

- [ ] 已阅读本文和 `CHARGE_RECHARGE_API.md`。
- [ ] 没有把 `.local-elec-probe-*/` 加入提交。
- [ ] 没有把真实 token、卡号、姓名或交易备注写入代码。
- [ ] 新客户端复用 `RequestPacer`。
- [ ] 校园卡请求串行执行。
- [ ] 401/403 才清理会话，504 不清理。
- [ ] 金额使用分或 `BigDecimal`。
- [ ] `remark` 不进入模型和日志。
- [ ] 退出登录清理缓存。
- [ ] fixture 测试全部通过。
- [ ] 真机至少验证浅色、深色、窄屏和大字体。
