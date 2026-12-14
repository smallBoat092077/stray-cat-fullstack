# 寻猫广场 / 投喂页区域查询无数据修复 · UAT 验证报告

> 日期：2026-11-17 · 环境：UAT（47.97.253.32，Docker compose）
> 对应方案：《寻猫与投喂区域查询无数据修复-功能设计方案》v1.0（D1-D2 用户审核通过）

## 1. 诊断结论

**纯存量数据缺区域码，非代码 bug**。区域功能 11-17 上线，此前发布的数据无码：

| 数据 | 总量 | 有区域码 | 说明 |
|---|---|---|---|
| 寻猫启事 | 2 | 0 | 均 11-15 发布 |
| 猫咪（含投喂关联） | 22 | 1 | 多为 11-15 前 |
| 猫咪（新上报 11-17） | 2 | 2 | 有码，故猫咪页能查到 ✅ |

前端三页传参、后端三处过滤逻辑均核对正确。发布链路（小程序带码 + 后端兜底补码）完整，新数据不漏，本次未改动。

## 2. 部署记录

| 项 | 内容 |
|---|---|
| 后端 jar md5 | `69e0abc0a46182e167352fa750f1626e`（本地与 UAT 一致） |
| 备份 | `stray-cat-server-1.0.0.jar.bak.20261117-backfillregion` |
| 部署 | `--force-recreate app` + `restart web`（SOP） |
| DDL | 无（仅新增管理接口 + 更新存量行） |

## 3. 专项测试结果：13 PASS / 0 FAIL

脚本：`uat-test-20261109/region-backfill-uat-test.mjs`

| 用例 | 结果 | 证据 |
|---|---|---|
| TC-00 管理员登录 | PASS | code=200 |
| V8a/b 匿名回填被拒 | PASS | code=1006 |
| V1 猫咪区域回填 | PASS | `total=8, filled=6, skipped=2` |
| V2 猫咪回填幂等 | PASS | 二次 `filled=0` |
| V3 寻猫启事区域回填 | PASS | `total=2, filled=1, skipped=1` |
| V4 寻猫回填幂等 | PASS | 二次 `filled=0` |
| **V5 寻猫页按武汉查询** | PASS | count=1（补码前 0）✅ |
| **V6 投喂页按武汉查询** | PASS | **count=19（补码前 0）** ✅ |
| V7 无坐标保持未归属 | PASS | 未归属 2/10（北京测试点等） |
| V9a 猫咪页区域回归 | PASS | total=5 |
| V9b stats 回归 | PASS | `{total:10, adoptable:1}` |
| V9c 地点名修复回归 | PASS | locationName=湖北省武汉市洪山区文治街69号 |

## 4. 已知限制（如实记录）

**逆地理负缓存影响回填**：`GeoServiceImpl` 对解析失败坐标做 1 小时负缓存。杭州启事（id=1，坐标 `30.2741,120.1551`）skipped，经核实腾讯直调该坐标**能正常解析**（浙江省杭州市拱墅区），但后端接口返回 `success=false`——是此前诊断时该坐标的一次偶发失败被负缓存。微调到 `30.2742,120.1552` 立即解析成功（city=330100），证实为负缓存命中。

- **影响**：恰好命中负缓存的坐标在回填时被跳过；缓存 1 小时后自动恢复，届时重跑回填接口即可补上。
- **本次未改**：负缓存策略属既有设计，改它超出本方案范围；且核心问题（武汉数据、投喂 19 条）已解决。
- **建议（可选后续）**：若希望回填 100% 覆盖，可在回填接口对 skipped 的记录延迟重试，或提供强制刷新缓存参数。真机上若发现个别老数据仍查不到，等 1 小时重跑回填即可。

## 5. 改动文件清单

**后端**：`AdminCatController.java`（+`/admin/cat/backfill-region`）、`AdminLostCatController.java`（+`/admin/lost-cat/backfill-region`，注入 GeoService/Slf4j）。仅两个管理接口，无 DDL、无小程序改动。

## 6. 生产部署前置清单（待授权）

1. 备份生产 jar
2. 上传新 jar（md5 `69e0abc0a46182e167352fa750f1626e`）
3. `--force-recreate app` + `docker restart straycat-web`（SOP）
4. 冒烟：迁移日志正常、502=0
5. **依次执行一次** `/admin/cat/backfill-region` 与 `/admin/lost-cat/backfill-region`（需管理员 token）
6. 生产验证：寻猫页/投喂页按区域能查到；个别 skipped 的等 1 小时后重跑

> 注意：生产此前未部署任何区域功能（含上一轮地点名修复）。若要让生产真正具备区域查询能力，需一并部署累积的所有后端改动 + 区域字典同步（`/admin/region/sync`，3622 条）。详见此前各轮 UAT 报告。
