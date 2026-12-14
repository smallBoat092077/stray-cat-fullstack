"""C 路线「外观品种推测」独立服务 UAT（全本地，不碰生产）。

验证四件事：
  1) /health 就绪、模型加载成功、类别数 18
  2) 数值对齐：HTTP 服务返回的 top1p / proto_sim / pred_class 与 POC 离线推理逐位一致
     （防止服务化后推理路径漂移，导致 P=0.92/S=0.80 门限失去意义）
  3) 契约四态：命中 / 认不出 / 坏图降级 / 空图降级，字段齐全
  4) C 门槛端到端复算：test(已知类) + unseen(未见类) 全量走 HTTP，
     按 P=0.92 / S=0.80 (AND) 复算精确率 / 覆盖率 / 未见误认，对照设计稿门槛

用法：先启动服务（uvicorn app.main:app --port 8001），再运行本脚本。
输出：uat/uat_result.json
"""
import io
import json
import sys
import time
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import torch
import torch.nn as nn
import torch.nn.functional as F
from PIL import Image
from torchvision import transforms
from torchvision.models import mobilenet_v3_small

BASE = Path(__file__).resolve().parents[2]
SCRATCH = BASE / ".scratch" / "breed-poc-v2"
DATA = SCRATCH / "data"
WORK = SCRATCH / "work"
SERVICE = "http://127.0.0.1:8001"

P = 0.92
S = 0.80
ALIGN_EPS = 1e-5

results = {"checks": [], "alignment": {}, "contract": {}, "threshold": {}, "meta": {}}
PASS = 0
FAIL = 0


def check(name, ok, detail=""):
    global PASS, FAIL
    results["checks"].append({"name": name, "ok": bool(ok), "detail": str(detail)})
    if ok:
        PASS += 1
    else:
        FAIL += 1
    print(f"[{'PASS' if ok else 'FAIL'}] {name} {detail}")


# ---------------------------------------------------------------------------
# HTTP helper（标准库 multipart，不依赖第三方客户端）
# ---------------------------------------------------------------------------
def http_get(path):
    with urllib.request.urlopen(SERVICE + path, timeout=15) as r:
        return r.status, json.loads(r.read().decode("utf-8"))


def http_recognize(filepath, raw_bytes=None):
    boundary = "----uat" + uuid.uuid4().hex
    data = raw_bytes if raw_bytes is not None else Path(filepath).read_bytes()
    name = Path(filepath).name if filepath else "photo.jpg"
    body = (
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="file"; filename="{name}"\r\n'
        f"Content-Type: image/jpeg\r\n\r\n"
    ).encode("utf-8") + data + f"\r\n--{boundary}--\r\n".encode("utf-8")
    req = urllib.request.Request(
        SERVICE + "/api/breed/recognize", data=body,
        headers={"Content-Type": f"multipart/form-data; boundary={boundary}"},
        method="POST")
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode("utf-8"))


def service_infer(item):
    """走 HTTP，返回 (path, class, top1p, proto_sim, matched)。"""
    path = DATA / item["path"]
    status, body = http_recognize(str(path))
    if status != 200 or not body.get("success"):
        return (item["path"], item["class"], None, None, None, body)
    p = body["top1p"]
    s = body["proto_sim"]
    return (item["path"], item["class"], p, s, (p >= P and s >= S), body)


# ---------------------------------------------------------------------------
# POC 离线推理（独立复刻 scan_route_c2.py::infer，用于数值对齐）
# 用 weights=None 构建 + state_dict 全量覆盖，避免联网；推理表达式独立写一遍。
# ---------------------------------------------------------------------------
def build_offline():
    ck = torch.load(WORK / "model_v2.pt", map_location="cpu", weights_only=True)
    classes = ck["classes"]
    n = len(classes)
    m = mobilenet_v3_small(weights=None)
    inf = m.classifier[0].in_features
    m.classifier = nn.Sequential(
        nn.Linear(inf, 256), nn.Hardswish(), nn.Dropout(0.2), nn.Linear(256, n)
    )
    m.load_state_dict(ck["model"])
    m.eval()
    pj = json.loads((WORK / "prototypes_v2.json").read_text(encoding="utf-8"))
    protos = torch.tensor(pj["prototypes"])
    tf = transforms.Compose([
        transforms.Resize((192, 192)),
        transforms.ToTensor(),
        transforms.Normalize([0.485, 0.456, 0.406], [0.229, 0.224, 0.225]),
    ])
    return m, classes, protos, tf


