# 架构设计 v1 —— 性能优先方案
# "字见" 聋哑人识字辅助系统

> **设计者**: 架构师 A（性能导向）
> **设计哲学**: 慢就是犯罪。能用 O(1) 绝不用 O(n)。缓存是信仰。

---

## 1. 核心设计理念

```
性能铁律：
├── 1. 用户感知延迟 < 200ms（非生成类接口）
├── 2. 生图/生视频走异步，绝不阻塞主线程
├── 3. 热数据全部驻留内存，冷数据才落盘
├── 4. 零拷贝传输，减少序列化开销
├── 5. 连接复用到极致，杜绝短连接浪费
└── 6. 预计算 > 实时计算，能提前算好的绝不临时算
```

**核心原则**：

| 原则 | 说明 |
|------|------|
| **Cache-First** | 任何读请求先命中缓存，缓存未命中才查库 |
| **Async-Everything** | 所有重计算（生图/生视频/NLP）全部异步化 |
| **Pre-Compute** | 常用汉字的可视化资源预先生成并缓存 |
| **Connection Pool** | 所有外部依赖（DB/Redis/AI API）均走连接池 |
| **Binary Protocol** | 内部服务通信用 gRPC/Protobuf，拒绝 JSON 开销 |

---

## 2. 系统架构图

```
                                    ┌─────────────────────┐
                                    │      CDN Layer       │
                                    │  (汉字图片/视频缓存) │
                                    └─────────┬───────────┘
                                              │
                           ┌──────────────────▼──────────────────┐
                           │          API Gateway (Nginx)         │
                           │    ┌─────────────────────────────┐  │
                           │    │ Rate Limiter │ JWT Verify    │  │
                           │    │ (lua-resty)  │ (lua-resty)   │  │
                           │    └─────────────────────────────┘  │
                           └──────┬──────────┬──────────┬────────┘
                                  │          │          │
                    ┌─────────────▼┐  ┌──────▼──────┐  ▼─────────────┐
                    │ Auth Service  │  │ Core API    │  │ Media Service │
                    │ (Rust/Axum)   │  │ (Rust/Axum) │  │ (Go/Fiber)   │
                    │               │  │             │  │              │
                    │ ·JWT 签发/验证│  │ ·识字库CRUD │  │ ·图片上传    │
                    │ ·Token缓存   │  │ ·学习进度   │  │ ·视频流转发  │
                    │ ·会话管理    │  │ ·汉字查询   │  │ ·文件分片    │
                    └──────┬───────┘  └──────┬──────┘  └──────┬───────┘
                           │                 │                │
          ┌────────────────┼─────────────────┼────────────────┼──────────┐
          │                │     Redis Cluster (热数据层)      │          │
          │  ┌─────────────▼──────────────────▼───────────────▼───────┐  │
          │  │  Session Cache │ 汉字元数据 │ 用户学习进度 │ 限流计数  │  │
          │  │  TTL: 30min   │ TTL: 24h   │ TTL: 1h      │ TTL: 1s  │  │
          │  └────────────────────────────────────────────────────────┘  │
          └──────────────────────────────────────────────────────────────┘
                           │                 │                │
          ┌────────────────▼─────────────────▼────────────────▼──────────┐
          │                    Message Queue (NATS JetStream)            │
          │  ┌──────────┐  ┌──────────────┐  ┌───────────────────────┐  │
          │  │ img.gen   │  │ video.gen    │  │ nlp.convert           │  │
          │  │ (生图任务)│  │ (生视频任务) │  │ (手语→书面语转换任务) │  │
          │  └─────┬────┘  └──────┬───────┘  └───────────┬───────────┘  │
          └────────┼──────────────┼──────────────────────┼──────────────┘
                   │              │                      │
          ┌────────▼──────────────▼──────────────────────▼──────────────┐
          │              AI Worker Pool (GPU Nodes)                      │
          │  ┌─────────────┐ ┌──────────────┐ ┌──────────────────────┐ │
          │  │ Image Gen    │ │ Video Gen    │ │ NLP Engine           │ │
          │  │ Worker ×N    │ │ Worker ×N    │ │ Worker ×N            │ │
          │  │              │ │              │ │                      │ │
          │  │ ·Stable Diff │ │ ·AnimateDiff │ │ ·微调 LLM            │ │
          │  │ ·LoRA 汉字  │ │ ·笔画动画   │ │ ·手语语序→标准语序   │ │
          │  │ ·批量推理   │ │ ·预渲染缓存 │ │ ·语法修正            │ │
          │  └──────┬──────┘ └──────┬───────┘ └──────────┬───────────┘ │
          └─────────┼───────────────┼────────────────────┼─────────────┘
                    │               │                    │
          ┌─────────▼───────────────▼────────────────────▼─────────────┐
          │                    Object Storage (MinIO/S3)                │
          │         生成的图片、视频、音频资源持久化存储                  │
          └───────────────────────────┬────────────────────────────────┘
                                      │
          ┌───────────────────────────▼────────────────────────────────┐
          │                    PostgreSQL (主数据库)                    │
          │  ┌────────────┐ ┌─────────────┐ ┌──────────────────────┐  │
          │  │ users       │ │ characters  │ │ learning_records     │  │
          │  │ (用户表)    │ │ (汉字表)    │ │ (学习记录表)         │  │
          │  └────────────┘ └─────────────┘ └──────────────────────┘  │
          │                                                            │
          │  优化: 分区表 + 覆盖索引 + 只读副本                        │
          └────────────────────────────────────────────────────────────┘
```

