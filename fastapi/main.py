"""
SilentBridge FastAPI — 去 UI 化，全面 API 化
三个核心功能：无声树洞、环境音检测、职场同传
"""
import logging
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

from routers import psychology, aed, translation

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(name)s] %(levelname)s: %(message)s",
)

app = FastAPI(
    title="SilentBridge API",
    description="无声之桥 — 听障辅助 API（无声树洞 / 环境音检测 / 职场同传）",
    version="1.0.0",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

app.include_router(psychology.router, prefix="/api/psychology", tags=["无声树洞"])
app.include_router(aed.router, prefix="/api/aed", tags=["环境音检测"])
app.include_router(translation.router, prefix="/api/translation", tags=["职场同传"])


@app.get("/health")
def health_check():
    return {"status": "ok"}
