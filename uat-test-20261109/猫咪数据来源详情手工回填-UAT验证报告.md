# 猫咪数据来源详情页手工回填 — UAT 验证报告

日期：2026-11-23

## 一、验证环境

- UAT 后端：`http://47.97.253.32:8082/api`（jar md5 `560d36f916ba015590fd33f866785090`，已替换并 `--force-recreate --no-deps app`）
- UAT 后台：`http://47.97.253.32:8083/admin/#/cat-source`（新资源 `CatSourceList-BvsQ1TnK.js`，web 已重启，HTTP 200）
- 部署前备份：`/opt/stray-cat-sit/stray-cat-deploy/backup/pre-backfill-20261123_100404/`（旧 jar + admin webroot tar）
- 代码提交：`11220a6`（主仓库 `stray-cart-prod` 分支，本地未推）

## 二、验证范围与结果

### 1. 接口层（`cat-source-backfill-uat.mjs`）：17 PASS / 0 FAIL

| 用例 | 结果 |
|---|---|
| 创建测试线索、初始三字段为空 | PASS |
| 回填作者 / 原文地点 / 发布时间保存成功 | PASS |
| 详情接口三字段正确返回 | PASS |
| 列表接口三字段同步更新 | PASS |
| 空字符串可清空字段（存 null） | PASS |
| 非法时间格式被拦截（code=2001） | PASS |
| 匿名访问被拦截（code=1006） | PASS |
| 普通用户访问被拦截（code=1007） | PASS |
| 已上报线索禁止回填（提示「该线索已上报」） | PASS |
| 操作日志 `CAT_SOURCE_BACKFILL` 写入 2 条 | PASS |
| 回填不改变审核状态（status 仍为 0） | PASS |

### 2. 浏览器 UI（`cat-source-backfill-ui.mjs`）：6 PASS / 0 FAIL

| 用例 | 结果 |
|---|---|
| 详情页标题显示「来源信息（可回填）」 | PASS |
| 作者 / 原文地点 / 发布时间均为可编辑输入框 | PASS |
| 填写后点击「保存来源信息」提示成功 | PASS |
| 关闭再打开，回填值持久保留 | PASS |
| 已上报线索不显示输入框与保存按钮 | PASS |
| 已上报线索仍以文本展示已回填作者 | PASS |

截图：
- `output/uat_cat_source_backfill_before_save.png`（填写后、保存前）
- `output/uat_cat_source_backfill_detail.png`（保存后重新打开）
- `output/uat_cat_source_backfill_reported.png`（已上报只读态）

## 三、验收结论

- 详情页手工回填功能满足需求：三个字段可编辑、可清空、可持久化，列表同步展示。
- 权限与状态边界生效：仅管理员可操作；已上报线索前后端双重只读拦截。
- 审核状态、分类、审核意见、上报目标均未被回填接口触碰；审计日志完整。
- UAT 测试线索与临时普通用户已删除；操作日志作为审计记录保留（指向已删除测试线索）。
- 生产环境**未部署**本次改动，等待用户单独授权并按流程先备份后发布。
