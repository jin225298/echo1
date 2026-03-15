"""
环境音检测 API 路由
"""
import os
import logging
import tempfile
from fastapi import APIRouter, UploadFile, File, Query

from models.schemas import AEDDetectResponse
from services.aed import detect_from_file
from services.state import AEDStateManager

logger = logging.getLogger("router.aed")
router = APIRouter()

# 会话级状态管理器缓存（session_id → AEDStateManager）
_session_managers: dict[str, AEDStateManager] = {}
_MAX_SESSIONS = 100


def _get_state_manager(session_id: str) -> AEDStateManager:
    """获取或创建指定会话的状态管理器"""
    if session_id not in _session_managers:
        if len(_session_managers) >= _MAX_SESSIONS:
            # 淘汰最早的会话
            oldest = next(iter(_session_managers))
            del _session_managers[oldest]
        _session_managers[session_id] = AEDStateManager()
    return _session_managers[session_id]


@router.post("/detect", response_model=AEDDetectResponse)
async def aed_detect(
    audio: UploadFile = File(..., description="音频文件 (wav/mp3/flac)"),
    session_id: str = Query(default="default", description="会话 ID，用于关联状态管理器"),
):
    """
    环境音检测接口。
    - 上传音频文件片段（建议 1-3 秒）
    - 使用 DTW 声纹匹配内置危险音源
    - 支持双轨分离（HPSS）抗干扰
    - 支持会话级状态管理（滞回阈值防抖）
    """
    state_manager = _get_state_manager(session_id)

    # 保存上传的音频到临时文件
    suffix = os.path.splitext(audio.filename or "audio.wav")[1] or ".wav"
    tmp = tempfile.NamedTemporaryFile(suffix=suffix, delete=False)
    try:
        content = await audio.read()
        tmp.write(content)
        tmp.flush()
        tmp.close()

        result = detect_from_file(tmp.name, state_manager)

        return AEDDetectResponse(
            is_danger=result["is_danger"],
            label=result["label"],
            level=result["level"],
            db_level=result["db_level"],
            distance_status=result["distance_status"],
            mode=result.get("mode", "NONE"),
        )
    finally:
        try:
            os.unlink(tmp.name)
        except OSError:
            pass
