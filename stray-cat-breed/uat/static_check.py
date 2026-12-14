"""C 路线开发产物静态检查（全本地，不碰生产）。

检查 Java 薄转发、小程序页面、审核口径文案、零耦合一期、灰度安全默认值。
输出：uat/static_result.json
"""
import json
import re
from pathlib import Path

BASE = Path(__file__).resolve().parents[2]
SERVER = BASE / "stray-cat-server"
MINI = BASE / "stray-cat-miniapp"

results = {"checks": []}
PASS = FAIL = 0


def check(name, ok, detail=""):
    global PASS, FAIL
    results["checks"].append({"name": name, "ok": bool(ok), "detail": str(detail)})
    if ok:
        PASS += 1
    else:
        FAIL += 1
    print(f"[{'PASS' if ok else 'FAIL'}] {name} {detail}")


def read(p):
    return Path(p).read_text(encoding="utf-8")


def code_only(text):
    """剥离块注释 / XML 注释 / 行注释，避免把「绝不出现 XXX」这类说明性注释
    误判成真实代码或用户可见文案（历史教训：UAT 正则误伤注释/免责声明）。"""
    text = re.sub(r'/\*.*?\*/', '', text, flags=re.S)
    text = re.sub(r'<!--.*?-->', '', text, flags=re.S)
    # Python 三引号 docstring（模块/类/函数说明，常写「P=0.90 / S=0.82 门限…」这类描述）
    text = re.sub(r'""".*?"""', '', text, flags=re.S)
    text = re.sub(r"'''.*?'''", '', text, flags=re.S)
    lines = []
    for line in text.splitlines():
        s = line.strip()
        if s.startswith('//') or s.startswith('*') or s.startswith('/*'):
            continue
        # 去掉行尾 // 注释，但保留 URL 里的 http://
        idx = line.find('//')
        while idx != -1:
            if idx > 0 and line[idx - 1] == ':':
                idx = line.find('//', idx + 2)
                continue
            line = line[:idx]
            break
        lines.append(line)
    return '\n'.join(lines)


# ---------- Java 薄转发 ----------
props = read(SERVER / "src/main/java/com/straycat/config/BreedProperties.java")
client = read(SERVER / "src/main/java/com/straycat/client/BreedClient.java")
vo = read(SERVER / "src/main/java/com/straycat/vo/BreedResultVO.java")
ctrl = read(SERVER / "src/main/java/com/straycat/controller/BreedPublicController.java")
webcfg = read(SERVER / "src/main/java/com/straycat/config/WebConfig.java")
yml = read(SERVER / "src/main/resources/application.yml")

check("BreedProperties 门限 P=0.92", 'new BigDecimal("0.92")' in props)
check("BreedProperties 门限 S=0.80", 'new BigDecimal("0.80")' in props)
check("BreedProperties 默认 enabled=false（灰度安全）", "private boolean enabled = false" in props)
check("BreedClient 单端点 /api/breed/recognize", "/api/breed/recognize" in client)
check("BreedClient 不复用 RecognizerClient（零耦合）",
      "RecognizerClient" not in code_only(client))
check("BreedClient 返回 null 表示降级", "return null" in client)
check("Controller 路径 /breed/public/recognize", '@RequestMapping("/breed/public")' in ctrl and '@PostMapping("/recognize")' in ctrl)
check("Controller 复用 PhotoValidator", "PhotoValidator.validate" in ctrl)
check("Controller 复用 ContentSecurityService", "contentSecurityService.checkImage" in ctrl)
check("Controller 双门限 AND 判定", "top1p >= p && protoSim >= s" in ctrl)
check("Controller 异常一律降级", "BreedResultVO.degraded()" in ctrl)
check("VO 提供 matched/unmatched/degraded/rejected 四态", all(
    k in vo for k in ["static BreedResultVO degraded", "static BreedResultVO rejected",
                      "static BreedResultVO unmatched", "static BreedResultVO matched"]))
check("WebConfig 加 /breed/public/** 免登白名单", '"/breed/public/**"' in webcfg)
check("WebConfig 保留一期 /recognize/public/** 白名单", '"/recognize/public/**"' in webcfg)
check("application.yml 有 breed 配置段", "\nbreed:" in yml)
check("application.yml BREED_ENABLED 默认 false", "enabled: ${BREED_ENABLED:false}" in yml)
check("application.yml 门限 0.92/0.80", "prob-threshold: ${BREED_PROB_THRESHOLD:0.92}" in yml
      and "proto-sim-threshold: ${BREED_PROTO_SIM_THRESHOLD:0.80}" in yml)