---

## 3. 关键技术选型

| 组件 | 选型 | 性能理由 |
|------|------|----------|
| **API Gateway** | Nginx + OpenResty (LuaJIT) | 单机 10w+ QPS，Lua 脚本在网关层完成限流/JWT验证，请求不进应用层即可拦截 |
| **核心服务** | Rust (Axum) | 零GC、零运行时开销、async/await 原生支持，单核吞吐量碾压 Go/Java/Node |
| **媒体服务** | Go (Fiber) | 高并发 I/O 友好，goroutine 轻量级调度，处理文件上传/流转发性能优异 |
| **缓存层** | Redis 7 Cluster | 单节点 10w+ QPS 读，Pipeline 批量操作，支持 Lua 脚本原子操作 |
| **消息队列** | NATS JetStream | 单节点 1000w+ msg/s，延迟 < 1ms，比 Kafka 轻量 10 倍，适合中等规模 |
| **主数据库** | PostgreSQL 16 | 覆盖索引、物化视图、分区表、并行查询，JSONB 支持半结构化存据 |
| **对象存储** | MinIO (S3 兼容) | 自建低延迟，避免云 S3 跨网络开销；支持分片上传、直链访问 |
| **CDN** | CloudFlare / 自建 Varnish | 静态资源（汉字图片/视频）边缘缓存，命中率 > 95% 时 TTFB < 20ms |
| **生图引擎** | Stable Diffusion + TensorRT | TensorRT 加速推理 3-5x，LoRA 微调汉字风格，批量推理提升 GPU 利用率 |
| **生视频引擎** | FFmpeg + 预渲染模板 | 笔画动画预渲染为模板，运行时仅做合成，避免实时渲染开销 |
| **NLP 引擎** | 微调 Qwen2.5-7B + vLLM | vLLM PagedAttention 推理吞吐量是 HuggingFace 的 24x，支持连续批处理 |
| **序列化协议** | Protobuf (内部) / JSON (外部) | 内部通信 Protobuf 体积小 3-10x、解析快 20-100x；外部保留 JSON 兼容性 |
| **容器编排** | K8s + Knative | GPU Worker 按需扩缩容，空闲时缩到 0，节省 GPU 成本 |

---

## 4. 数据结构设计（极简高效）

### 4.1 核心表设计

