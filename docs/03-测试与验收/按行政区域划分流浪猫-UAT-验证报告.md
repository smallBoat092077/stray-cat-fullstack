# 按行政区域划分流浪猫 - UAT 验证报告（v1.0）

> 日期：2026-11-17 ｜ 方案：《按行政区域划分流浪猫-功能设计方案.md》v1.0（已审核，D6 切换到市重查 / D7 按猫区域过滤）
> 环境：UAT `47.97.253.32`（Docker）｜ 生产未部署
> 拍板回顾：D1 内置国标数据只读；D2 腾讯逆地理编码（用户提供 key）；D3 默认过滤区级；D4 存量全部口径可见 + 后台补归属；D5 后端代理

---

## 1. 交付内容

| 端 | 内容 |
|---|---|
| Java | `region` 表 + `cat_profile`/`lost_cat_post` 各 3 列（DatabaseMigration）；`RegionService`（tree/children/sync/resolveCodes）；`GeoService`（逆地理编码代理 + 4 位小数缓存 7 天/负缓存 1h）；`/region/tree`、`/region/children`（免登 GET）、`/geo/reverse`（需登录）；三列表接口区域过滤（区>市>省口径）；上报/发布接收区域码 + 后端坐标兜底补码；管理员归属修正（猫/寻猫） |
| 小程序 | `components/region-picker`（定位默认区级、静默降级、三级级联、直辖市下沉、手选记忆、空态引导「切换到市/查看全部」）；猫咪/投喂/寻猫广场三页接入；流浪猫上报、寻猫发布选点后静默打区域码 |
| 后台 | 猫咪管理/寻猫审核「归属区域」列 + 「改区域」修正（el-cascader 懒加载树）；新「区域数据」页（条数统计 + 幂等同步） |

**配置口径**：复用路线规划的同一把 key（`tencent.map.key` / `TENCENT_MAP_KEY`），不新增配置项；未配置/无效时区域功能整体降级为「全部口径不过滤」，不阻断任何链路。

## 2. 开发过程中发现并修复的问题（全部 UAT 实测）

| 问题 | 根因 | 修复 |
|---|---|---|
| UAT `TENCENT_MAP_KEY` 是占位符（`your_*`），sync 报「key格式错误」 | 路线规划在 key 无效时退化直线，一直未暴露 | 用户重发真实 key，写入 UAT app.env + `--force-recreate app`（env_file 变化 restart 不生效） |
| 名称查码全 null：district API `name` 是「湖北」，geocoder 返回「湖北省」 | 两接口名称口径不一致 | sync 统一存 `fullname`（全称），码解析按名称查字典必然同源 |
| 直辖市区县查不到：腾讯对直辖市把 16 个区放 cities 数组，与 districts 同码被 INSERT IGNORE 吞掉 | 数据形状差异 | 四大直辖市（110000/120000/310000/500000）cities 行直接标记 level=3 |
| 清空归属不生效 | MyBatis-Plus `updateById` 默认忽略 null 字段 | 改 LambdaUpdateWrapper 显式 set null |

## 3. UAT 验证结果

**专项 `region-uat-test.mjs`：17 PASS / 0 FAIL**
- 区域同步 3622 条（幂等复跑 total 不变）；省级 34 条；湖北/武汉/洪山 三级树 420000/420100/420111；
- 直辖市：北京省级直接挂 16 个区级（无市级层）；
- `/geo/reverse` 武汉坐标 → 湖北省/420000 + 武汉市/420100 + 洪山区/420111；未登录被拒（1006）；
- 全部口径存量 8 只猫可见；不存在码过滤=0；归属修正后区/市级过滤命中；非法省码被拒；投喂列表按猫区域过滤生效（filtered 0 ≤ all 20）；寻猫过滤参数生效；复原为未归属成功。

**回归**（全部与基线持平）：二期 35 PASS / 0 FAIL / 1 KNOWN_LIMIT（首轮 1 个偶发 FAIL 复跑消失）；三期 15 PASS / 0 FAIL；性能 10 PASS / 0 FAIL；头像 12 PASS / 0 FAIL。

**部署记录**：UAT jar 挂载替换 + dist 上传 + app.env 替换 key + `--force-recreate app` + `restart web`（SOP）；备份 `backup/region-20261117-063816/`；迁移日志确认 `region` 表与 6 个业务列全部创建。

## 4. 生产部署前置（未部署）

1. `/opt/stray-cat/app.env` 需要追加 `TENCENT_MAP_KEY=<key>`（生产此前无此变量）；
2. key 授权：已实测从生产服务器调用腾讯 district 接口返回 `status:0`（key 对生产 IP 可用，无需控制台改动）；
3. 生产需执行一次 `/admin/region/sync`。

## 5. 验证方式说明

小程序端（区域筛选栏交互、定位默认、空态引导）为端侧 UI，接口层数据已在 UAT 全量验证；真机需重新上传体验版人工核验。