# ---------- 小程序 ----------
app_json = read(MINI / "app.json")
api_js = read(MINI / "utils/api.js")
breed_js = read(MINI / "pages/breed/index.js")
breed_wxml = read(MINI / "pages/breed/index.wxml")
home_js = read(MINI / "pages/home/index.js")
home_wxml = read(MINI / "pages/home/index.wxml")

check("app.json 注册 pages/breed/index", '"pages/breed/index"' in app_json)
check("api.js 定义 breedApi.recognize", "const breedApi" in api_js and "recognize: (filePath)" in api_js)
check("api.js 导出 breedApi", re.search(r"breedApi,", api_js) is not None)
breed_api_block = code_only(api_js[api_js.find("const breedApi"):api_js.find("const recognizeApi")])
check("breedApi 走 /breed/public/recognize 且不带 token", "/breed/public/recognize" in breed_api_block
      and "Authorization" not in breed_api_block)
check("breed 页两态 matched/unmatched", "resultState === 'matched'" in breed_wxml
      or "resultState: 'matched'" in breed_js)
check("breed 页游客不留痕（无 Storage）", "setStorage" not in breed_js and "getStorage" not in breed_js)
check("breed 页 onHide/onUnload 清空", "onHide()" in breed_js and "onUnload()" in breed_js and "this.reset()" in breed_js)
check("breed 页结果不可分享（hideShareMenu）", "hideShareMenu" in breed_js)
check("breed 页跳转引导花纹比对/百科", "goRecognize" in breed_js and "goWiki" in breed_js)
check("首页新增 onBreed 独立入口", "onBreed()" in home_js and '/pages/breed/index' in home_js)
check("首页保留一期 onRecognize（未改）", 'wx.navigateTo({ url: /pages/recognize/index' in home_js.replace("'", "")
      or "/pages/recognize/index" in home_js)
check("首页入口文案用趣味识别口径", "趣味识别" in home_wxml and "外观品种推测" in home_wxml)

# ---------- 审核口径安全线 ----------
# 只扫「用户可见文案」= 剥离注释后的文本。说明性注释里写「绝不出现品种鉴定 /
# 不宣称准确率」属于合规声明，不是展示文案，不应被当成违规命中。
all_text = "\n".join([breed_js, breed_wxml, read(MINI / "pages/breed/index.wxss"),
                      home_wxml, ctrl, vo, home_js])
user_text = code_only(all_text)
forbidden = ["品种鉴定", "血统认证", "纯种判定", "科学鉴定", "准确率", "鉴定结果"]
hits = [w for w in forbidden if w in user_text]
check("审核口径：用户可见文案无禁用词（鉴定/认证/判定/准确率）", not hits, f"命中={hits}")
check("审核口径：含固定免责声明", "根据外观推测，仅供参考，不能作为血统或领养决策依据" in user_text)
check("审核口径：诚实拒识文案", "没把握" in breed_wxml or "认不出" in breed_wxml)

# ---------- 独立服务 ----------
engine = read(BASE / "stray-cat-breed/app/engine.py")
main = read(BASE / "stray-cat-breed/app/main.py")
check("engine.py 推理路径对齐 POC（features→avgpool→flatten→classifier[:3]）",
      all(k in engine for k in ["model.features(x)", "model.avgpool(h)", "torch.flatten(h, 1)", "classifier[:3](h)"]))
check("engine.py proto_sim 对全部原型取 max", ".sum(2).max(1).values" in engine)
check("engine.py 不做门限判定（门限在 Java）",
      "0.92" not in code_only(engine) and "0.80" not in code_only(engine))
check("main.py 异常一律 HTTP 200 降级", "_degraded" in main and "status_code=200" in main)
check("独立服务端口 8001", "8001" in read(BASE / "stray-cat-breed/Dockerfile"))

results["meta"] = {"pass": PASS, "fail": FAIL}
out = Path(__file__).resolve().parent / "static_result.json"
out.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")
print(f"\n=== 静态检查: {PASS} PASS / {FAIL} FAIL -> {out} ===")
raise SystemExit(0 if FAIL == 0 else 1)
