"""
Audio Event Detection (AED) — 环境音检测服务
迁移自原项目，修改：
1) 导入路径 ui.state → services.state
2) detect_environmental_sound 改为接收文件路径
"""
import os
import logging
import numpy as np
import librosa
from services.state import AEDStateManager

logger = logging.getLogger("virtualhuman.aed")

# --- 全局核心配置 ---
TARGET_SR = 16000
MFCC_N = 13
DTW_MATCH_THRESHOLD = 0.035
MATCH_THRESHOLD = 0.08
ALARM_DB_THRESHOLD = 65.0

# 存储离线声纹模板
SOUND_TEMPLATES = {}
_SOUND_TEMPLATES_LOADED = False


def extract_enhanced_features_2d(y_track):
    """提取 2D 增强特征序列，保留时间维度 (MFCC + Delta + Delta-Delta)"""
    if len(y_track) == 0:
        return None
    mfcc = librosa.feature.mfcc(y=y_track, sr=TARGET_SR, n_mfcc=MFCC_N)
    mfcc_delta = librosa.feature.delta(mfcc)
    mfcc_delta2 = librosa.feature.delta(mfcc, order=2)
    enhanced_2d = np.vstack([mfcc, mfcc_delta, mfcc_delta2])
    norm = np.linalg.norm(enhanced_2d, axis=0) + 1e-8
    enhanced_2d_normalized = enhanced_2d / norm
    return enhanced_2d_normalized


def load_sound_templates():
    """初始化指纹库"""
    global SOUND_TEMPLATES, _SOUND_TEMPLATES_LOADED
    if _SOUND_TEMPLATES_LOADED:
        return
    _SOUND_TEMPLATES_LOADED = True
    _BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    template_dir = os.path.join(_BASE_DIR, "assets", "danger_sounds")
    if not os.path.exists(template_dir):
        os.makedirs(template_dir)
        logger.warning(f"请在 {template_dir} 中放入危险声音的音频文件！")
        return

    logger.info("正在初始化双轨声纹特征库 (DTW 2D 矩阵版)...")
    for file in os.listdir(template_dir):
        if file.endswith((".wav", ".mp3", ".flac")):
            path = os.path.join(template_dir, file)
            name = os.path.splitext(file)[0]
            try:
                y, sr = librosa.load(path, sr=TARGET_SR)
                template_fp_2d = extract_enhanced_features_2d(y)
                if template_fp_2d is not None:
                    SOUND_TEMPLATES[name] = template_fp_2d
                    logger.info(f"成功录入2D声纹: [{name}] (特征形状: {template_fp_2d.shape})")
            except Exception as e:
                logger.error(f"读取模板失败: {e}")


def calculate_db(y_array):
    """计算单轨分贝值"""
    if len(y_array) == 0:
        return 0.0
    norm_volume = np.max(np.abs(y_array))
    return max(0.0, min(120.0, 20 * np.log10(norm_volume + 1e-6) + 90))


def extract_and_match(y_track):
    """使用 DTW 计算 2D 时序特征的对齐距离"""
    if not SOUND_TEMPLATES or len(y_track) == 0:
        return None, float('inf')

    live_fingerprint_2d = extract_enhanced_features_2d(y_track)
    if live_fingerprint_2d is None:
        return None, float('inf')

    best_name = None
    min_dist = float('inf')

    for name, template_fp_2d in SOUND_TEMPLATES.items():
        try:
            D, wp = librosa.sequence.dtw(X=live_fingerprint_2d, Y=template_fp_2d, metric='cosine')
            normalized_dtw_dist = D[-1, -1] / len(wp)
            if normalized_dtw_dist < min_dist:
                min_dist = normalized_dtw_dist
                best_name = name
        except Exception as e:
            logger.warning(f"DTW计算失败 [{name}]: {e}")
            continue

    if min_dist > DTW_MATCH_THRESHOLD:
        return None, float('inf')

    return best_name, min_dist


def detect_from_file(audio_path: str, state_manager: AEDStateManager) -> dict:
    """从音频文件进行环境音检测（FastAPI 版入口）"""
    load_sound_templates()

    if not audio_path or not os.path.exists(audio_path):
        return state_manager.update_and_check("silence", 0.0, db_level=0.0)

    try:
        y_float, sr = librosa.load(audio_path, sr=TARGET_SR, mono=True)
    except Exception as e:
        logger.error(f"加载音频文件失败: {e}")
        return state_manager.update_and_check("silence", 0.0, db_level=0.0)

    # 截断到最近 1.5 秒
    max_samples = int(1.5 * TARGET_SR)
    if len(y_float) > max_samples:
        y_float = y_float[-max_samples:]

    global_db = calculate_db(y_float)
    if global_db < 45.0:
        return state_manager.update_and_check("silence", 0.0, db_level=global_db)

    try:
        y_harmonic, y_percussive = librosa.effects.hpss(y_float, margin=(1.2, 1.2))

        db_harmonic = calculate_db(y_harmonic)
        db_percussive = calculate_db(y_percussive)

        name_h, dist_h = extract_and_match(y_harmonic)
        name_p, dist_p = extract_and_match(y_percussive)

        logger.debug(
            f"[分离侦测] 总: {global_db:.0f}dB | 谐波轨: {db_harmonic:.0f}dB ({name_h} {dist_h:.3f}) | "
            f"瞬态轨: {db_percussive:.0f}dB ({name_p} {dist_p:.3f})"
        )

        detected_danger = None
        min_dist_found = float('inf')

        if (name_h and name_p and name_h == name_p and
            dist_h < DTW_MATCH_THRESHOLD and dist_p < DTW_MATCH_THRESHOLD):
            detected_danger = name_h
            min_dist_found = (dist_h + dist_p) / 2

        elif name_h and dist_h < DTW_MATCH_THRESHOLD * 0.8 and db_harmonic > ALARM_DB_THRESHOLD + 5:
            detected_danger = name_h
            min_dist_found = dist_h

        elif name_p and dist_p < DTW_MATCH_THRESHOLD * 0.8 and db_percussive > ALARM_DB_THRESHOLD + 5:
            detected_danger = name_p
            min_dist_found = dist_p

        if detected_danger:
            confidence = max(0.0, 1.0 - (min_dist_found / DTW_MATCH_THRESHOLD))
            return state_manager.update_and_check(
                detected_danger, confidence,
                (f"🚨 警报: {detected_danger}", "HIGH", "extreme-danger-alert"), db_level=global_db
            )

        elif global_db > 82.0:
            return state_manager.update_and_check(
                "high_noise", 0.5,
                (f"⚠️ 高噪音环境 ({global_db:.0f}dB)", "MEDIUM", "high-noise-alert"), db_level=global_db
            )

        else:
            return state_manager.update_and_check("safe", 0.0, db_level=global_db)

    except Exception as e:
        logger.error(f"抗干扰分离引擎出错: {e}")
        return state_manager.update_and_check("silence", 0.0, db_level=global_db)