```sql
-- ============================================================
-- 用户表：极简字段，高频字段前置
-- 索引策略：覆盖索引消除回表
-- ============================================================
CREATE TABLE users (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    phone       VARCHAR(15) NOT NULL,           -- 手机号登录（聋哑人友好）
    pwd_hash    BYTEA NOT NULL,                 -- bcrypt hash, 60 bytes 固定长度
    nickname    VARCHAR(32) DEFAULT '',
    level       SMALLINT DEFAULT 1,             -- 识字等级 1-10
    created_at  TIMESTAMPTZ DEFAULT NOW(),
    last_active TIMESTAMPTZ DEFAULT NOW()
);

-- 登录查询：手机号 → id + pwd_hash，覆盖索引，零回表
CREATE UNIQUE INDEX idx_users_phone_covering
    ON users (phone) INCLUDE (id, pwd_hash);

-- ============================================================
-- 汉字表：预计算所有衍生数据，查询时零计算
-- 总量约 8000 常用字，全表可驻留内存
-- ============================================================
CREATE TABLE characters (
    id              INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    char_value      CHAR(1) NOT NULL,            -- 单个汉字，定长 3 bytes (UTF-8)
    pinyin          VARCHAR(10) NOT NULL,         -- 拼音
    stroke_count    SMALLINT NOT NULL,            -- 笔画数（预计算）
    stroke_order    SMALLINT[] NOT NULL,          -- 笔画顺序数组（预计算）
    radical         CHAR(1) NOT NULL,             -- 部首
    frequency_rank  SMALLINT NOT NULL,            -- 使用频率排名（预计算）
    difficulty      SMALLINT NOT NULL,            -- 难度等级 1-5（预计算）
    img_url         VARCHAR(200) DEFAULT '',      -- 预生成图片 URL
    video_url       VARCHAR(200) DEFAULT '',      -- 预生成视频 URL
    mnemonic        VARCHAR(500) DEFAULT '',      -- 记忆口诀
    related_chars   INTEGER[] DEFAULT '{}'        -- 关联字 ID 数组（形近字/音近字）
);

-- 按等级+频率查询：教学核心路径
CREATE INDEX idx_chars_difficulty_freq
    ON characters (difficulty, frequency_rank) INCLUDE (char_value, pinyin, img_url);

-- 按部首查询：部首检索功能
CREATE INDEX idx_chars_radical
    ON characters (radical) INCLUDE (char_value, difficulty);

-- 精确字符查询
CREATE UNIQUE INDEX idx_chars_value
    ON characters (char_value) INCLUDE (id, pinyin, stroke_count, img_url, video_url);

-- ============================================================
-- 学习记录表：按用户分区，查询只扫描单用户分区
-- 使用 BRIN 索引降低索引空间
-- ============================================================
CREATE TABLE learning_records (
    id          BIGINT GENERATED ALWAYS AS IDENTITY,
    user_id     BIGINT NOT NULL,
    char_id     INTEGER NOT NULL,
    accuracy    SMALLINT NOT NULL,               -- 正确率 0-100
    practice_ts TIMESTAMPTZ DEFAULT NOW(),
    dur_ms      INTEGER DEFAULT 0,               -- 练习耗时（毫秒）
    PRIMARY KEY (user_id, id)                    -- 复合主键，user_id 前置
) PARTITION BY HASH (user_id);

-- 创建 8 个 hash 分区（可根据用户量调整）
CREATE TABLE learning_records_p0 PARTITION OF learning_records FOR VALUES WITH (MODULUS 8, REMAINDER 0);
CREATE TABLE learning_records_p1 PARTITION OF learning_records FOR VALUES WITH (MODULUS 8, REMAINDER 1);
CREATE TABLE learning_records_p2 PARTITION OF learning_records FOR VALUES WITH (MODULUS 8, REMAINDER 2);
CREATE TABLE learning_records_p3 PARTITION OF learning_records FOR VALUES WITH (MODULUS 8, REMAINDER 3);
CREATE TABLE learning_records_p4 PARTITION OF learning_records FOR VALUES WITH (MODULUS 8, REMAINDER 4);
CREATE TABLE learning_records_p5 PARTITION OF learning_records FOR VALUES WITH (MODULUS 8, REMAINDER 5);
CREATE TABLE learning_records_p6 PARTITION OF learning_records FOR VALUES WITH (MODULUS 8, REMAINDER 6);
CREATE TABLE learning_records_p7 PARTITION OF learning_records FOR VALUES WITH (MODULUS 8, REMAINDER 7);

-- 用户最近学习记录（高频查询）
CREATE INDEX idx_lr_user_ts ON learning_records (user_id, practice_ts DESC)
    INCLUDE (char_id, accuracy);

-- ============================================================
-- 用户识字库：个性化学习词表
-- ============================================================
CREATE TABLE user_vocabulary (
    user_id     BIGINT NOT NULL,
    char_id     INTEGER NOT NULL,
    status      SMALLINT DEFAULT 0,              -- 0=未学 1=学习中 2=已掌握
    next_review TIMESTAMPTZ,                     -- 下次复习时间（间隔重复算法预计算）
    ease_factor SMALLINT DEFAULT 250,            -- 难度因子 ×100（SM-2 算法）
    review_cnt  SMALLINT DEFAULT 0,              -- 复习次数
    PRIMARY KEY (user_id, char_id)               -- 天然聚簇，同用户数据物理相邻
);

-- 获取待复习汉字：核心学习路径，必须极快
CREATE INDEX idx_uv_review
    ON user_vocabulary (user_id, status, next_review)
    WHERE status < 2;                            -- 部分索引，排除已掌握的字
```

### 4.2 Redis 数据结构（内存层）

