"""
Audio Event Detection (AED) State Manager — 状态机与滞回阈值
从原项目 ui/state.py 迁移，去掉 numpy 依赖（未使用）
"""
import time
from collections import deque


class AEDStateManager:
    """环境音状态管理器：使用滑动窗口与滞回阈值，解决误报与不解除问题
    支持双模式：1) 分贝模式（基于实际音量变化判断距离）2) 置信度模式（备用）"""

    def __init__(self, window_size=5, trigger_avg=0.6, trigger_single=0.8, release_avg=0.2, cooldown=3.0,
                 db_window_size=10, db_trigger=65.0, db_release=55.0, db_decrease_threshold=5.0):
        self.window_size = window_size
        self.trigger_avg = trigger_avg
        self.trigger_single = trigger_single
        self.release_avg = release_avg
        self.cooldown = cooldown

        self.db_window_size = db_window_size
        self.db_trigger = db_trigger
        self.db_release = db_release
        self.db_decrease_threshold = db_decrease_threshold
        self.use_db_mode = True

        self.history = {}
        self.db_history = deque(maxlen=db_window_size)
        self.is_alerting = False
        self.last_alert_time = 0.0
        self.current_danger_info = None
        self.current_alert_label = None
        self.alert_trigger_db = None
        self.mode_used = "NONE"

    def update_and_check(self, label: str, score: float, danger_info: tuple = None, db_level: float = None) -> dict:
        """更新状态并检查是否触发/解除警报"""
        current_time = time.time()

        if db_level is not None:
            self.db_history.append(db_level)

        keys_to_remove = []

        if label is None or label == "silence":
            for k in list(self.history.keys()):
                self.history[k].append(0.0)
                if abs(sum(self.history[k])) < 1e-9 and k != self.current_alert_label:
                    keys_to_remove.append(k)
            if db_level is None:
                self.db_history.append(0.0)
        else:
            if label not in self.history:
                self.history[label] = deque([0.0] * self.window_size, maxlen=self.window_size)

            for k in list(self.history.keys()):
                if k == label:
                    self.history[k].append(score)
                else:
                    self.history[k].append(0.0)

                if abs(sum(self.history[k])) < 1e-9 and k != self.current_alert_label:
                    keys_to_remove.append(k)

        for k in keys_to_remove:
            del self.history[k]

        # 滞回阈值：警报解除逻辑
        if self.is_alerting:
            if self.current_alert_label in self.history:
                avg_score = sum(self.history[self.current_alert_label]) / self.window_size
            else:
                avg_score = 0.0

            should_release = False
            release_reason = ""

            if self.use_db_mode and db_level is not None and len(self.db_history) >= 3:
                db_decrease = self.alert_trigger_db - db_level if self.alert_trigger_db else 0

                if (db_level < self.db_release and
                    db_decrease >= self.db_decrease_threshold and
                    (current_time - self.last_alert_time) >= self.cooldown):
                    should_release = True
                    release_reason = f"分贝下降: {self.alert_trigger_db:.1f}dB → {db_level:.1f}dB"
                    self.mode_used = "DB"
                elif db_level < self.db_release and (current_time - self.last_alert_time) >= self.cooldown:
                    should_release = True
                    release_reason = f"分贝降至安全水平: {db_level:.1f}dB < {self.db_release}dB"
                    self.mode_used = "DB"

            if not should_release:
                if avg_score < self.release_avg and (current_time - self.last_alert_time) >= self.cooldown:
                    should_release = True
                    release_reason = f"置信度降至安全: {avg_score:.2f} < {self.release_avg}"
                    self.mode_used = "CONFIDENCE"
                else:
                    if avg_score > self.trigger_avg:
                        self.last_alert_time = current_time

            if should_release:
                self.is_alerting = False
                self.current_danger_info = None
                self.current_alert_label = None
                self.alert_trigger_db = None

        # 警报触发逻辑
        if not self.is_alerting and label and label != "silence" and danger_info:
            avg_score = sum(self.history[label]) / self.window_size
            triggered = False
            trigger_reason = ""

            if self.use_db_mode and db_level is not None:
                if db_level >= self.db_trigger:
                    triggered = True
                    trigger_reason = f"分贝触发: {db_level:.1f}dB >= {self.db_trigger}dB"
                    self.mode_used = "DB"
                    self.alert_trigger_db = db_level

            if not triggered:
                if avg_score > self.trigger_avg or score > self.trigger_single:
                    triggered = True
                    trigger_reason = f"置信度触发: 单帧={score:.2f}, 均分={avg_score:.2f}"
                    self.mode_used = "CONFIDENCE"
                    self.alert_trigger_db = db_level

            if triggered:
                self.is_alerting = True
                self.last_alert_time = current_time
                self.current_danger_info = danger_info
                self.current_alert_label = label

        # 返回结果
        current_db = db_level if db_level is not None else 0
        if self.is_alerting and self.current_danger_info:
            zh_label, level, css = self.current_danger_info
            return {
                "is_danger": True,
                "label": zh_label,
                "level": level,
                "css": css,
                "db_level": current_db,
                "mode": self.mode_used,
                "distance_status": self._get_distance_status(current_db)
            }
        else:
            return {
                "is_danger": False,
                "label": "安全环境音",
                "level": "NONE",
                "css": "",
                "db_level": current_db,
                "mode": self.mode_used,
                "distance_status": "SAFE"
            }

    def _get_distance_status(self, current_db: float) -> str:
        if current_db >= 80:
            return "VERY_CLOSE"
        elif current_db >= 70:
            return "CLOSE"
        elif current_db >= 60:
            return "MEDIUM"
        elif current_db >= 50:
            return "FAR"
        else:
            return "VERY_FAR"
