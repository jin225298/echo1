# ESP32-S3 视觉识别模块集成规格

## 硬件信息

| 项目 | 规格 |
|------|------|
| **产品名称** | 亚博智能 ESP32-S3视觉识别模块 |
| **核心芯片** | ESP32-S3 (Xtensa LX7 双核 240MHz) |
| **摄像头** | OV2640 (200万像素) |
| **WiFi** | 802.11 b/g/n |
| **接口** | UART串口 / USB |
| **供电** | 5V USB / 3.3V GPIO |

---

## 一、功能概述

### 1.1 核心功能

**实时物体识别 → 汉字显示**

```
摄像头看到碗 → AI识别为"bowl" → 显示汉字"碗"
摄像头看到杯子 → AI识别为"cup" → 显示汉字"杯"
摄像头看到苹果 → AI识别为"apple" → 显示汉字"苹果"
```

### 1.2 用户场景

> 小明（听障用户）在厨房看到一个陌生的容器，不知道叫什么。
> 他打开App的"实物识字"功能，将手机摄像头对准该容器。
> App实时识别出这是一个"碗"，屏幕上显示大号汉字"碗"，
> 同时展示"碗"的图片解释和例句，帮助小明理解并记住这个字。

---

## 二、技术架构

### 2.1 整体架构

```
┌─────────────────────────────────────────────────────────────┐
│                      字见 App                                 │
├─────────────────────────────────────────────────────────────┤
│                                                              │
│  ┌──────────────┐    WiFi/USB     ┌──────────────────┐      │
│  │ ESP32-S3     │ ◄──────────────►│ 移动设备/PC       │      │
│  │ 视觉识别模块  │   图传/控制      │ (App/Web)        │      │
│  └──────┬───────┘                 └────────┬─────────┘      │
│         │                                  │                │
│    OV2640摄像头                      ┌─────┴─────┐          │
│         │                            │           │          │
│         ▼                            ▼           ▼          │
│    ┌─────────┐              ┌────────────┐ ┌──────────┐    │
│    │ 实时图像  │              │ 物体识别AI  │ │ 汉字显示  │    │
│    │ 采集     │              │ (云端/端侧) │ │ + 解释   │    │
│    └─────────┘              └────────────┘ └──────────┘    │
│                                                              │
└─────────────────────────────────────────────────────────────┘
```

### 2.2 数据流

```
1. 图像采集
   ESP32-S3 → OV2640摄像头 → JPEG帧 (320x240 / 640x480)

2. 图像传输
   ESP32-S3 → WiFi → 移动设备App (MJPEG流 / WebSocket)
   或
   ESP32-S3 → USB串口 → PC端

3. 物体识别
   App → 云端AI API (通义千问VL / 百度图像识别)
   或
   App → 本地模型 (TensorFlow Lite / ONNX Runtime)

4. 结果展示
   识别结果 → 汉字映射 → 显示"碗" + 图片 + 释义
```

---

## 三、ESP32-S3 固件功能

### 3.1 核心功能模块

| 模块 | 功能 | 说明 |
|------|------|------|
| Camera Driver | 摄像头驱动 | OV2640初始化、帧采集 |
| WiFi Station | WiFi连接 | 连接热点或作为AP |
| MJPEG Streamer | 视频流服务 | HTTP MJPEG流 |
| WebSocket Client | 实时通信 | 与App双向通信 |
| UART Bridge | 串口通信 | USB直连模式 |

### 3.2 固件配置选项

```c
// camera_config.h
#define CAMERA_FRAME_SIZE FRAMESIZE_QVGA  // 320x240
#define CAMERA_JPEG_QUALITY 12            // JPEG质量
#define CAMERA_FB_COUNT 2                 // 帧缓冲数量

// wifi_config.h
#define WIFI_MODE WIFI_MODE_STA           // Station模式
#define WIFI_SSID "ZiJian_Camera_XXX"     // 默认SSID
#define WIFI_PASS ""                       // 开放热点
```

### 3.3 API接口

#### HTTP API

| 端点 | 方法 | 功能 |
|------|------|------|
| `/stream` | GET | MJPEG视频流 |
| `/capture` | GET | 单帧JPEG捕获 |
| `/status` | GET | 模块状态 |
| `/config` | POST | 配置更新 |

#### WebSocket消息

```json
// 客户端 → 模块
{
  "type": "capture",
  "quality": "high"
}

// 模块 → 客户端
{
  "type": "frame",
  "data": "base64_encoded_jpeg",
  "timestamp": 1234567890
}
```

---

## 四、App端集成

### 4.1 新增页面：实物识字

**路由**: `/scan`

**功能**:
1. 连接ESP32-S3模块（WiFi/USB）
2. 实时显示摄像头画面
3. 点击识别 → 调用AI识别API
4. 显示识别结果 → 汉字 + 图片 + 释义
5. 保存到识字库

### 4.2 API接口设计