```
┌─────────────────────────────────────────────────────────────────┐
│ Key 设计原则：短 key + 二进制 value + 合理 TTL                    │
├─────────────────────────────────────────────────────────────────┤
│                                                                 │
│  SESSION（会话）                                                 │
│  Key:   s:{user_id}                                             │
│  Type:  String (JWT payload, MessagePack 序列化)                 │
│  TTL:   1800s (30min)                                           │
│  说明:  网关层 Lua 直接读取验证，不进应用层                        │
│                                                                 │
│  CHAR_META（汉字元数据，全量缓存）                                │
│  Key:   c:{char_id}                                             │
│  Type:  Hash { v:字, p:拼音, s:笔画, i:图URL, d:视频URL }       │
│  TTL:   86400s (24h)，启动时预热                                  │
│  说明:  ~8000 key × ~500B ≈ 4MB，轻松全量驻留                    │
│                                                                 │
│  CHAR_LOOKUP（汉字反查，字符→ID）                                 │
│  Key:   cl:{汉字UTF8}                                           │
│  Type:  String (char_id)                                        │
│  TTL:   86400s                                                  │
│  说明:  O(1) 精确查找，替代数据库 LIKE 查询                       │
│                                                                 │
│  USER_PROGRESS（用户学习进度快照）                                │
│  Key:   up:{user_id}                                            │
│  Type:  Hash { total:已学总数, mastered:已掌握, streak:连续天数 } │
│  TTL:   3600s (1h)                                              │
│  说明:  Dashboard 展示用，异步刷新                                │
│                                                                 │
│  REVIEW_QUEUE（待复习队列）                                       │
│  Key:   rq:{user_id}                                            │
│  Type:  Sorted Set (score=next_review_timestamp, member=char_id)│
│  TTL:   3600s                                                   │
│  说明:  ZRANGEBYSCORE 取 top N，O(log N) 复杂度                  │
│                                                                 │
│  RATE_LIMIT（接口限流）                                           │
│  Key:   rl:{user_id}:{endpoint_hash}                            │
│  Type:  String (计数器)                                          │
│  TTL:   1s (滑动窗口)                                            │
│  说明:  Lua 脚本原子 INCR + EXPIRE                               │
│                                                                 │
│  TASK_STATUS（异步任务状态）                                      │
│  Key:   t:{task_id}                                             │
│  Type:  Hash { status, progress, result_url, error }             │
│  TTL:   3600s                                                   │
│  说明:  客户端轮询任务状态（或 WebSocket 推送）                    │
│                                                                 │
└─────────────────────────────────────────────────────────────────┘
```

---

## 5. 并发模型

```
                          请求并发处理模型
┌─────────────────────────────────────────────────────────────┐
│                                                             │
│  Layer 1: Nginx (epoll, 事件驱动)                           │
│  ├── worker_processes = CPU 核数                            │
│  ├── worker_connections = 65535                              │
│  ├── 单机并发连接 > 100K                                    │
│  └── Lua 协程处理限流/认证（零系统调用开销）                  │
│                                                             │
│  Layer 2: Rust/Axum (Tokio 异步运行时)                      │
│  ├── 多线程 + 任务窃取调度器                                 │
│  ├── 每个连接 < 1KB 栈空间（vs Go goroutine 8KB）           │
│  ├── 零拷贝请求体解析 (bytes crate)                         │
│  └── 连接复用：HTTP/2 多路复用                               │
│                                                             │
│  Layer 3: AI Worker (进程级隔离)                             │
│  ├── 每 GPU 独立 Worker 进程                                │
│  ├── NATS 消费者组实现负载均衡                               │
│  ├── 批量推理：攒 batch 后统一执行（延迟换吞吐）             │
│  └── GPU 显存池化：多模型共享显存                            │
│                                                             │
└─────────────────────────────────────────────────────────────┘

        并发控制机制
┌────────────────────────────────────────────┐
│  组件         │ 并发模型      │ 连接池大小  │
├───────────────┼───────────────┼────────────┤
│  PG 连接池    │ deadpool-pg   │ min=10     │
│  (Rust 侧)   │               │ max=50     │
│               │               │ idle=30s   │
├───────────────┼───────────────┼────────────┤
│  Redis 连接池 │ deadpool-redis│ min=20     │
│  (Rust 侧)   │               │ max=100    │
│               │               │ idle=60s   │
├───────────────┼───────────────┼────────────┤
│  NATS 连接    │ 长连接复用    │ per-svc: 2 │
│               │ 消费者组: 3   │ sub: 100   │
├───────────────┼───────────────┼────────────┤
│  HTTP Client  │ reqwest 连接池│ per-host:  │
│  (调外部API)  │ HTTP/2 多路   │ max=20     │
└────────────────────────────────────────────┘
```

---

## 6. 性能优化策略

### 6.1 多级缓存架构