def offline_infer(m, classes, protos, tf, path):
    with Image.open(path) as im:
        x = tf(im.convert("RGB")).unsqueeze(0)
    with torch.no_grad():
        h = m.features(x)
        h = m.avgpool(h)
        h = torch.flatten(h, 1)
        z = m.classifier[:3](h)
        e = F.normalize(z, p=2, dim=1)
        prob = F.softmax(m.classifier[3](z), dim=1)
        t1, pred = prob.max(1)
        sim = (e.unsqueeze(1) * protos.unsqueeze(0)).sum(2).max(1).values
    return {
        "pred_class": classes[int(pred[0])],
        "top1p": float(t1[0]),
        "proto_sim": float(sim[0]),
    }


def main():
    t0 = time.time()
    splits = json.loads((DATA / "splits_v2.json").read_text(encoding="utf-8"))
    print(f"splits: train={len(splits['train'])} val={len(splits['val'])} "
          f"test={len(splits['test'])} unseen={len(splits['unseen_breed'])}")

    # ---- 1) 健康检查 ----
    try:
        status, h = http_get("/health")
        check("健康检查 /health 200", status == 200, f"status={status}")
        check("模型已加载 ready=true", h.get("ready") is True, f"ready={h.get('ready')} error={h.get('error')}")
        check("类别数 = 18", h.get("classes") == 18, f"classes={h.get('classes')}")
        check("服务标识正确", h.get("service") == "stray-cat-breed", f"service={h.get('service')}")
    except Exception as e:
        check("服务可达", False, f"无法连接 {SERVICE}: {e}")
        print("服务未启动，UAT 中止。")
        dump()
        return 1

    # ---- 2) 数值对齐：HTTP vs POC 离线 ----
    print("\n=== 2) 数值对齐（HTTP vs POC 离线，抽样 40）===")
    m, classes, protos, tf = build_offline()
    sample = (splits["test"][:30] + splits["unseen_breed"][:10])
    max_dp = max_ds = 0.0
    align_ok = True
    align_rows = []
    for it in sample:
        path = DATA / it["path"]
        off = offline_infer(m, classes, protos, tf, path)
        status, body = http_recognize(str(path))
        if status != 200 or not body.get("success"):
            align_ok = False
            align_rows.append({"path": it["path"], "error": "http fail"})
            continue
        dp = abs(off["top1p"] - body["top1p"])
        ds = abs(off["proto_sim"] - body["proto_sim"])
        same_class = off["pred_class"] == body["pred_class"]
        max_dp = max(max_dp, dp)
        max_ds = max(max_ds, ds)
        if dp > ALIGN_EPS or ds > ALIGN_EPS or not same_class:
            align_ok = False
        align_rows.append({
            "path": it["path"],
            "off_p": round(off["top1p"], 6), "svc_p": round(body["top1p"], 6),
            "off_s": round(off["proto_sim"], 6), "svc_s": round(body["proto_sim"], 6),
            "class": off["pred_class"], "same": same_class,
        })
    check("40 张抽样 HTTP 与 POC 离线逐位对齐", align_ok,
          f"max|Δtop1p|={max_dp:.2e} max|Δsim|={max_ds:.2e} (eps={ALIGN_EPS})")
    results["alignment"] = {
        "sample": len(sample), "eps": ALIGN_EPS,
        "max_delta_top1p": max_dp, "max_delta_sim": max_ds,
        "passed": align_ok, "rows": align_rows,
    }

    # ---- 3) 契约四态 ----
    print("\n=== 3) 契约四态 ===")
    # 命中样本：从 test 里找第一张满足双门限的
    hit_ok = hit_fields = False
    unmatched_ok = False
    degraded_bad = degraded_empty = False
    hit_example = None
    for it in splits["test"]:
        r = service_infer(it)
        if r[4] is True:
            hit_example = r
            hit_ok = True
            b = r[5]
            hit_fields = all(k in b for k in
                             ["pred_class", "pred_cn", "pred_intro", "top1p",
                              "proto_sim", "disclaimer", "unmatched_title", "unmatched_desc"])
            break
    check("命中态：存在满足 P/S 的图且服务返回成功", hit_ok,
          f"example={hit_example[0] if hit_example else 'none'}")
    check("命中态：契约字段齐全", hit_fields, "")

    # 认不出样本：找第一张不满足双门限的（审核口径默认态）
    for it in splits["unseen_breed"]:
        r = service_infer(it)
        if r[4] is False:
            unmatched_ok = True
            break
    check("认不出态：未见类图被双门限挡下（Java 侧判 matched=false）", unmatched_ok, "")

    # 坏图降级
    status, b = http_recognize(None, raw_bytes=b"not-an-image" * 40)
    degraded_bad = status == 200 and b.get("degraded") is True and b.get("success") is False
    check("坏图降级：HTTP 200 + degraded=true（绝不 500）", degraded_bad,
          f"status={status} body={str(b)[:80]}")

    # 空图降级
    status, b2 = http_recognize(None, raw_bytes=b"")
    degraded_empty = status == 200 and b2.get("degraded") is True
    check("空图降级：HTTP 200 + degraded=true", degraded_empty, f"status={status}")
    results["contract"] = {
        "hit_example": hit_example[0] if hit_example else None,
        "hit_fields_complete": hit_fields,
        "unmatched_ok": unmatched_ok,
        "degraded_bad_ok": degraded_bad,
        "degraded_empty_ok": degraded_empty,
    }

    # ---- 4) C 门槛端到端复算（全量走 HTTP）----
    print("\n=== 4) C 门槛复算（全量 HTTP，P=0.92/S=0.80 AND）===")
    all_items = ([("test", x) for x in splits["test"]]
                 + [("unseen", x) for x in splits["unseen_breed"]])
    with ThreadPoolExecutor(max_workers=8) as ex:
        rows = list(ex.map(lambda t: (t[0], service_infer(t[1])), all_items))

    test_rows = [r for k, r in rows if k == "test" and r[4] is not None]
    unseen_rows = [r for k, r in rows if k == "unseen" and r[4] is not None]
    http_fail = sum(1 for _, r in rows if r[4] is None)
    check("全量 HTTP 推理无失败", http_fail == 0, f"failed={http_fail}/{len(rows)}")

    accepted = [r for r in test_rows if r[4] is True]
    correct = [r for r in accepted if r[1] == r[5]["pred_class"]]
    precision = len(correct) / len(accepted) if accepted else 0.0
    coverage = len(accepted) / len(test_rows) if test_rows else 0.0
    unseen_pass = (sum(1 for r in unseen_rows if r[4] is True) / len(unseen_rows)
                   if unseen_rows else 0.0)

    print(f"精确率={precision:.4f} (门槛>=0.95) 覆盖率={coverage:.4f} (门槛>=0.20) "
          f"未见误认={unseen_pass:.4f} (门槛<=0.10)")
    check("C 门槛①：出结果精确率 >= 95%", precision >= 0.95, f"实测 {precision:.4f}")
    check("C 门槛②：覆盖率 >= 20%", coverage >= 0.20, f"实测 {coverage:.4f}")
    check("C 门槛③：未见类误认 <= 10%", unseen_pass <= 0.10, f"实测 {unseen_pass:.4f}")
    check("与 POC 报告一致（精确率≈0.9755）", abs(precision - 0.9755) < 0.02, f"实测 {precision:.4f}")
    check("与 POC 报告一致（覆盖率≈0.21）", abs(coverage - 0.21) < 0.02, f"实测 {coverage:.4f}")
    check("与 POC 报告一致（未见误认≈0.09）", abs(unseen_pass - 0.09) < 0.02, f"实测 {unseen_pass:.4f}")

    results["threshold"] = {
        "P": P, "S": S,
        "test_total": len(test_rows), "unseen_total": len(unseen_rows),
        "accepted": len(accepted), "correct": len(correct),
        "precision": precision, "coverage": coverage, "unseen_pass": unseen_pass,
        "http_fail": http_fail,
    }
    results["meta"] = {
        "elapsed_sec": round(time.time() - t0, 1),
        "pass": PASS, "fail": FAIL,
        "service": SERVICE,
        "timestamp": time.strftime("%Y-%m-%d %H:%M:%S"),
    }
    dump()
    print(f"\n=== UAT 汇总: {PASS} PASS / {FAIL} FAIL, 耗时 {results['meta']['elapsed_sec']}s ===")
    return 0 if FAIL == 0 else 1


def dump():
    out = Path(__file__).resolve().parent / "uat_result.json"
    out.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"结果已写入 {out}")


if __name__ == "__main__":
    sys.exit(main())
