# 花纹识别三期 · UAT 验证报告（v1.0）

> 日期：2026-11-16 ｜ 环境：UAT `47.97.253.32`（Docker）
> 范围：三期「真实实拍治本」服务端改造 + 后台样本管理；**不含生产**，未动生产任何代码/配置/数据。

## 1. 部署内容

| 端 | 变更 | 方式 |
|---|---|---|
| Python 识别服务 | `main.py`（分组匹配 + `/delete`）、`recognizer.py`（权重/算子参数化）、`database.py`（描述子格式泛化 + 删除重建索引） | `docker cp` + `docker commit` + `--force-recreate recognizer`（新镜像 sha256 `2c7316a9…`） |
| Java app | `RecognizerAdminController`（原图落盘 + image_url + 删除接口）、`RecognizerClient`（register 传 image_url + deleteFeature）、`RecognitionAsyncService`（日志补诊断字段 + 口径标注） | 挂载 jar 直接替换 + `docker restart app` |
| 后台 Vue | `RecognizerSample.vue`（删除按钮 + 采集规范提示）、`api/index.js`（removeSample） | dist 上传 webroot（`index-DYELQ24m.js`） |
| nginx | 部署后已按 SOP `restart web` | 无配置变更 |

备份：`/opt/stray-cat-sit/stray-cat-deploy/backup/phase3-20261116-002052/`（旧 jar + 3 个旧 .py）。

## 2. 专项用例（`phase3-uat-test.mjs`）：15 PASS / 0 FAIL

- **B01–B02** 登记 2 张样本，返回 `featureId + imageUrl`（`/uploads/recognizer/{catId}/uuid.jpg`）；
- **C01–C03** 列表 `image_url` 非空、指向 recognizer 目录、原图经 nginx `/uploads` 200 可访问（落盘成功）；
- **D01–D03** 同猫多图分组匹配：`catIds=4,5` 无重复占位、top1 命中 cat 4、候选数 ≤ topK；
- **E01–E03** 删除样本成功、`totalFeatures` 回落、重复删除幂等报错；
- **F01** 清理测试数据，`totalFeatures` 回到前置值 10（快照 8 条 cat4 + 2 只猫）。

## 3. 回归

| 套件 | 结果 | 基线 |
|---|---|---|
| `phase2-uat-test.mjs` | 35 PASS / 0 FAIL / 1 KNOWN_LIMIT | 持平 |
| `perf-optimization-uat.mjs` | 10 PASS / 0 FAIL（P09 异步补写 `similarity=0.9783`，P10 `cat_id` 仍为任务猫） | 持平 |

## 4. `/match` 诊断字段实测

```json
{"cat_id":4,"similarity":1.0,"global_cos":1.0,"local_score":1.0,
 "good_matches":388,"inliers":388,"descriptor":"ORB"}
{"cat_id":5,"similarity":0.1616,"global_cos":0.5256,"local_score":0.0056,
 "good_matches":3,"inliers":0,"descriptor":"ORB"}
```

识别服务日志：`descriptor=ORB`、启动预热 `warmed=true`、索引 10 条 / 384 维 / 闸门开启。

## 5. 已知限制与后续

1. **网格搜索待真实样本**：`eval/real-samples/<cat_id>/`（每猫 ≥3 张多角度实拍）就绪后跑 `python eval/run_eval.py --grid`，用数据重标定 `LOCAL_WEIGHT / Lowe / RANSAC` 与三阈值；样本不足前任何调参都是纸上谈兵。若 ORB 无分离带，按 D1 切 `DESCRIPTOR=AKAZE/SIFT` 重跑（代码已支持，无新依赖）。
2. **端侧止血 A**：`detail.js/wxml` 低置信展示候选已改完，需重新上传体验版真机验证（本次部署只覆盖服务端）。
3. **阈值**：UAT/生产阈值维持 `0.85/0.70` 不变，等网格搜索出分离带后统一重标定（禁止单独下调 0.70）。
4. `application.yml` 阈值字段与 `RECOGNIZER_*` 环境变量：重标定后一并更新。

---

## 6. 生产发布记录（2026-11-16 00:35，用户授权「直接部署生产环境」）

| 步骤 | 结果 |
|---|---|
| 备份 | `/opt/stray-cat/backup/phase3-20261116-003507/`（旧 jar + 3 旧 .py + admin dist） |
| Python | `docker cp` 3 个 .py + `docker commit`（新镜像 sha256 `8b87896d…`）+ `--force-recreate recognizer` |
| Java | jar 挂载替换 `/opt/stray-cat/app/stray-cat-server-1.0.0.jar` + `restart app` |
| 后台 | dist 上传 `/opt/stray-cat/nginx/webroot/admin/` |
| SOP | 部署后已 `restart web`（防 nginx 固化旧 upstream IP 502） |

**冒烟（只读，零写库）**：
- recognizer：`/health` 200、stats `total_features=4 / index_size=4 / feature_dim=384 / gate_enabled=true / usable_features=4`、启动预热 `warmed=true`、`descriptor=ORB`；
- app：ERROR=0，迁移日志「home_content / lost_cat_post / feeding_record / lost_cat_clue 已就绪」；
- 公网：`/api/feeding/recognize/config` 200（`enabled=true, 0.85/0.70, topK=3`）、`/admin/` 200、`/uploads` 200、nginx 502=0；
- 新路由探针：`POST /api/admin/recognize/samples/999999/delete` 未带 token → `code=1006 未授权`（路由已生效、鉴权拦截，样本数部署前后均为 4）。

**生产阈值**：维持 `0.85/0.70` 未变；等真实多角度样本跑 `--grid` 重标定后统一更新。