```
  请求
   │
   ▼
┌──────────────────┐    命中率 > 60%
│ L1: 进程内缓存    │◄── 汉字元数据、热 Token
│ (moka, LRU, 64MB)│    延迟: < 1μs
└────────┬─────────┘
         │ Miss
         ▼
┌──────────────────┐    命中率 > 95%（L1+L2 合计）
│ L2: Redis Cluster │◄── 会话、进度、任务状态
│ (分片, 主从)      │    延迟: < 1ms
└────────┬─────────┘
         │ Miss
         ▼
┌──────────────────┐    命中率 > 99.5%（L1+L2+L3 合计）
│ L3: PostgreSQL    │◄── 冷数据、历史记录
│ (只读副本)        │    延迟: < 5ms
└──────────────────┘

CDN 层（独立于上述链路）:
  生成的图片/视频 → CDN 边缘节点
  命中率目标 > 95%
  TTFB < 20ms
```

### 6.2 缓存策略详解

| 数据类型 | 缓存层级 | 更新策略 | 失效策略 |
|---------|---------|---------|---------|
| 汉字元数据 | L1 + L2 | Write-Through | TTL 24h + 启动预热 |
| 用户会话 | L2 | Write-Through | TTL 30min + 主动删除 |
| 学习进度摘要 | L2 | Write-Behind (异步) | TTL 1h + 事件驱动刷新 |
| 待复习队列 | L2 | Write-Behind | TTL 1h + 学习完成时刷新 |
| 生成图片 | CDN + S3 | Write-Once | TTL 30d（不可变资源） |
| 生成视频 | CDN + S3 | Write-Once | TTL 30d（不可变资源） |
| NLP 翻译结果 | L2 | Write-Through | TTL 1h + LRU 淘汰 |

### 6.3 预计算策略（核心性能杀手锏）

```
┌─────────────────────────────────────────────────────────────┐
│  预计算 = 把运行时计算挪到构建时 / 低峰时                      │
├─────────────────────────────────────────────────────────────┤
│                                                             │
│  1. 常用 3500 字可视化资源预生成                              │
│     - 离线批量生成图片 → S3 → CDN 预热                       │
│     - 离线批量生成笔画动画视频 → S3 → CDN 预热               │
│     - 用户请求时直接返回 CDN URL，零计算                      │
│                                                             │
│  2. 间隔重复算法预调度                                       │
│     - 每日凌晨 Cron 任务：                                   │
│       扫描 next_review < tomorrow 的记录                     │
│       → 批量写入 Redis Sorted Set                            │
│     - 用户打开 App 时直接读 Redis，不查数据库                 │
│                                                             │
│  3. 用户进度聚合预计算                                       │
│     - 每次学习完成 → 异步 MQ → Worker 更新聚合缓存           │
│     - Dashboard 展示直接读缓存，不做 COUNT/SUM               │
│                                                             │
│  4. NLP 翻译缓存                                            │
│     - 相同输入句子 → SHA256 hash 做 key                      │
│     - 命中缓存直接返回，不调 LLM                             │
│     - 常见句式（教材例句）预翻译并缓存                        │
│                                                             │
└─────────────────────────────────────────────────────────────┘
```

### 6.4 索引优化原则

```
黄金法则：
1. 覆盖索引消除回表 —— INCLUDE 所有需要的列
2. 部分索引减少体积 —— WHERE 过滤掉不需要的行
3. 复合索引遵循最左前缀 —— 高选择性列在前
4. BRIN 索引用于时序数据 —— learning_records.practice_ts
5. 禁止 SELECT * —— 只查需要的列，配合覆盖索引
```

---

## 7. API 设计

### 7.1 接口总览

```
API 设计原则：
├── RESTful 对外，gRPC 对内
├── 响应体极简，不返回冗余字段
├── 批量接口优先于逐条接口
├── 分页用 cursor-based，不用 offset（大偏移量性能灾难）
└── 异步任务统一走 {task_id} + 轮询/WebSocket 模式
```

### 7.2 接口定义

