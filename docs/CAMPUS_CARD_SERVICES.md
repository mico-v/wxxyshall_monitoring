# 校园卡与移动服务平台接口调研

完整的 Android 开发交接、服务目录、错误处理、缓存策略和脱敏 fixtures 见
[`SCHOOL_PORTAL_ANDROID_HANDOFF.md`](SCHOOL_PORTAL_ANDROID_HANDOFF.md)。本文保留为校园卡接口的快速参考。

本文记录学校移动服务平台和校园卡子应用中对宿舍电费监控有复用价值的只读接口。所有请求均使用学校登录返回的 access token：

```http
synjones-auth: bearer <access_token>
synAccessSource: h5
```

不要把真实 token、学号、姓名、卡号、交易订单号或学校应用响应中的 `apiKey`、`secretKey` 写入源码、日志或文档。

## 服务清单

登录后可以查询当前账号可见的服务：

```http
GET /berserker-app/app/getAllApps?platType=h5&userType=user
```

当前学校返回 24 个入口，主要包括：

- 卡片管理：挂失、解挂、修改密码、卡包、认证码、银行卡。
- 资金管理：校园卡账单、充值校园卡、付款码、账户余额。
- 缴费服务：宿舍购电（`feeitemid=409`）、网费（`feeitemid=408`）。
- 其他服务：日程、天气、搜索、帮助中心、酒店、AI 助手。

首页结构可通过以下接口获取：

```http
GET /berserker-app/appScheme/info?type=user&serviceType=h5
```

该响应用于渲染首页、动态、我的三个底部菜单以及快捷服务。`getAllApps` 的部分记录会直接携带学校应用凭据字段。服务端不得原样转发这些字段。

## 用户信息

```http
GET /berserker-base/user
```

可用于获取当前登录账号的显示名和校园卡账户标识。本地项目只应使用当前会话必需字段，不保存或返回身份证号、手机号、银行卡尾号等个人信息。

## 校园卡余额

```http
GET /berserker-app/ykt/tsm/queryCard
```

关键字段：

```json
{
  "code": 200,
  "data": {
    "retcode": "0",
    "card": [
      {
        "cardname": "校园卡",
        "account": "******1234",
        "db_balance": 6916,
        "unsettle_amount": -3970,
        "debitamt": 0,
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

金额字段单位为分。当前学校一卡通配置为 `type=0`，页面展示余额为：

```text
db_balance + unsettle_amount + sum(accinfo[].balance)
```

`debitamt` 为负时不能当作待缴金额。卡号只应返回脱敏值。

## 月度收支

日期范围格式为 `YYYY-MM-DD HH:mm:ss`。

```http
GET /berserker-search/statistics/turnover/count?timeFrom=2026-12-01%2000:00:00&timeTo=2026-12-31%2023:59:59
```

响应：

```json
{
  "code": 200,
  "data": {
    "income": 263000,
    "expenses": 634267
  }
}
```

金额单位为分。省略日期范围时接口会统计全部历史数据，因此客户端查询月份时必须显式传范围。

## 每日支出

```http
GET /berserker-search/statistics/turnover/sum/user
  ?dateStr=2026-12
  &dateType=month
  &statisticsDateStr=day
  &type=2
```

`type=2` 表示支出，`type=1` 表示收入。响应 `data` 是以日期为键、金额为分值的对象。

## 支出分类

```http
GET /berserker-search/statistics/turnover
  ?type=2
  &timeFrom=2026-12-01%2000:00:00
  &timeTo=2026-12-31%2023:59:59
```

示例分类包括“二维码支付”和“消费”。同样应在请求月份时传日期范围，否则返回全部历史分类汇总。

## 交易流水

```http
GET /berserker-search/search/personal/turnover
  ?size=20
  &current=1
  &timeFrom=2026-12-01%2000:00:00
  &timeTo=2026-12-31%2023:59:59
```

页面可用字段：

- `effectdateStr`：入账时间，缺失时回退 `jndatetimeStr`。
- `tranamt`：金额，单位为分。
- `typeFrom=2`：支出；`typeFrom=1`：收入。
- `resume`：商户或项目名称。
- `consumeTypeName`：消费分类。

`remark` 可能包含银行卡流水号、POS 号、商户订单号等敏感信息，不应原样返回浏览器。

## 本地实现

浏览器登录 `/user` 后，可使用以下本地只读代理：

```http
GET /api/user/card/overview?month=2026-12
GET /api/user/card/transactions?month=2026-12&current=1&size=20
```

两个接口都要求 `X-School-Token`，并按 token 调用学校接口。返回值：

- 校园卡余额和脱敏卡号；
- 月度收入、支出、每日支出和分类汇总；
- 商户、时间、分类和金额脱敏后的分页流水；
- 不返回姓名、学号、完整卡号、身份证、手机号、银行流水号或原始备注。

前端入口为 `/user/card`，并按顺序先加载余额和汇总，再加载交易流水，避免同时向学校接口并发请求。

## 可继续扩展

- 校园卡低余额提醒和 webhook。
- 月度/学期消费预算与超支提醒。
- 食堂、超市、水电等消费分类趋势。
- 宿舍电费充值与校园卡消费统一时间线。
- 网费项目 `feeitemid=408` 的只读账户状态查询。

校园卡充值、网费支付、银行卡绑定和密码修改属于资金或敏感账户操作，不应在没有明确授权、金额上限、二次确认和审计记录的情况下自动化。