```
POST /api/v1/scan/recognize

Request:
{
  "image": "base64_encoded_image",
  "mode": "object" | "text" | "scene"
}

Response:
{
  "success": true,
  "results": [
    {
      "label": "碗",
      "label_en": "bowl",
      "confidence": 0.95,
      "bbox": [100, 100, 200, 200],
      "char_info": {
        "pinyin": "wǎn",
        "strokes": 13,
        "radical": "石",
        "meaning": "盛饮食的器皿",
        "example": "他端起碗喝了一口水。"
      }
    }
  ]
}
```

### 4.3 离线识别支持

为支持弱网/离线场景，App可集成轻量级本地模型：

| 方案 | 模型大小 | 准确率 | 支持类别 |
|------|---------|--------|---------|
| TensorFlow Lite | ~10MB | 85% | 80类常见物品 |
| ONNX Runtime | ~15MB | 88% | 100类常见物品 |
| 云端API | - | 95% | 10000+类 |

---

## 五、数据库扩展

### 5.1 新增表：物体识别记录

```sql
CREATE TABLE object_recognition_records (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id UUID REFERENCES profiles(id),
  image_url TEXT,                    -- 存储的图片URL
  label_zh TEXT NOT NULL,            -- 识别结果(中文)
  label_en TEXT,                     -- 识别结果(英文)
  confidence DECIMAL(4,3),           -- 置信度
  recognized_at TIMESTAMPTZ DEFAULT NOW(),
  saved_to_wordbook BOOLEAN DEFAULT FALSE,
  created_at TIMESTAMPTZ DEFAULT NOW()
);

CREATE INDEX idx_orr_user_time ON object_recognition_records(user_id, recognized_at DESC);
```

### 5.2 新增表：物体-汉字映射

```sql
CREATE TABLE object_char_mapping (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  object_label_en TEXT UNIQUE NOT NULL,  -- 英文标签
  char_zh TEXT NOT NULL,                 -- 对应汉字
  pinyin TEXT,                           -- 拼音
  category TEXT,                         -- 分类(餐具、家具、食物...)
  created_at TIMESTAMPTZ DEFAULT NOW()
);

-- 预置常见物品映射
INSERT INTO object_char_mapping (object_label_en, char_zh, pinyin, category) VALUES
('bowl', '碗', 'wǎn', '餐具'),
('cup', '杯', 'bēi', '餐具'),
('apple', '苹果', 'píng guǒ', '水果'),
('book', '书', 'shū', '文具'),
('phone', '手机', 'shǒu jī', '电子产品'),
-- ... 更多映射
;
```

---

## 六、任务分解

### 新增任务（P1优先级）

| 任务ID | 类型 | 描述 | 预估工时 |
|--------|------|------|---------|
| TASK-HW-001 | 硬件 | ESP32-S3固件开发（摄像头+WiFi+MJPEG） | 3天 |
| TASK-HW-002 | 硬件 | ESP32-S3 WebSocket通信模块 | 2天 |
| TASK-BE-014 | 后端 | 物体识别API（集成通义千问VL） | 2天 |
| TASK-BE-015 | 后端 | 物体-汉字映射服务 | 1天 |
| TASK-FE-009 | 前端 | 实物识字页面（摄像头连接+识别+展示） | 3天 |
| TASK-FE-010 | 前端 | WiFi设备发现与连接组件 | 1天 |
| TASK-AI-006 | AI | 本地轻量级识别模型集成（TFLite） | 2天 |

---

## 七、技术风险

| 风险 | 影响 | 应对策略 |
|------|------|---------|
| WiFi连接不稳定 | 用户体验差 | 支持USB直连模式作为备选 |
| 识别延迟高 | 实时性差 | 本地模型优先，云端兜底 |
| 物体类别有限 | 覆盖不足 | 持续扩充映射表，用户反馈机制 |
| 光线不足影响识别 | 准确率下降 | 提示用户开启闪光灯/改善环境 |

---

## 八、验收标准

### 功能验收

- [ ] ESP32-S3可通过WiFi传输实时视频流到App
- [ ] App可实时显示摄像头画面（延迟<200ms）
- [ ] 点击识别后3秒内返回结果
- [ ] 识别结果正确显示对应汉字
- [ ] 识别结果可保存到识字库
- [ ] 支持USB直连模式（备选）

### 性能验收

- [ ] 视频帧率 ≥ 15fps
- [ ] 识别准确率 ≥ 85%（常见物品）
- [ ] WiFi连接稳定性 ≥ 95%

---

## 九、参考资源

- [ESP32-S3 技术参考手册](https://www.espressif.com/sites/default/files/documentation/esp32-s3_technical_reference_manual_en.pdf)
- [ESP32 Camera Driver](https://github.com/espressif/esp32-camera)
- [通义千问VL API文档](https://help.aliyun.com/zh/dashscope/developer-reference/tongyi-qianwen-vl)
- [TensorFlow Lite 物体检测](https://www.tensorflow.org/lite/models/object_detection/overview)