```
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 认证模块 (Auth)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

POST /api/v1/auth/sms-code
  → 发送验证码
  Body: { phone: string }
  Resp: { ok: true }
  限流: 1次/60s/手机号

POST /api/v1/auth/login
  → 验证码登录/注册一体
  Body: { phone: string, code: string }
  Resp: { token: string, expires_in: 1800 }
  性能: JWT 签发 < 1ms (Ed25519)

POST /api/v1/auth/refresh
  → Token 续期
  Header: Authorization: Bearer {token}
  Resp: { token: string, expires_in: 1800 }

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 汉字模块 (Characters)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

GET /api/v1/chars/:char
  → 查询单个汉字详情
  Resp: { id, char, pinyin, strokes, radical, img_url, video_url, mnemonic }
  性能: L1 缓存命中 < 0.1ms | L2 命中 < 2ms

GET /api/v1/chars?difficulty=2&cursor=xxx&limit=20
  → 按难度等级分页获取汉字列表
  Resp: { items: [...], next_cursor: string | null }
  性能: 覆盖索引扫描 < 3ms

POST /api/v1/chars/:id/generate-image
  → 异步生成汉字可视化图片（非预生成时触发）
  Resp: { task_id: string }
  性能: 入队 < 5ms，生成 3-8s

POST /api/v1/chars/:id/generate-video
  → 异步生成笔画动画视频
  Resp: { task_id: string }
  性能: 入队 < 5ms，生成 5-15s

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 学习模块 (Learning)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

GET /api/v1/learn/review-queue?limit=10
  → 获取待复习汉字队列
  Resp: { items: [{ char_id, char, img_url, due_at }] }
  性能: Redis ZRANGEBYSCORE < 1ms

POST /api/v1/learn/record
  → 提交学习记录（批量）
  Body: { records: [{ char_id, accuracy, dur_ms }] }
  Resp: { ok: true }
  性能: 批量写入 + 异步更新缓存

GET /api/v1/learn/progress
  → 获取学习进度摘要
  Resp: { total, mastered, learning, streak_days, today_count }
  性能: 直读 Redis 缓存 < 1ms

GET /api/v1/learn/vocabulary?status=1&cursor=xxx&limit=20
  → 获取个人识字库
  Resp: { items: [{ char_id, char, status, next_review }], next_cursor }
  性能: 聚簇索引顺序扫描 < 3ms

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 NLP 模块 (语言转换)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

POST /api/v1/nlp/convert
  → 手语式语句 → 标准书面语转换
  Body: { text: string, context?: string }
  Resp: { task_id: string }  (异步)
  性能: 缓存命中 < 2ms | 模型推理 200-500ms

GET /api/v1/nlp/convert/:task_id
  → 查询转换结果
  Resp: { status, result?: { original, converted, confidence } }

━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
 通用 (Tasks)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

GET /api/v1/tasks/:task_id
  → 查询异步任务状态（统一入口）
  Resp: { status: "pending"|"processing"|"done"|"failed",
          progress?: number,
          result_url?: string,
          error?: string }
  性能: Redis 直读 < 1ms

WS /api/v1/ws
  → WebSocket 连接（任务完成推送）
  Event: { type: "task_complete", task_id, result_url }
  性能: 替代轮询，减少 90% 无效请求
```

---

## 8. 异步处理方案

```
┌────────────────────────────────────────────────────────────────┐
│                    异步任务处理流水线                             │
├────────────────────────────────────────────────────────────────┤
│                                                                │
│  Client                API Server              NATS            │
│    │                      │                     │              │
│    │  POST /generate-img  │                     │              │
│    │─────────────────────>│                     │              │
│    │                      │  publish(img.gen)   │              │
│    │                      │────────────────────>│              │
│    │                      │  set task status    │              │
│    │                      │──> Redis            │              │
│    │  { task_id: "xxx" }  │                     │              │
│    │<─────────────────────│                     │              │
│    │                      │                     │              │
│    │                      │           AI Worker │              │
│    │                      │              │◄─────│ consume      │
│    │                      │              │                     │
│    │                      │              │ GPU 推理 (3-8s)     │
│    │                      │              │                     │
│    │                      │              │──> S3 (上传结果)    │
│    │                      │              │──> Redis (更新状态) │
│    │                      │              │                     │
│    │  WS: task_complete   │◄─────────────│ publish(task.done)  │
│    │◄─ ─ ─ ─ ─ ─ ─ ─ ─ ─│              │                     │
│    │                      │              │                     │
│    │  GET /tasks/:id      │              │                     │
│    │─────────────────────>│              │                     │
│    │  { status, url }     │              │                     │
│    │◄─────────────────────│              │                     │
│                                                                │
├────────────────────────────────────────────────────────────────┤
│  延迟分解:                                                      │
│  ├── 入队: < 5ms (API → NATS)                                  │
│  ├── 调度: < 10ms (NATS → Worker)                               │
│  ├── 生图: 3-8s (GPU 推理)                                      │
│  ├── 上传: < 500ms (S3)                                         │
│  ├── 通知: < 5ms (NATS → API → WebSocket)                      │
│  └── 端到端: 4-9s（用户体感，有进度条）                           │
├────────────────────────────────────────────────────────────────┤
│                                                                │
│  批量推理优化 (Batching):                                       │
│  ├── Worker 攒批窗口: 100ms 或 batch_size=4（先到先触发）        │
│  ├── 单次批量推理 vs 4次单独推理: 吞吐量提升 3x                  │
│  └── 代价: 单请求延迟增加 ~100ms（可接受）                       │
│                                                                │
│  NLP 转换的特殊优化:                                             │
│  ├── 短文本 (< 50 字) 同步返回（vLLM 推理 < 300ms）             │
│  ├── 长文本 (>= 50 字) 走异步任务                                │
│  └── 缓存命中时直接同步返回（< 2ms）                             │
│                                                                │
└────────────────────────────────────────────────────────────────┘
```

