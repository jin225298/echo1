"""
SilentBridge FastAPI — Configuration & Constants
精简版：去掉 TTS 音色、场景预设、HDR、CSS 等 UI 相关配置
"""
import os

# ---------------------------------------------------------------------------
# Core API Configuration
# ---------------------------------------------------------------------------
DASHSCOPE_API_KEY = os.getenv("DASHSCOPE_API_KEY", "")
DEFAULT_MODEL = "qwen-turbo"
MAX_HISTORY_ROUNDS = 20

# ---------------------------------------------------------------------------
# Emotion keywords mapping (fallback)
# ---------------------------------------------------------------------------
EMOTION_KEYWORDS = {
    "happy": ["happy", "glad", "joy", "excited", "love", "great", "wonderful",
              "开心", "高兴", "快乐", "喜欢", "太好了", "哈哈", "棒", "赞", "幸福", "愉快"],
    "sad": ["sad", "unhappy", "depressed", "lonely", "miss", "cry",
            "难过", "伤心", "哭", "失落", "孤独", "想念", "悲伤", "不开心", "委屈"],
    "angry": ["angry", "furious", "hate", "annoyed", "mad",
              "生气", "愤怒", "讨厌", "烦", "恼火", "气死"],
    "surprised": ["wow", "surprise", "amazing", "incredible", "unbelievable",
                  "哇", "天哪", "居然", "惊讶", "不可思议", "没想到"],
    "fearful": ["afraid", "scared", "fear", "worried", "anxious",
                "害怕", "担心", "恐惧", "焦虑", "紧张", "慌"],
    "excited": ["兴奋", "激动", "太棒了", "超级", "amazing", "awesome", "incredible"],
    "thinking": ["想想", "思考", "嗯", "让我想", "考虑", "think", "wonder", "hmm"],
    "neutral": [],
}

EMOJI_MAP = {
    "happy": "😊", "sad": "😢", "angry": "😠",
    "surprised": "😮", "fearful": "😰", "neutral": "😐",
    "excited": "🤩", "thinking": "🤔",
    "anxious": "😰", "calm": "😌", "lonely": "😔",
}

VALID_EMOTIONS = list(EMOJI_MAP.keys())

# ---------------------------------------------------------------------------
# ActionTag definitions (用于职场同传的动作标签)
# ---------------------------------------------------------------------------
ACTION_TAGS = {
    "idle":              {"label": "🧘 待机",       "head": "轻微摇摆", "body": "呼吸",     "face": "中性"},
    "windchime_gentle":  {"label": "🎐 风铃轻晃",   "head": "轻微点头", "body": "轻微摇摆", "face": "微笑"},
    "windchime_strong":  {"label": "🎊 风铃强晃",   "head": "大幅点头", "body": "明显摇摆", "face": "大笑"},
    "comfort_nod":       {"label": "🤗 安慰点头",   "head": "缓慢点头", "body": "前倾",     "face": "关切"},
    "alert_attention":   {"label": "⚡ 警觉注意",   "head": "抬头",     "body": "挺直",     "face": "严肃"},
    "curious_tilt":      {"label": "🔍 好奇歪头",   "head": "歪头",     "body": "前倾",     "face": "好奇"},
    "thinking_pause":    {"label": "💭 思考停顿",   "head": "微低头",   "body": "静止",     "face": "沉思"},
    "mirror_smile":      {"label": "😊 镜像微笑",   "head": "轻微点头", "body": "放松",     "face": "微笑"},
    "empathy_sigh":      {"label": "😔 共情叹息",   "head": "缓慢低头", "body": "轻微下沉", "face": "悲伤"},
}

EMOTION_VA_MAP = {
    "happy":     {"valence": 0.8,  "arousal": 0.6},
    "excited":   {"valence": 0.9,  "arousal": 0.9},
    "sad":       {"valence": -0.7, "arousal": -0.3},
    "angry":     {"valence": -0.8, "arousal": 0.8},
    "surprised": {"valence": 0.3,  "arousal": 0.8},
    "fearful":   {"valence": -0.6, "arousal": 0.7},
    "thinking":  {"valence": 0.1,  "arousal": 0.2},
    "neutral":   {"valence": 0.0,  "arousal": 0.0},
    "anxious":   {"valence": -0.5, "arousal": 0.6},
    "calm":      {"valence": 0.3,  "arousal": -0.2},
    "lonely":    {"valence": -0.4, "arousal": -0.3},
}

DEFAULT_FUSION_WEIGHTS = {"facial": 0.4, "voice": 0.2, "text": 0.4}
