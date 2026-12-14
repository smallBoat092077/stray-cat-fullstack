# UAT / 生产配置漂移与验收盲区清单

> 版本：v1.0　生成：2026-11-15　来源：生产「首页内容保存 3013」事故复盘
> 状态：**只读盘点文档** —— 本轮只采集事实、只写文档，**未对 UAT 或生产执行任何配置变更**
> 配套：`首页内容保存失败-内容安全校验修复方案.md`（S1 已执行）、`生产部署与花纹识别-验证报告.md`

---

## 1. 为什么要这份清单

2026-11-15 生产后台新增热点轮播连续 5 次报「内容安全校验暂不可用」，而同一份代码在 UAT 的 35 条回归用例全 PASS。事后查明：

- 生产有 `/opt/stray-cat/config/application.yml` 把 `wechat.msg-sec-check` 覆盖成 `enabled=true / strict=true`；
- UAT **根本没有这个文件**，走 jar 内默认 `enabled=false`，整条内容安全链路从未执行；
- 更隐蔽的是，UAT `app.env` 里明明白白写着 `MSG_SEC_CHECK_ENABLED=true`，看起来「配置一致」，实际因为变量命名不符合 Spring 松散绑定规则而**完全不生效**。

也就是说：**两边都「看起来配了内容安全」，实际一边关、一边开，验收脚本测的是关的那条分支**。这类盲区不会报 FAIL，只会漏测，危害比显性 bug 更大。

---

## 2. 先讲清楚配置是怎么生效的

四层，按优先级从低到高：

| 层 | 位置 | 说明 |
| --- | --- | --- |
| L1 | jar 内 `stray-cat-server/src/main/resources/application.yml` | 默认值。有的是**硬编码**（如 `enabled: false`），有的是 `${ENV_VAR:default}` 占位符（如 `recognizer.enabled`） |
| L2 | 容器环境变量 `app.env` / compose `environment` | 只对 **L1 里有占位符**的属性，或能被 Spring 松散绑定命中的属性生效 |
| L3 | 宿主机挂载的 `config/application.yml` | **生产独有，UAT 无此文件**。Spring 对外部配置是「按属性逐条合并」，不是整文件替换，所以 L1 未列出的项继续沿用 |
| L4 | compose `environment:` 显式覆盖 | 两边都有少量 |

**Spring 环境变量松散绑定规则**：属性名转大写、`.` 与 `-` 转 `_`，且**顶级前缀必须保留**。

| 属性 | 能命中的环境变量 | 命不中的 |
| --- | --- | --- |
| `wechat.msg-sec-check.enabled` | `WECHAT_MSG_SEC_CHECK_ENABLED` | ❌ `MSG_SEC_CHECK_ENABLED` |
| `wechat.msg-sec-check.strict` | `WECHAT_MSG_SEC_CHECK_STRICT` | ❌ `MSG_SEC_CHECK_STRICT` |
| `file.upload-path` | `FILE_UPLOAD_PATH` ✅ | — |
| `logging.level.com.straycat` | `LOGGING_LEVEL_COM_STRAYCAT` | ⚠️ `LOG_LEVEL`（疑似无效，未证实） |

代码里的 `@Value("${wechat.msg-sec-check.enabled:true}")` 默认值虽是 `true`，但 L1 的 yml 显式写了 `false`，所以最终以 yml 为准。

---

## 3. 事故复盘：3013 是怎么穿过 UAT 的

| 环节 | UAT | 生产（事故时） |
| --- | --- | --- |
| L1 jar 默认 | `enabled=false / strict=false` | 同左 |
| L2 `app.env` | `MSG_SEC_CHECK_ENABLED=true` / `MSG_SEC_CHECK_STRICT=false` → **死变量，无效** | 无此键 |
| L3 外部 `config/application.yml` | **文件不存在** | `enabled=true / strict=true`（注释「提审前改 true」） |
| **实际生效** | **`false / false` → `check()` 第一行直接 return** | **`true / true`** |
| 后果 | 35 条用例里所有 `check()` 调用点全是空跑 | admin 假 openid → 40003 → `fail()` 按 strict 抛 3013 → 内容位写库前中断 |