### 异步任务保障机制

| 机制 | 实现 | 作用 |
|------|------|------|
| **消息持久化** | NATS JetStream | Worker 崩溃后消息不丢失，自动重投 |
| **超时控制** | Worker 端 30s 超时 | 防止单任务卡死 GPU |
| **死信队列** | 重试 3 次 → DLQ | 失败任务隔离，不阻塞正常任务 |
| **背压控制** | MaxAckPending = GPU数×2 | 防止 Worker 过载 |
| **幂等性** | task_id 去重 | 重复提交不产生重复任务 |

---

## 9. 性能指标预估

### 9.1 目标性能指标

```
┌─────────────────────────────────────────────────────────────┐
│                    性能指标 SLA                               │
├──────────────────┬──────────┬──────────┬────────────────────┤
│ 接口类型          │ P50      │ P99      │ 目标 QPS           │
├──────────────────┼──────────┼──────────┼────────────────────┤
│ 汉字查询          │ < 2ms    │ < 10ms   │ 5000               │
│ 学习进度查询      │ < 1ms    │ < 5ms    │ 3000               │
│ 待复习队列        │ < 1ms    │ < 5ms    │ 2000               │
│ 提交学习记录      │ < 5ms    │ < 20ms   │ 1000               │
│ 登录/认证         │ < 10ms   │ < 50ms   │ 500                │
│ NLP 转换(缓存命中)│ < 2ms    │ < 10ms   │ 1000               │
│ NLP 转换(模型推理)│ < 300ms  │ < 800ms  │ 50 (受 GPU 限制)   │
│ 生图 (入队)       │ < 5ms    │ < 20ms   │ 200                │
│ 生图 (端到端)     │ < 5s     │ < 10s    │ 受 GPU 数量限制     │
│ 生视频 (端到端)   │ < 8s     │ < 20s    │ 受 GPU 数量限制     │
├──────────────────┴──────────┴──────────┴────────────────────┤
│ 系统整体:                                                    │
│ ├── API 网关吞吐: > 50,000 QPS (单机)                        │
│ ├── 核心服务吞吐: > 10,000 QPS (单实例 Rust)                 │
│ ├── Redis 读吞吐: > 100,000 QPS (3节点 Cluster)              │
│ └── 可用性目标: 99.9% (API 层)                               │
└─────────────────────────────────────────────────────────────┘
```

### 9.2 资源消耗预估

```
┌──────────────────────────────────────────────────────┐
│ 组件              │ 规格               │ 数量        │
├───────────────────┼────────────────────┼────────────┤
│ API Gateway       │ 2C4G               │ 2 (主备)   │
│ Core API (Rust)   │ 4C8G               │ 2-4 (HPA)  │
│ Media Service (Go)│ 2C4G               │ 2          │
│ Redis Cluster     │ 4C16G              │ 3 (主从)   │
│ PostgreSQL        │ 8C32G + SSD        │ 1主1从     │
│ NATS              │ 2C4G               │ 3 (集群)   │
│ AI Worker (GPU)   │ A10 24GB VRAM      │ 2-4 (按需) │
│ MinIO             │ 4C8G + HDD         │ 4 (纠删码) │
├───────────────────┴────────────────────┴────────────┤
│ 预估月度成本(云):                                     │
│ ├── 非 GPU: ~¥3,000/月                               │
│ ├── GPU (2×A10 按需): ~¥8,000/月                     │
│ └── 总计: ~¥11,000/月                                │
│                                                      │
│ 存储增长预估:                                         │
│ ├── 汉字图片: ~8000字 × 200KB = 1.6GB (一次性)       │
│ ├── 汉字视频: ~8000字 × 5MB = 40GB (一次性)          │
│ ├── 用户自定义生成: ~100GB/年                         │
│ └── 数据库: ~10GB/年 (10万用户级别)                   │
└──────────────────────────────────────────────────────┘
```

---

## 10. 已知权衡

