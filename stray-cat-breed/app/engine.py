"""C 路线品种识别推理引擎（纯推理，不判定门限）。

【必须与 POC 逐字对齐】推理路径来自 .scratch/breed-poc-v2/work/scan_route_c2.py::infer：
    h = model.features(x); h = model.avgpool(h); h = torch.flatten(h, 1)
    z = model.classifier[:3](h); e = F.normalize(z, p=2, dim=1)
    p = F.softmax(model.classifier[3](z), dim=1); t1, pred = p.max(1)
    sim = (e.unsqueeze(1) * PROTOS.unsqueeze(0)).sum(2).max(1).values   # 对全部 18 原型取 max

关键：proto_sim 是 embedding 与【全部原型】的最大余弦相似度，不是与预测类原型的相似度。
任何一处漂移都会让 P=0.92 / S=0.80 门限失去意义，故本模块禁止"优化"改写。

门限判定放在 Java 侧（阈值唯一口径，避免一期踩过的 Java/Python 双阈值漂移），
本服务只返回 top1p / proto_sim 两个原始观测量 + 品种展示元数据。
"""
import io
import json
import threading
from pathlib import Path

import torch
import torch.nn as nn
import torch.nn.functional as F
from PIL import Image
from torchvision import transforms
from torchvision.models import mobilenet_v3_small

ROOT = Path(__file__).resolve().parent.parent
MODEL_DIR = ROOT / "model"

# 与 POC 的 TF_EVAL 完全一致；Resize 尺寸、归一化常数不得改动
TF = transforms.Compose([
    transforms.Resize((192, 192)),
    transforms.ToTensor(),
    transforms.Normalize([0.485, 0.456, 0.406], [0.229, 0.224, 0.225]),
])


class BreedEngine:
    def __init__(self):
        self.model = None
        self.protos = None
        self.classes = None
        self.meta = None
        self.ready = False
        self.error = None
        self._lock = threading.Lock()

    def load(self):
        """加载模型 / 原型 / 元数据。用 weights=None 构建后由 state_dict 全量覆盖，
        与 POC 用 IMAGENET1K_V1 构建再 load 的结果等价（结构相同、权重被覆盖），
        且避免容器运行时联网下载预训练权重。UAT 有逐位数值对齐校验兜底。"""
        try:
            ckpt = torch.load(MODEL_DIR / "model_v2.pt", map_location="cpu", weights_only=True)
            classes = ckpt["classes"]
            n = len(classes)

            m = mobilenet_v3_small(weights=None)
            in_f = m.classifier[0].in_features
            m.classifier = nn.Sequential(
                nn.Linear(in_f, 256), nn.Hardswish(), nn.Dropout(0.2), nn.Linear(256, n)
            )
            m.load_state_dict(ckpt["model"])
            m.eval()

            pj = json.loads((MODEL_DIR / "prototypes_v2.json").read_text(encoding="utf-8"))
            if pj["classes"] != classes:
                raise RuntimeError("prototypes_v2.json 与 model_v2.pt 的类别顺序不一致")
            protos = torch.tensor(pj["prototypes"])
            if protos.shape != (n, 256):
                raise RuntimeError(f"原型维度异常: {tuple(protos.shape)}")

            meta = json.loads((MODEL_DIR / "breeds_meta.json").read_text(encoding="utf-8"))
            missing = [c for c in classes if c not in meta["breeds"]]
            if missing:
                raise RuntimeError(f"breeds_meta.json 缺少类别: {missing}")

            # 单次热启动推理，真实触发 torch 懒初始化（不写库、不产生业务结果）
            dummy = Image.new("RGB", (192, 192), (128, 128, 128))
            with torch.no_grad():
                self._infer_locked(TF(dummy).unsqueeze(0), classes, m, protos)

            self.model, self.protos, self.classes, self.meta = m, protos, classes, meta
            self.ready = True
            self.error = None
            return {"classes": n, "version": meta["version"], "model_epoch": ckpt.get("epoch")}
        except Exception as e:  # 加载失败不阻断进程，/health 与 /recognize 会如实报 degraded
            self.error = str(e)
            self.ready = False
            return {"error": self.error}

    @staticmethod
    @torch.no_grad()
    def _infer_locked(x, classes, model, protos):
        h = model.features(x)
        h = model.avgpool(h)
        h = torch.flatten(h, 1)
        z = model.classifier[:3](h)
        e = F.normalize(z, p=2, dim=1)
        p = F.softmax(model.classifier[3](z), dim=1)
        t1, pred = p.max(1)
        sim = (e.unsqueeze(1) * protos.unsqueeze(0)).sum(2).max(1).values
        idx = int(pred[0])
        return {
            "pred_class": classes[idx],
            "pred_index": idx,
            "top1p": float(t1[0]),
            "proto_sim": float(sim[0]),
        }

    def infer(self, image_bytes: bytes):
        """返回纯观测量 + 元数据；不做门限判定。任何异常由 main.py 兜成 degraded。"""
        if not self.ready:
            raise RuntimeError(f"模型未就绪: {self.error}")
        im = Image.open(io.BytesIO(image_bytes)).convert("RGB")
        x = TF(im).unsqueeze(0)
        with self._lock:
            out = self._infer_locked(x, self.classes, self.model, self.protos)

        breed = self.classes[out["pred_index"]]
        info = self.meta["breeds"][breed]
        out.update({
            "pred_cn": info["cn"],
            "pred_intro": info["intro"],
            "classes_version": self.meta["version"],
            "disclaimer": self.meta["disclaimer"],
            "unmatched_title": self.meta["unmatched_title"],
            "unmatched_desc": self.meta["unmatched_desc"],
        })
        return out


ENGINE = BreedEngine()
