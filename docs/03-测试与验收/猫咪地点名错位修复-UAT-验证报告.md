# 猫咪地点名错位修复 · UAT 验证报告

> 日期：2026-11-17 · 环境：UAT（47.97.253.32，Docker compose）
> 对应方案：《猫咪地点名错位修复-功能设计方案》v1.0（D1-D4 全推荐，用户审核通过）

## 1. 部署记录

| 项 | 内容 |
|---|---|
| 后端 jar md5 | `622235967d674d356fd585860b5b5271`（本地与 UAT 一致） |
| 备份 | UAT 原 jar → `stray-cat-server-1.0.0.jar.bak.20261117-locname` |
| 部署 | `--force-recreate app` + `docker restart straycat-sit-web`（SOP） |
| DDL 迁移 | 启动日志确认 `ALTER TABLE cat_profile ADD COLUMN location_name ...` 执行成功，幂等 |

## 2. 专项测试结果：10 PASS / 0 FAIL

脚本：`uat-test-20261109/location-name-uat-test.mjs`

| 用例 | 结果 | 证据 |
|---|---|---|
| TC-00 管理员登录 | PASS | code=200 |
| V2a 猫咪列表含 locationName | PASS | id=23 locationName=湖北省武汉市洪山区文治街69号 |
| V2b 猫咪详情含 locationName | PASS | 同上 |
| V2c 投喂任务详情含 locationName | PASS | taskId=30 locationName=湖北省武汉市江夏区湖新路 |
| V3 回填接口执行 | PASS | 首次 `total=10, filled=5, skipped=5` |
| V4 回填幂等 | PASS | 二次 `filled=0` |
| V6 存量回填后有值 | PASS | 有地址 5/10，样例地址正确 |
| V-SEC 匿名回填被拒 | PASS | code=1006 |
| V9a stats 回归 | PASS | `{total:10, adoptable:1}` |
| V9b 区域过滤回归 | PASS | cityCode=420100 → total=2 |

## 3. 关键发现

1. **首轮 V2b FAIL 是脚本路径错误**（误用 `/cat/detail/{id}`，实际接口是 `/cat/{id}`），修正后全 PASS；非代码缺陷。
2. **回填 10 只中 5 只成功、5 只 skipped**：腾讯 geocoder 对部分测试坐标（如北京天安门 `39.9042,116.4074`、武汉若干测试点）返回 ad_info 但 `result.address` 为空。属数据质量/第三方覆盖问题，非代码 bug；这些猫详情/导航走 `locationDesc` 兜底，符合方案降级设计。
3. 用户重报的「三条」（id=23）回填成功，地址 `湖北省武汉市洪山区文治街69号`，与用户描述的洪山区一致——侧面印证上一轮"选点判到武昌区"是坐标落点问题，重报后坐标准确。

## 4. 改动文件清单

**后端**：`DatabaseMigration.java`、`sql/init.sql`（DDL 双写）、`CatProfile.java`、`FeedingTask.java`、`FeedingTaskServiceImpl.java`（fillDisplayInfo 带出）、`GeoResultVO.java` + `GeoServiceImpl.java`（解析 result.address）、`AdminCatController.java`（新增回填接口）。

**小程序**：`pages/cat/report.js`（提交带 locationName，剔除占位文案）、`pages/cat/list.wxml`、`pages/cat/detail.wxml`、`pages/cat/navigate.js|wxml`、`pages/feeding/detail.js|wxml`、`pages/feeding/list.wxml`。

## 5. 生产部署前置清单（待授权）

1. 备份生产 jar
2. 上传新 jar 到 `/opt/stray-cat/app/`（md5 `62223596...`）
3. `--force-recreate app` + `docker restart straycat-web`（SOP）
4. 冒烟：迁移日志有 location_name、detail/list 接口带字段、502=0
5. **执行一次** `/admin/cat/backfill-location-name`（需管理员 token，回填存量真实地址）
6. 真机验证：猫咪详情/列表/导航、投喂详情/导航地点名正确

## 6. 端侧待验证（微信开发者工具重编译）

- 猫咪详情/列表位置行三态显示（真实地址 · 描述 / 仅地址 / 仅描述）
- 猫咪导航 `wx.openLocation` 地图地点名显示真实地址
- 投喂详情地点行与导航同上
- 新上报一只猫（地图选点），确认 locationName 正确入库与展示
