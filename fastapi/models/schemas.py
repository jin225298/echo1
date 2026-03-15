"""
Pydantic 请求/响应模型
"""
from pydantic import BaseModel, Field


# ---------------------------------------------------------------------------
# 通用
# ---------------------------------------------------------------------------
class ChatMessage(BaseModel):
    role: str = Field(..., description="消息角色: user / assistant / system")
    content: str = Field(..., description="消息内容")


# ---------------------------------------------------------------------------
# 无声树洞
# ---------------------------------------------------------------------------
class PsychologyChatRequest(BaseModel):
    message: str = Field(..., description="用户输入的消息")
    history: list[ChatMessage] = Field(default_factory=list, description="对话历史")
    api_key: str = Field(default="", description="DashScope API Key（可选，默认用环境变量）")
    memory_cards: list[str] = Field(default_factory=list, description="记忆卡片列表")


class PsychologyChatResponse(BaseModel):
    reply: str = Field(..., description="AI 回复")
    emotion: str = Field(..., description="检测到的情绪标签")
    memory_cards: list[str] = Field(..., description="更新后的记忆卡片列表")


# ---------------------------------------------------------------------------
# 环境音检测
# ---------------------------------------------------------------------------
class AEDDetectResponse(BaseModel):
    is_danger: bool = Field(..., description="是否检测到危险音")
    label: str = Field(..., description="检测结果标签")
    level: str = Field(..., description="危险等级: NONE / MEDIUM / HIGH")
    db_level: float = Field(..., description="当前分贝值")
    distance_status: str = Field(..., description="距离状态: SAFE / VERY_FAR / FAR / MEDIUM / CLOSE / VERY_CLOSE")
    mode: str = Field(default="NONE", description="触发模式: DB / CONFIDENCE / NONE")


# ---------------------------------------------------------------------------
# 职场同传
# ---------------------------------------------------------------------------
class EmotionDetail(BaseModel):
    emotion: str = Field(..., description="情绪标签")
    confidence: float = Field(..., description="置信度 0-1")


class FusedEmotion(BaseModel):
    emotion: str = Field(..., description="融合后情绪标签")
    valence: float = Field(..., description="效价值")
    arousal: float = Field(..., description="唤醒度")
    confidence: float = Field(..., description="综合置信度")
    action_tag: str = Field(..., description="动作标签")
    action_label: str = Field(default="", description="动作标签中文描述")
    suggestion: str = Field(..., description="应对建议")


class TranslationAnalyzeResponse(BaseModel):
    asr_text: str = Field(default="", description="语音识别文本")
    facial_emotion: EmotionDetail = Field(..., description="面部表情分析结果")
    voice_emotion: EmotionDetail = Field(..., description="语音情绪分析结果")
    text_emotion: EmotionDetail = Field(..., description="文本情绪分析结果")
    fused_emotion: FusedEmotion = Field(..., description="多模态融合结果")
    intent_summary: str = Field(default="", description="AI 生成的意图总结与应对建议")
