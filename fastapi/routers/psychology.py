"""
无声树洞 API 路由
"""
import logging
from fastapi import APIRouter

from models.schemas import PsychologyChatRequest, PsychologyChatResponse
from services.psychology import chat_with_silent_therapist

logger = logging.getLogger("router.psychology")
router = APIRouter()


@router.post("/chat", response_model=PsychologyChatResponse)
def psychology_chat(req: PsychologyChatRequest):
    """
    无声树洞对话接口。
    - 支持危机词检测拦截
    - 支持记忆系统（每5轮自动生成记忆摘要）
    - 返回情绪标签用于客户端视觉特效
    """
    # 将 Pydantic ChatMessage 转为 dict 列表
    history = [{"role": m.role, "content": m.content} for m in req.history]

    reply, emotion, memory_cards = chat_with_silent_therapist(
        message=req.message,
        history=history,
        api_key=req.api_key,
        mem_cards=req.memory_cards,
    )

    return PsychologyChatResponse(
        reply=reply,
        emotion=emotion,
        memory_cards=memory_cards,
    )
