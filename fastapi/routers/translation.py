"""
职场同传 API 路由
上传视频 → 提取音频+关键帧 → 并行分析面部/语音/文本情绪 → 多模态融合 → 返回结果
"""
import os
import re
import logging
import tempfile
from concurrent.futures import ThreadPoolExecutor

from fastapi import APIRouter, UploadFile, File, Query

from models.schemas import (
    TranslationAnalyzeResponse, EmotionDetail, FusedEmotion,
)
from services.video import (
    extract_audio_from_video, extract_keyframe_from_video,
    analyze_facial_emotion_from_image, analyze_voice_emotion_from_audio,
)
from services.emotion import (
    analyze_emotion_with_confidence, MultimodalEmotionFusion,
)
from services.api_client import call_generation, resolve_api_key
from config.settings import DASHSCOPE_API_KEY

logger = logging.getLogger("router.translation")
router = APIRouter()

# 职场同传的 system prompt（复用原 chat.py 的 _EMOTION_SUFFIX 核心逻辑）
_INTENT_PROMPT = (
    "你是听障人士的【职场无障碍同传助理】。根据以下信息，分析对方的真实意图：\n\n"
    "【语音识别文本】：{asr_text}\n"
    "【面部表情情绪】：{facial_emotion}（置信度 {facial_conf}）\n"
    "【语音情绪】：{voice_emotion}（置信度 {voice_conf}）\n\n"
    "请严格按以下格式输出：\n"
    "📝 【核心意图】：(用最简短的大白话总结对方真实意图，指出是否在阴阳怪气，不超过30字)\n"
    "💡 【应对建议】：(给听障用户的职场高情商回应建议，不超过30字)\n"
)


@router.post("/analyze", response_model=TranslationAnalyzeResponse)
async def translation_analyze(
    video: UploadFile = File(..., description="视频文件 (mp4/mov/webm)"),
    api_key: str = Query(default="", description="DashScope API Key（可选）"),
):
    """
    职场同传分析接口。
    1. 从视频提取音频轨 + 关键帧
    2. 并行分析：面部表情 / 语音情绪+ASR / 文本情绪
    3. 多模态融合，生成意图总结与应对建议
    """
    key = api_key or DASHSCOPE_API_KEY

    # 保存上传视频到临时文件
    suffix = os.path.splitext(video.filename or "video.mp4")[1] or ".mp4"
    tmp = tempfile.NamedTemporaryFile(suffix=suffix, delete=False)
    try:
        content = await video.read()
        tmp.write(content)
        tmp.flush()
        tmp.close()
        video_path = tmp.name

        # Step 1: 提取音频和关键帧
        audio_path = extract_audio_from_video(video_path)
        keyframe_path = extract_keyframe_from_video(video_path)

        # Step 2: 并行分析
        facial_result = {"emotion": "neutral", "confidence": 0.5}
        voice_result = {"text": "", "emotion": "neutral", "confidence": 0.8}

        with ThreadPoolExecutor(max_workers=2) as executor:
            futures = {}
            if keyframe_path:
                futures["facial"] = executor.submit(
                    analyze_facial_emotion_from_image, keyframe_path, key
                )
            if audio_path:
                futures["voice"] = executor.submit(
                    analyze_voice_emotion_from_audio, audio_path, key
                )

            if "facial" in futures:
                try:
                    facial_result = futures["facial"].result(timeout=30)
                except Exception as e:
                    logger.warning(f"面部分析超时或失败: {e}")

            if "voice" in futures:
                try:
                    voice_result = futures["voice"].result(timeout=90)
                except Exception as e:
                    logger.warning(f"语音分析超时或失败: {e}")

        asr_text = voice_result.get("text", "")

        # Step 3: 文本情绪分析（基于 ASR 文本）
        text_result = {"emotion": "neutral", "confidence": 0.5}
        if asr_text:
            text_result = analyze_emotion_with_confidence(asr_text, key)

        # Step 4: 多模态融合
        fusion = MultimodalEmotionFusion()
        fused = fusion.fuse(
            facial=facial_result,
            voice={"emotion": voice_result.get("emotion", "neutral"),
                   "confidence": voice_result.get("confidence", 0.8)},
            text=text_result,
        )

        # Step 5: 生成意图总结
        intent_summary = ""
        if asr_text:
            prompt_text = _INTENT_PROMPT.format(
                asr_text=asr_text,
                facial_emotion=facial_result.get("emotion", "neutral"),
                facial_conf=f"{facial_result.get('confidence', 0.5):.2f}",
                voice_emotion=voice_result.get("emotion", "neutral"),
                voice_conf=f"{voice_result.get('confidence', 0.8):.2f}",
            )
            gen_result = call_generation([
                {"role": "system", "content": prompt_text},
                {"role": "user", "content": asr_text},
            ], key)
            if gen_result["ok"]:
                intent_summary = gen_result["content"].strip()

        return TranslationAnalyzeResponse(
            asr_text=asr_text,
            facial_emotion=EmotionDetail(
                emotion=facial_result.get("emotion", "neutral"),
                confidence=facial_result.get("confidence", 0.5),
            ),
            voice_emotion=EmotionDetail(
                emotion=voice_result.get("emotion", "neutral"),
                confidence=voice_result.get("confidence", 0.8),
            ),
            text_emotion=EmotionDetail(
                emotion=text_result.get("emotion", "neutral"),
                confidence=text_result.get("confidence", 0.5),
            ),
            fused_emotion=FusedEmotion(
                emotion=fused.get("emotion", "neutral"),
                valence=fused.get("valence", 0.0),
                arousal=fused.get("arousal", 0.0),
                confidence=fused.get("confidence", 0.0),
                action_tag=fused.get("action_tag", "idle"),
                action_label=fused.get("action_label", ""),
                suggestion=fused.get("suggestion", ""),
            ),
            intent_summary=intent_summary,
        )

    finally:
        # 清理临时视频文件
        try:
            os.unlink(tmp.name)
        except OSError:
            pass