生产日志实证（近 24h 5 次，全部 `user=3`）：

```
msg_sec_check errcode=40003 errmsg=invalid openid
业务异常: 内容安全校验暂不可用，请稍后再试
```

`小程序后台配置核对清单.md` 里虽然写了「3013 = strict=true 且检测接口挂了」和「40003 = 测试账号用了假 openid」，但两条是分开列的，没有覆盖「**管理员账号本身就是假 openid**」这个组合。

---

## 4. 逐项差异矩阵

> 值已脱敏。「改变分支」= 该差异会让同一份代码走不同 if/降级路径，属于必须专门验收的项。

### 4.1 内容安全（本次事故区）

| 配置项 | UAT 生效值 | 生产生效值 | 机制 | 改变分支 | UAT 覆盖 | 盲区 |
| --- | --- | --- | --- | --- | --- | --- |
| `wechat.msg-sec-check.enabled` | **false** | **true**（S1 后仍 true） | L1 默认 / L3 外部 yml | ✅ 整个 `check()` 是否执行 | ❌ 从未执行 | **极高** |
| `wechat.msg-sec-check.strict` | false | **false**（S1 由 true 改回） | L1 / L3 | ✅ `fail()` 是放行还是抛 3013；`review` 是否拦截 | ❌ | **高**（本次已止血，但代码分支仍无用例） |
| `MSG_SEC_CHECK_ENABLED` / `MSG_SEC_CHECK_STRICT` | env 里有，**死变量** | 无 | L2 命名不匹配 | 无（但仍误导人） | — | 中：造成「看起来已对齐」的错觉 |

### 4.2 订阅消息（差异最大的一组）

| 配置项 | UAT | 生产 | 改变分支 | 盲区 |
| --- | --- | --- | --- | --- |
| `WX_SUBSCRIBE_STATE` | **`formal`** | **`trial`** | ✅ 订阅消息跳转的小程序版本 | **高**：UAT 永远验不到 trial 路径；正式版发布时生产必须改回 formal |
| `WX_TPL_CO_ADOPTION_INVITE` / `CO_ADOPTION_RESULT` | 未配置 | **已配置** | ✅ 共同领养是否真发微信订阅消息 | 高 |
| `WX_TPL_FIELD_*`（10 个字段名映射） | 未配置 | **已配置** | ✅ 模板槽位字段名；填错会真发失败 | 高：UAT 走「留空 → 只写站内消息」的优雅降级，字段名错误只有生产会暴露 |
| `WX_TPL_CAMPAIGN_REMINDER` / `WX_TPL_LOST_CAT_CLUE_NEW` | 未配置 | 未配置 | — | 一致，**不是盲区**：两边都退化为纯站内消息 |
| `springdoc` / `knife4j` | L1 默认 **开启** | L3 外部 yml **关闭** | ✅ 公网接口文档暴露面 | 中：UAT 无法验证「关掉后不影响业务」 |

> 结论：UAT 的订阅消息验收本质是「**站内消息入库 + 模板未配置时优雅跳过**」，生产跑的是「**真实微信模板推送 + 具体字段名**」。二期 B 组 16 条线索用例里 E1 验到的 `user_message` 收件人/页面/bizId 是站内部分，微信侧一条都没验过。

### 4.3 花纹识别

| 配置项 | UAT | 生产 | 说明 |
| --- | --- | --- | --- |
| `RECOGNIZER_ENABLED` | true（env 第 89 行） | true（2026-11-15 部署追加） | 一致 ✅ |
| `RECOGNIZER_BASE_URL` | `http://recognizer:8000` | 同左 | 一致 ✅ |
| `MATCH/MANUAL/MARGIN_THRESHOLD` | env 显式 0.85 / 0.70 / 0.05 | **走 L1 默认** 0.85 / 0.70 / 0.05 | 当前数值一致，但**表达方式不同**：日后有人改 jar 默认值，生产会跟着变、UAT 不变，静默分叉 |
| `MATCH_TIMEOUT_MS` | env 显式 8000 | L1 默认 8000 | 同上 |
| 识别容器端口 | `127.0.0.1:8002:8000` | `127.0.0.1:8001:8000` | 已收口，一致 ✅ |
| `cat_feature` 样本 | UAT 有评测样本 | 生产 3 条验证样本（2026-11-15 登记） | 样本集不同，阈值标定不可直接互推 |

