# 家养/纯血猫 外观品种推测服务（C 路线，1.4.4-c）
# 独立容器，端口 8001；不与 1.4.3 花纹识别（stray-cat-recognizer:8000）共容器/共依赖
FROM python:3.11-slim

WORKDIR /srv

# torch CPU 运行需要 libgomp；不装 CUDA，避免 UAT 磁盘被数 GB 的 GPU 依赖撑爆
RUN apt-get update && apt-get install -y --no-install-recommends libgomp1 \
    && rm -rf /var/lib/apt/lists/*

# 第一段：只下载 +cpu 专属主包，禁止 pip 从 PyTorch 慢源解析普通依赖
RUN pip install --no-cache-dir --no-deps --timeout 120 --retries 3 \
    torch==2.6.0+cpu torchvision==0.21.0+cpu \
    --index-url https://download.pytorch.org/whl/cpu

# 第二段：其余依赖与应用库只从阿里云 PyPI 解析；已装的 +cpu 版本满足 ==2.6.0 / ==0.21.0
COPY requirements.txt .
RUN pip install --no-cache-dir --timeout 120 --retries 3 \
    -r requirements.txt \
    -i https://mirrors.aliyun.com/pypi/simple/

# 应用代码 + 模型静态资源（model_v2.pt / prototypes_v2.json / breeds_meta.json）
COPY app ./app
COPY model ./model

EXPOSE 8001

# 单 worker：模型常驻内存，避免多进程重复占用；torch 已足够快（P95 12.8ms）
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8001"]