| # | 为性能牺牲了什么 | 具体表现 | 为什么值得 |
|---|----------------|---------|-----------|
| 1 | **代码可读性** | Rust 异步代码复杂度高，生命周期标注繁琐 | 换来零 GC 停顿 + 极致低延迟，聋哑人用户体验流畅无卡顿 |
| 2 | **开发速度** | Rust 学习曲线陡峭，开发周期比 Go/Python 长 30-50% | 运行时性能提升 2-5x，运维成本降低（内存安全，crash 少） |
| 3 | **数据一致性** | 学习进度用 Write-Behind 异步写入，可能丢失最近几秒数据 | 进度展示延迟 < 1s 可接受，极端情况丢失 1-2 条记录影响极小 |
| 4 | **存储成本** | 预生成 8000 字的图片/视频占 ~42GB | 换来用户请求时零计算、零等待，体验提升 100x |
| 5 | **系统复杂度** | 引入 NATS + Redis + CDN 多层架构 | 每一层都在消灭延迟：NATS 消灭阻塞，Redis 消灭 DB 查询，CDN 消灭网络延迟 |
| 6 | **部分容错** | NLP 翻译缓存可能返回过期结果 | TTL 1h 内语言规则不会变化，可接受的陈旧度 |

---

## 11. 风险点

| # | 风险 | 影响 | 缓解措施 |
|---|------|------|---------|
| 1 | **GPU 资源瓶颈** | 高峰期生图/NLP排队严重 | Knative 自动扩缩容 + 预生成覆盖 80% 请求 + 批量推理 |
| 2 | **Redis 单点故障** | 缓存雪崩导致 DB 过载 | Redis Cluster 3节点 + 本地 L1 缓存兜底 + DB 限流熔断 |
| 3 | **冷启动延迟** | 服务重启后缓存为空 | 启动预热脚本：汉字全量加载 < 5s（4MB 数据） |
| 4 | **NATS 消息积压** | Worker 处理不及时导致延迟飙升 | 背压控制 + 监控报警 + 弹性扩 Worker |
| 5 | **Rust 团队能力** | 招聘困难，上手周期长 | 核心模块 Rust，非核心模块可降级为 Go 实现 |
| 6 | **缓存与DB数据不一致** | 用户看到过期数据 | 关键路径 Write-Through + 次要路径可容忍短暂不一致 |
| 7 | **CDN 预热不完整** | 首次请求未命中 CDN | 部署后自动触发 CDN 预热任务，覆盖 TOP 3500 常用字 |

---

## 12. 关键请求链路延迟分析

```
场景 1: 用户打开 App 加载学习页面
─────────────────────────────────────────────
Client → Nginx (JWT验证, Lua, 0.5ms)
       → Core API (路由分发, 0.3ms)
       → Redis (读进度+复习队列, 并行, 0.8ms)
       → 响应序列化 (0.2ms)
       → Client
总延迟: ~2ms (P50) | ~5ms (P99)
✅ 体感：瞬间加载


场景 2: 用户查看某个汉字详情
─────────────────────────────────────────────
Client → Nginx (0.5ms)
       → Core API (0.3ms)
       → L1 进程内缓存命中 (0.01ms)
       → 响应 (含 CDN 图片/视频 URL)
       → Client
总延迟: ~1ms (P50) | ~3ms (P99)
✅ 体感：瞬间加载
   图片/视频由 CDN 独立加载，不阻塞 API


场景 3: 用户输入手语式语句，请求转换
─────────────────────────────────────────────
Client → Nginx (0.5ms)
       → Core API (0.3ms)
       → Redis 缓存查找 SHA256(input) (0.5ms)
       → [命中] 直接返回缓存结果
         总延迟: ~2ms
       → [未命中] 短文本同步推理
         → vLLM 推理 (200-400ms)
         → 写入缓存 (异步, 0ms 阻塞)
         → 返回结果
         总延迟: ~300ms (P50) | ~600ms (P99)
✅ 体感：缓存命中秒回，未命中 < 0.5s


场景 4: 用户请求生成汉字动画视频
─────────────────────────────────────────────
Client → Nginx (0.5ms)
       → Core API (0.3ms)
       → 检查预生成缓存 (0.5ms)
       → [命中] 返回 CDN URL，总延迟 ~2ms
       → [未命中] 发布 NATS 任务 (2ms)
         → 返回 task_id (总延迟 ~5ms)
         → Worker 异步生成 (5-15s)
         → WebSocket 推送完成通知
✅ 体感：预生成秒回，现场生成有进度条
```

---

> **性能狂人宣言**：
> 这套架构的每一个决策，都在回答同一个问题——**怎样让聋哑人用户感受到"快"**。
> 他们的世界已经因为听力障碍而充满不便，软件层面绝不能再让他们等待。
> **快，就是最好的无障碍设计。**