### 4.4 基础设施 / 可观测性

| 配置项 | UAT | 生产 | 影响 |
| --- | --- | --- | --- |
| `config/application.yml` | **文件不存在** | 存在，覆盖 8 类属性 | **根盲区**：UAT 缺少「外部覆盖」这一整层，任何只靠 L3 生效的行为都无法在 UAT 复现 |
| `file.upload-path` | `FILE_UPLOAD_PATH=/opt/stray-cat/uploads`（env，有效） | L3 yml 绝对路径 | 值一致 ✅ |
| `spring.datasource.hikari` | L1 默认 **5 / 20** | L3 覆盖 **2 / 10** | 并发与连接池耗尽行为不同 |
| `logging.level.com.straycat` | L1 默认 debug（`LOG_LEVEL=INFO` 疑似无效，日志里仍见 SQL stdout） | L3 info + `ContentSecurityServiceImpl: debug` | 生产排障可用日志更少；UAT 的 DEBUG 结论不能照搬 |
| `mybatis-plus.log-impl` | L1 `StdOutImpl`（SQL 连参数打屏） | L3 `Slf4jImpl` | 生产不会把用户内容刷进 journal |
| 主机资源 | 2 核 / 1.7G / swap 1.8G / 同机 growth-* 项目 | 干净独立机 | **已实证**：同一份 jar，UAT 识别 P50 1.47s / P95 7.16s，生产 P50 0.181s / P95 0.250s。**UAT 性能数据不可外推生产** |

### 4.5 网络与入口

| 项 | UAT | 生产 |
| --- | --- | --- |
| 入口 | 裸 IP `47.97.253.32` + HTTP 8082/8083 | 域名 `straycat.fun` + HTTPS 443 |
| 合法域名校验 | 真机调试可跳过；**体验版关调试必被拦** | 合法域名，关闭调试可用 |
| 小程序 `app.js` 默认 baseUrl | 需注入 `apiBaseOverride` | 默认生产域名，**不得注入** |
| 结论 | 只能在真机调试下验 | 「体验版关调试」这条真实用户路径**只能在生产/正式域名验** |

---

## 5. 高危盲区 TOP 5（按优先级）

**B1｜外部配置层缺失（根因）**
UAT 没有 `config/application.yml`，而生产所有关键开关都在这层。→ 建议：UAT 建一份同结构、值对齐（除环境固有差异）的外部配置，让「覆盖」这件事本身进入回归范围。**本轮未执行，需单独授权。**

**B2｜内容安全开关名不副实**
UAT `MSG_SEC_CHECK_ENABLED=true` 是死变量，实际 `enabled=false`。→ 建议：要么改成 `WECHAT_MSG_SEC_CHECK_ENABLED`，要么删掉这两个误导性变量；并在 UAT 打开 `enabled=true / strict=false` 后补一组用例（后台内容保存、线索提交、评论、昵称）。

**B3｜订阅消息真实推送未在 UAT 覆盖**
生产 12 个模板 + 10 个字段映射，UAT 全空。→ 建议：至少在 UAT 配 1 个真实模板 ID 跑通「微信接口调用 → 模板字段填充 → errcode」链路，或在生产低峰做一次单条订阅消息实测并留日志证据。注意 `WX_SUBSCRIBE_STATE` 两边 formal/trial 不同。

**B4｜strict 类开关的 fail-closed 风险**
`strict=true` 时任何微信侧故障会让全站 UGC（评论/打赏/寻猫/线索/领养/昵称）集体失败。→ 建议：UAT 增加「模拟微信接口不可用」的故障注入用例，断言业务仍可用且日志留痕；把「何时允许 strict=true」写进发布 SOP。

