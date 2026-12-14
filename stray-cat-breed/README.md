# 家养/纯血猫 外观品种推测服务（C 路线，1.4.4-c）

> 对应设计：`开发设计-品种识别C路线-高置信诚实拒识-待审核-20261207.md`
> 状态：**本地开发完成 / UAT 通过 / 未部署 / 未提审 / 未碰生产**
> 红线：模型/接口上线需单独授权 + 先备份；训练集为 CC BY-SA 4.0，商用上线前需单独评估「相同方式共享」约束。

## 1. 定位

与 1.4.3 花纹识别（`stray-cat-recognizer:8000`）**完全独立**的第二个识别服务：

| | 1.4.3 花纹识别 | 本服务（C 路线） |
|---|---|---|
| 目标 | 比对已登记流浪猫的花纹档案 | 外观品种推测（家养/纯种猫） |
| 模型 | ORB + FAISS + MySQL | MobileNetV3-Small（18 类）+ 原型余弦 |
| 依赖 | OpenCV / FAISS / PyMySQL | torch / torchvision / FastAPI |
| 容器 | `stray-cat-recognizer:8000` | `stray-cat-breed:8001` |
| Java 链路 | `RecognizerClient` | `BreedClient`（不复用、零耦合） |

两条链路零引用、零共容器、零共配置段。关掉任一个不影响另一个。

## 2. 核心设计：门限唯一口径在 Java

Python 服务**只做纯推理**，返回两个原始观测量：
- `top1p`：softmax top1 概率
- `proto_sim`：embedding 与全部 18 个原型的最大余弦相似度

**双门限判定在 Java `BreedPublicController`**：`top1p >= P(0.92) && proto_sim >= S(0.80)` 才 `matched`，否则 `unmatched`（诚实拒识）。

这样阈值只有一个配置来源（`stray-cat-server` 的 `breed.*`，可由 `app.env` 覆盖），避免一期花纹识别踩过的「Java / Python 双阈值漂移」坑；改门限不用重发模型容器。

> ⚠️ 推理路径必须与 POC 逐字对齐，见 `app/engine.py` 顶部注释。`proto_sim` 是**全部原型取 max**，不是「预测类原型」的相似度。任何漂移都会让 P/S 失去意义，UAT 有逐位数值对齐校验兜底。

## 3. 接口契约

### `GET /health`
```json
{"status":"ok","ready":true,"classes":18,"service":"stray-cat-breed","version":"1.4.4-c"}
```

### `POST /api/breed/recognize`（multipart，字段名 `file`）
成功（HTTP 200）：
```json
{
  "success": true, "degraded": false,
  "pred_class": "Ragdoll", "pred_index": 12,
  "pred_cn": "布偶猫", "pred_intro": "体型大、蓝眼、半长被毛…",
  "top1p": 0.93, "proto_sim": 0.86,
  "classes_version": "v2-18",
  "disclaimer": "根据外观推测，仅供参考，不能作为血统或领养决策依据",
  "unmatched_title": "这张没把握认出具体品种",
  "unmatched_desc": "很多家猫是田园猫或混血…认不出是正常情况"
}
```
降级（HTTP 200，`success=false`）：`{"success":false,"degraded":true,"message":"…"}`

**任何异常一律 HTTP 200 + 结构化降级，绝不返回 500**（与一期识别服务同口径）。Java 收到 `degraded=true` 会返回「识别服务暂不可用」。

## 4. 静态资源

`model/` 下三个文件随服务发布，加载时校验类别顺序与维度一致：
- `model_v2.pt`（4.24MB，18 类 MobileNetV3-Small，epoch 10）
- `prototypes_v2.json`（18×256 原型中心）
- `breeds_meta.json`（18 类中英文名、简介、免责声明、认不出文案）
- `labels_v2.json`（POC 原始标签，仅供核对）

来源：`.scratch/breed-poc-v2/work/`，md5 已对齐。

## 5. 本地启动

```bash
pip install -r requirements.txt
uvicorn app.main:app --host 127.0.0.1 --port 8001
# 或
docker build -t stray-cat-breed . && docker run -p 8001:8001 stray-cat-breed
```

UAT：`python uat/run_uat.py`（需服务已启动），结果写 `uat/uat_result.json`。

## 6. 审核口径（文案安全线，不可改）

- 对外统一「**外观品种推测**」「趣味识别」，绝不写「品种鉴定 / 血统认证 / 纯种判定」。
- 固定免责声明：「根据外观推测，仅供参考，不能作为血统或领养决策依据」。
- **不宣称准确率**、不写「科学鉴定」。
- 约 80% 的图会「认不出」，如实写成诚实的产品说明，而非缺陷。
- 结果页不出现「鉴定」「认证」，相似度只作「外观匹配度」展示。

## 7. 已知局限（如实标注）

1. **田园猫拒识未验证**：训练集只有纯种猫，无真实田园猫图。C 下田园猫大概率落入「认不出」，但上线前建议用真机实拍田园猫做一次人工抽查。
2. **个体分组为伪分组**：CatBreedsRefined 图片名是序号，无真实个体 ID，测试指标可能偏乐观。
3. **版权**：CC BY-SA 4.0，本地 POC/开发未触发分发义务；商用上线前单独评估或换 CC BY/CC0 数据源。

## 8. 红线声明

- ✅ 本次仅本地开发 + 本地 UAT：**未部署生产、未上传体验版、未提审、未改 1.4.3 任何线上行为**
- ✅ 生产 `BREED_ENABLED` 默认 `false`，未部署服务时接口一律降级，对现有功能零影响
- ✅ 任何生产写入 / 模型上线 / 配置变更，均需单独授权 + 先备份
