"""C 路线「家养/纯血猫 外观品种推测」独立识别服务（FastAPI）。

设计：开发设计-品种识别C路线-高置信诚实拒识-待审核-20261207.md
- 独立容器/端口（默认 8001），不与 1.4.3 花纹识别共 jar、共容器；
- 本服务只做推理并返回 top1p / proto_sim 两个原始观测量，门限判定在 Java 侧；
- 游客可用：照片只在内存里解码，不落盘、不写库、不留痕；
- 任何异常一律 HTTP 200 + 结构化 degraded，绝不让 Java 拿到 500。

接口契约（对 Java 侧保持不变）：
- GET  /health                    → 健康 + 模型加载状态 + 类别数
- POST /api/breed/recognize       → multipart 字段名 `file`
      success=true  : {pred_class,pred_index,pred_cn,pred_intro,top1p,proto_sim,
                       classes_version,disclaimer,unmatched_title,unmatched_desc}
      success=false : {degraded:true, message}   （HTTP 200，Java 侧据此降级）
"""
import logging
from datetime import datetime

from fastapi import FastAPI, UploadFile, File, Request
from fastapi.responses import JSONResponse
from fastapi.exceptions import RequestValidationError

from .engine import ENGINE

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger(__name__)

app = FastAPI(title="家养/纯血猫 外观品种推测服务", version="1.4.4-c")


@app.on_event("startup")
async def _startup():
    info = ENGINE.load()
    logger.info("模型加载: %s", info)


def _degraded(message: str) -> JSONResponse:
    return JSONResponse(status_code=200, content={
        "success": False,
        "degraded": True,
        "message": message,
    })


@app.exception_handler(RequestValidationError)
async def _validation_error(request: Request, exc: RequestValidationError):
    logger.warning("请求参数校验失败: %s", exc)
    return _degraded("请求参数有误，请检查 file 字段")


@app.exception_handler(Exception)
async def _unhandled(request: Request, exc: Exception):
    logger.error("未处理异常: %s", exc, exc_info=True)
    return _degraded("识别服务内部异常，请稍后重试")


@app.get("/health")
async def health():
    return {
        "status": "ok" if ENGINE.ready else "degraded",
        "ready": ENGINE.ready,
        "error": ENGINE.error,
        "classes": len(ENGINE.classes) if ENGINE.classes else 0,
        "service": "stray-cat-breed",
        "version": "1.4.4-c",
        "timestamp": datetime.now().isoformat(),
    }


@app.post("/api/breed/recognize")
async def recognize(file: UploadFile = File(...)):
    """纯推理端点。返回原始观测量，门限由 Java 侧按 P/S 判定，不在此处决定命中与否。"""
    try:
        contents = await file.read()
        if not contents or len(contents) < 128:
            return _degraded("照片为空或过小，请重新拍摄")
        out = ENGINE.infer(contents)
        out["success"] = True
        out["degraded"] = False
        return out
    except Exception as e:
        logger.error("识别失败: %s", e, exc_info=True)
        return _degraded("照片无法识别，请换一张清晰的猫咪照片")