**B5｜性能与资源不可外推**
UAT 与生产资源差一个量级。→ 建议：性能达标结论只以生产实测为准；UAT 结果标注「仅作趋势对照」，并在报告里显式带上当次 `uptime / free / swap` 快照。

---

## 6. 可打勾检查清单

### 每次 UAT 验收前
- [ ] 打印**生效值快照**（不是读 `app.env` 文本）：`enabled / strict / RECOGNIZER_ENABLED / 阈值 / WX_SUBSCRIBE_STATE / hikari`；
- [ ] 确认 UAT 是否有 `config/application.yml`，若有则与生产逐项 diff；
- [ ] 确认所有 `xxx_ENABLED` 类环境变量能被 Spring 松散绑定命中（顶级前缀完整），否则视为死变量；
- [ ] 记录当次 `uptime / free -h / swap / docker stats`，性能数据附快照；
- [ ] 明确本次用例覆盖的是「检测开启」还是「检测跳过」分支。

### 每次生产发布前
- [ ] 逐项 diff 生产 `config/application.yml` 与部署模板 `stray-cat-deploy/config.application.yml`，差异必须有书面理由；
- [ ] 核对生产 `app.env` 与 UAT `app.env` 键名差异表（本次发现生产缺 10 个键、UAT 缺 12 个键）；
- [ ] 确认 `strict` 当前值与发布阶段匹配（日常 false；提审如需 true，先确认所有调用者 openid 有效）；
- [ ] 确认 `WX_SUBSCRIBE_STATE` 与当前小程序版本一致（体验版 trial / 正式版 formal）；
- [ ] 备份 `application.yml` / `app.env` / `docker-compose.yml` / jar / 数据库；
- [ ] recreate 或 restart app 后**必须 restart web**（nginx 固化 upstream IP），并等迁移日志完成再放流量。

### 提审 / 发正式版前
- [ ] 内容安全真实微信链路实测（真实 openid 用户提交，日志出现「内容安全通过」）；
- [ ] 12 个订阅模板逐个实测微信侧 errcode=0，`WX_TPL_FIELD_*` 字段名与后台模板一致；
- [ ] `mediaCheckAsync` 图片内容安全专项（此前已列为待办，未做）；
- [ ] `initPrivacy()` 弹窗文案补相机权限（真机验收清单 E4，本轮按用户选择未改）；
- [ ] 体验版**关闭调试**走一遍完整路径（合法域名校验只在生产/正式域名能验）。

---

## 7. 建议补的自动化断言（只写建议，未执行）

1. `uat-test-20261109/phase2-uat-test.mjs` 增加 C 组「配置快照」用例：调用一个只读接口或脚本，输出关键开关生效值并与期望值比对，任何漂移直接 FAIL。
2. 增加「内容安全开启 + 无效 openid」用例：断言不再返回 3013、只留 WARN、内容能入库。
3. 增加「微信接口不可用」故障注入用例：断言 `strict=false` 下业务继续可用。
4. 增加「后台内容保存 + 内容安全开启」用例，覆盖本次事故组合。
5. 发布脚本里加 `preflight`：自动 diff 两套外部配置，输出差异清单并要求人工确认。

---

## 8. 本轮边界

- 只做只读采集与文档输出，**未改 UAT 配置、未改生产数据、未改代码、未部署任何制品**；
- 未执行「UAT 配置对齐」「清理假 openid」（用户本次未授权）；
- 生产唯一变更是 S1 的 `strict: true → false`，见 `首页内容保存失败-内容安全校验修复方案.md`；
- 不提审、不发正式版。

---

## 附录：本次采集的命令口径

- 生产：`root@47.95.149.170`，`/opt/stray-cat/{config/application.yml,app.env,docker-compose.yml}`，容器 `straycat-*`
- UAT：`root@47.97.253.32`，`/opt/stray-cat-sit/stray-cat-deploy/{app.env,docker-compose-sit.yml}`，容器 `straycat-sit-*`
- jar 默认值：`stray-cat-server/src/main/resources/application.yml`（本地仓库，2026-11-15 版本）
- 所有密钥、AppID、模板 ID 值均未写入本文档
