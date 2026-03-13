# 演化版架构设计 — Evolved Architecture

# "字见" AI驱动聋哑人识字辅助系统

> **设计者**: 整合者（Synthesizer）
> **设计哲学**: **快而不糙，稳而不慢，安全且开放。**
> **输入**: ARCH_DESIGN_v1（性能派）+ ARCH_DESIGN_v2（安全派）+ ARCH_DESIGN_v3（开发效率派）+ 辩论暴露问题
> **日期**: 2026-03-13

---

## 1. 设计理念

> **"先活下来，再活得好，最后活得久。"**

本架构融合三方精华，回应辩论暴露的核心盲区，遵循以下优先级：

```
优先级排序：
1. 安全底线不可妥协（来自方案B）—— 面向聋哑群体含儿童，安全是生死线
2. 快速交付验证市场（来自方案C）—— 先上线拿到真实反馈，再投入重资源
3. 渐进式性能优化（来自方案A）—— 验证产品后，按需引入高性能组件
4. 架构可退出可演进（变异创新）—— 不被任何单一技术/厂商锁定

核心信条：
├── "能用 4 周上线的方案，不花 12 周追求极致"
├── "安全审核永不降级，宁可停机也不放过一条有害内容"
├── "每个依赖都有替代品，每个服务都能被替换"
└── "技术债务不是不还，而是有计划地还"
```

---

## 2. 演化路径

### 2.1 来源追溯（杂交决策）

| 设计决策 | 来源方案 | 采用理由 |
|---------|---------|---------|
| Next.js 15 App Router 全栈架构 | C | 小团队最高效选择，前后端一体化消除协调成本 |
| Supabase (Auth + DB + Storage) | C | BaaS 省去 80% 基础设施工作，4 周 MVP 上线 |
| 覆盖索引 + 部分索引 + 游标分页 | A | 数据库性能黄金法则，PostgreSQL 原生支持 |
| 三级缓存架构 (进程内 → Redis → DB) | A | 热数据内存驻留，冷数据落盘，缓存命中率 > 95% |
| 预计算策略（3500常用字预生成） | A | 核心性能杀手锏，用户请求时零计算零等待 |
| RBAC 角色权限模型 | B | 儿童/成人/监护人/教师分级管控，合规必需 |
| 三级内容审核流水线 | B | AI预审 → 增强AI → 人工复查，儿童内容不可跳过 |
| 四层纵深防御 | B | 输入验证 → 权限控制 → 数据加密 → 审计日志 |
| 容错降级矩阵 | B | AI 熔断时返回预缓存内容，内容审核绝不降级 |
| 异常分类体系 | B | 结构化错误处理，安全异常立即告警 |
| 开源库复用 (hanzi-writer/cnchar) | C | 省去数周汉字数据开发，开箱即用 |
| Prisma ORM + Zod 校验 | C | 类型安全全栈，天然防注入，开发体验好 |
| Vercel 部署 + CI/CD | C | 零配置部署，Push 即上线，免费 SSL |
| 异步任务 + WebSocket 推送 | A | 生图/生视频走队列，不阻塞主线程 |
| Redis 数据结构设计 | A | 短 key + 合理 TTL + 缓存预热策略 |
| Prompt 模板化 + 安全防护 | B | 用户不直接写 Prompt，防注入攻击 |
| 审计日志链式校验 | B | Append-Only + 哈希链，不可篡改 |
| MVP 分阶段开发路径 | C | v0.1→v0.5→v1.0→v1.5→v2.0 渐进交付 |

### 2.2 变异创新（针对辩论暴露的共性盲区）

| 新策略 | 解决的问题 | 引入理由 |
|--------|-----------|---------|
| **失败标准与终止机制** | 三个方案均未定义"何时该放弃" | 没有失败标准的项目会无限消耗资源 |
| **监管合规框架** | 合规被严重低估 | 面向聋哑群体含儿童，必须满足中国特定法规 |
| **架构退出机制（反锁定层）** | 第三方依赖无退路 | Supabase/Vercel 任何一个倒闭都不能让系统死 |
| **技术债务预算制** | 技术债务未显性化 | 像管钱一样管技术债务，有借有还 |
| **数据迁移兼容性方案** | 数据迁移未考虑 | Schema 版本化 + 迁移脚本 + 兼容性契约 |
| **无障碍优先设计** | 无障碍仅停留在口头 | 聋哑人用户需要视觉优先的交互范式 |

---

## 3. 系统架构图

```
┌─────────────────────────────────────────────────────────────────────────┐
│                        用户层 (Browser / PWA)                             │
│  ┌──────────┐  ┌──────────┐  ┌──────────┐  ┌───────────┐               │
│  │ 汉字学习  │  │ 语言转换  │  │ 识字库   │  │ 设置/管理  │               │
│  └──────────┘  └──────────┘  └──────────┘  └───────────┘               │
│  ┌─────────── React + shadcn/ui + Tailwind CSS ─────────────────────┐  │
│  │  无障碍优先 │ 视觉反馈 │ 大字体支持 │ 高对比模式 │ 手势友好   │  │
│  └──────────────────────────────────────────────────────────────────┘  │
└──────────────────────────────┬──────────────────────────────────────────┘
                               │ HTTPS Only
                    ┌──────────▼──────────┐
                    │  安全边界 0: CDN+WAF │
                    │  Vercel Edge / CF   │
                    │  DDoS 防护 + Bot检测 │
                    └──────────┬──────────┘
                               │
┌──────────────────────────────▼──────────────────────────────────────────┐
│                 安全边界 1: API 网关 (Next.js Middleware)                  │
│  ┌──────────┐ ┌──────────┐ ┌──────────┐ ┌──────────┐ ┌──────────────┐ │
│  │Rate Limit│ │JWT Verify│ │Input     │ │CSRF Check│ │Request Logger│ │
│  │(Upstash) │ │(Auth.js) │ │Sanitize  │ │          │ │(Pino)        │ │
│  └──────────┘ └──────────┘ └──────────┘ └──────────┘ └──────────────┘ │
└──────────────────────────────┬──────────────────────────────────────────┘
                               │
┌──────────────────────────────▼──────────────────────────────────────────┐
│                     安全边界 2: 应用服务层                                 │
│                     Next.js 15 App Router                                │
│                                                                          │
│  ┌───────────┐  ┌───────────┐  ┌───────────┐  ┌───────────┐            │
│  │ 认证服务   │  │ 汉字可视化│  │ 语言转换   │  │ 识字库     │            │
│  │           │  │ 服务      │  │ 服务       │  │ 服务       │            │
│  │ [限流]    │  │ [熔断]    │  │ [熔断]     │  │ [重试]     │            │
│  │ [锁定]    │  │ [降级]    │  │ [降级]     │  │ [缓存]     │            │
│  └─────┬─────┘  └─────┬─────┘  └─────┬─────┘  └─────┬─────┘            │
│        │              │              │              │                   │
│  ┌─────┴──────────────┴──────┐       │              │                   │
│  │     内容审核服务 (必经)     │◄──────┘              │                   │
│  │  三级审核 │ 绝不降级       │                      │                   │
│  └──────────┬────────────────┘                      │                   │
│             │                                        │                   │
│  ┌──────────▼────────────────────────────────────────▼──────────────┐   │
│  │              AI 调度器 (带熔断 + 主备切换)                         │   │
│  │  ┌─────────┐  ┌──────────┐  ┌─────────┐  ┌──────────────────┐  │   │
│  │  │通义千问  │  │ 通义万相  │  │ 可灵AI  │  │ 降级: 预缓存静态 │  │   │
│  │  │(LLM)    │  │ (生图)   │  │ (生视频) │  │  库 (白名单)     │  │   │
│  │  └─────────┘  └──────────┘  └─────────┘  └──────────────────┘  │   │
│  │       备选: DeepSeek    备选: 智谱CogView   备选: 通义万相视频    │   │
│  └──────────────────────────────────────────────────────────────────┘   │
│                                                                          │
│  ┌─────────── 缓存层 ──────────────────────────────────────────────┐   │
│  │  L1: 进程内 LRU (lru-cache)  │ L2: Redis (Upstash Serverless)  │   │
│  │  汉字元数据, ~4MB            │ 会话/进度/任务状态/NLP翻译缓存   │   │
│  │  命中延迟 < 0.1ms            │ 命中延迟 < 2ms                   │   │
│  └──────────────────────────────────────────────────────────────────┘   │
│                                                                          │
│  ┌─────────── 异步任务层 ──────────────────────────────────────────┐   │
│  │  BullMQ (基于 Redis)                                            │   │
│  │  ┌──────────┐  ┌──────────┐  ┌──────────┐  ┌───────────────┐  │   │
│  │  │ img.gen   │  │ video.gen│  │ nlp.batch│  │ content.review│  │   │
│  │  │ (生图)   │  │ (生视频) │  │ (批量NLP)│  │ (内容审核)    │  │   │
│  │  └──────────┘  └──────────┘  └──────────┘  └───────────────┘  │   │
│  │  重试3次 → 死信队列 │ 超时控制 │ 幂等性 │ 进度推送(WebSocket)   │   │
│  └──────────────────────────────────────────────────────────────────┘   │
└──────────────────────────────┬──────────────────────────────────────────┘
                               │
┌──────────────────────────────▼──────────────────────────────────────────┐
│                     安全边界 3: 数据访问层 (反锁定层)                      │
│  ┌──────────────────────────────────────────────────────────────────┐   │
│  │  Prisma ORM (参数化查询) + DAL 抽象接口                          │   │
│  │  ├── db.adapter.ts     → 数据库操作抽象                          │   │
│  │  ├── storage.adapter.ts → 对象存储抽象                           │   │
│  │  ├── cache.adapter.ts   → 缓存操作抽象                          │   │
│  │  ├── auth.adapter.ts    → 认证服务抽象                          │   │
│  │  └── ai.adapter.ts      → AI 服务抽象                           │   │
│  │  目的: 任何第三方服务均可在不改业务代码的前提下替换                │   │
│  └──────────────────────────────────────────────────────────────────┘   │
└──────────────────────────────┬──────────────────────────────────────────┘
                               │
┌──────────────────────────────▼──────────────────────────────────────────┐
│                     安全边界 4: 数据存储层                                 │
│                                                                          │
│  ┌──────────────┐  ┌──────────────┐  ┌──────────────────────────────┐  │
│  │ PostgreSQL   │  │ Redis        │  │ 对象存储                      │  │
│  │ (Supabase)   │  │ (Upstash)    │  │ (Supabase Storage)           │  │
│  │              │  │              │  │                              │  │
│  │ ·RLS 行级安全│  │ ·TLS 传输   │  │ ·签名URL                     │  │
│  │ ·读写分离   │  │ ·ACL 控制   │  │ ·SSE 加密                    │  │
│  │ ·自动备份   │  │ ·TTL 管控   │  │ ·防盗链                      │  │
│  └──────────────┘  └──────────────┘  └──────────────────────────────┘  │
│                                                                          │
│  ┌──────────────────────────────────────────────────────────────────┐  │
│  │ 审计日志 (独立存储, Append-Only)                                  │  │
│  │ ·每条日志附带前一条哈希 → 链式校验 → 防篡改                       │  │
│  │ ·保留365天 → 归档 → 合规审计                                     │  │
│  └──────────────────────────────────────────────────────────────────┘  │
└──────────────────────────────────────────────────────────────────────────┘
```

---

## 4. 核心设计

### 4.1 开发效率设计（基因来自方案C，MVP 优先）

#### 技术栈一体化

```
全栈统一: TypeScript
├── 前端: Next.js 15 App Router + React 19
├── 后端: Next.js API Routes + tRPC (可选)
├── ORM:  Prisma 6
├── 校验: Zod (前后端共用 Schema)
├── UI:   shadcn/ui + Tailwind CSS
└── 部署: Vercel (零配置)

开发效率增益:
├── 消灭前后端联调成本 (同一仓库、同一语言)
├── 类型从数据库 Schema 到前端组件全链路安全
├── Push 到 GitHub 即部署，PR 自动 Preview
└── 预计 2 人团队 4 周可上线 MVP-1
```

#### 开源库复用清单

| 资源 | 用途 | 节省工时 |
|------|------|---------|
| `hanzi-writer` | 9000+ 汉字笔画顺序动画 | 2 周 |
| `cnchar` | 汉字拆解 (拼音/笔画/偏旁/五笔) | 1 周 |
| `pinyin-pro` | 拼音标注与声调处理 | 3 天 |
| Supabase Auth | 注册/登录/OAuth/JWT 全套 | 1 周 |
| Supabase RLS | 行级数据隔离，零代码权限 | 3 天 |
| shadcn/ui | 30+ 无障碍 UI 组件 | 1 周 |
| Vercel AI SDK | 流式 AI 响应的 React Hooks | 2 天 |

### 4.2 安全设计（基因来自方案B，底线不可妥协）

#### 四层纵深防御

```
用户输入
  │
  ▼
┌─── 第一层: 输入验证 ───────────────────────────────────────┐
│ 前端校验(即时反馈) → 网关校验(恶意拦截) → 服务校验(业务规则) │
│ → 数据库约束(最后兜底)                                      │
└─────────────────────────────────────────────────────────────┘
  │
  ▼
┌─── 第二层: 权限控制 (RBAC) ────────────────────────────────┐
│ 角色: 儿童 │ 成人 │ 监护人 │ 教师 │ 管理员                  │
│ 儿童特殊限制: 每日生成上限20次, 夜间禁用, 禁止分享          │
│ 监护人绑定: 儿童账户必须绑定监护人                           │
└─────────────────────────────────────────────────────────────┘
  │
  ▼
┌─── 第三层: 数据加密 ───────────────────────────────────────┐
│ 传输: TLS 1.3 全链路                                       │
│ 存储: Supabase 透明加密 + 字段级加密(手机号/身份证)         │
│ 密码: Argon2id 单向哈希                                     │
│ 密钥: 云 KMS 管理, 90 天轮转                               │
└─────────────────────────────────────────────────────────────┘
  │
  ▼
┌─── 第四层: 审计日志 ───────────────────────────────────────┐
│ 认证/授权/数据访问/内容生成/审核/系统事件 → 全记录           │
│ Append-Only + 哈希链 + 独立存储                             │
│ 儿童相关操作: 保留 365 天                                   │
└─────────────────────────────────────────────────────────────┘
```

#### 三级内容审核（安全生命线）

```
用户请求生成汉字可视化
  │
  ▼
┌─── 第一级: AI 预审核 (实时, <1s) ──────────────────────────┐
│ · 阿里云内容安全 API                                        │
│ · 检测: 涉黄/暴力/政治敏感/违禁品                           │
│ · PASS (>95%) → 通过 │ REVIEW → 进入第二级 │ BLOCK → 拦截  │
│ · 儿童用户: PASS 阈值提高到 >98%                            │
└────────┬───────────────────────────────────────────────────┘
         │
         ▼
┌─── 第二级: 增强 AI 审核 (准实时, <5s) ─────────────────────┐
│ · 二次模型交叉验证                                          │
│ · 汉字教育场景专属规则 (是否为有效学习内容)                  │
│ · PASS → 通过 │ ESCALATE → 进入人工队列                     │
└────────┬───────────────────────────────────────────────────┘
         │
         ▼
┌─── 第三级: 人工审核 (异步, <24h) ──────────────────────────┐
│ · 两人独立审核一致方可通过                                   │
│ · 争议内容升级至审核主管                                     │
│ · 完整留痕                                                  │
└─────────────────────────────────────────────────────────────┘

★ 关键决策: 内容审核服务【绝不降级】。
  宁可暂停生成功能，也不允许未审核内容展示给用户。
```

#### RBAC 权限矩阵

| 功能 | 儿童用户 | 成人用户 | 监护人 | 教师 | 管理员 |
|------|---------|---------|--------|------|--------|
| 汉字可视化（查看） | ✅ | ✅ | ✅ | ✅ | ✅ |
| 汉字可视化（生成） | ✅(≤20/天) | ✅ | ✅ | ✅ | ✅ |
| 语言转换 | ✅ | ✅ | ✅ | ✅ | ✅ |
| 个人识字库 | ✅ | ✅ | ✅ | ✅ | ✅ |
| 修改个人信息 | ❌ | ✅ | ✅ | ✅ | ✅ |
| 查看学习报告 | ❌ | ✅(自己) | ✅(被监护人) | ✅(班级) | ✅(全部) |
| 删除账号 | ❌ | ✅ | ✅(含被监护人) | ❌ | ✅ |
| 内容审核管理 | ❌ | ❌ | ❌ | ❌ | ✅ |

#### 儿童专属保护

```
注册环节:
├── 必须提供监护人手机号
├── 监护人完成身份验证 + 签署电子知情同意书
└── 系统记录同意时间戳和同意证明

使用环节:
├── 内容审核阈值更严格 (98% vs 95%)
├── 每日使用时长限制 (默认 60 分钟，监护人可配置)
├── 夜间使用限制 (21:00-07:00 默认禁止)
├── 每日生成次数限制 (20 次)
├── 禁止分享/社交功能
└── 禁止修改个人信息

数据环节:
├── 不收集非必要个人信息
├── 不进行用户画像/行为分析
├── 监护人可随时查看/删除儿童数据
└── 儿童数据不用于模型训练
```

### 4.3 性能设计（基因来自方案A，渐进引入）

#### 多级缓存架构

```
请求
 │
 ▼
┌──────────────────┐    命中率 > 60%
│ L1: 进程内 LRU    │◄── 汉字元数据 (~8000字, ~4MB)
│ (lru-cache, 64MB) │    延迟: < 0.1ms
└────────┬─────────┘
         │ Miss
         ▼
┌──────────────────┐    命中率 > 95% (L1+L2 合计)
│ L2: Upstash Redis │◄── 会话/进度/任务状态/NLP翻译缓存
│ (Serverless)      │    延迟: < 2ms
└────────┬─────────┘
         │ Miss
         ▼
┌──────────────────┐    命中率 > 99.5%
│ L3: PostgreSQL    │◄── 冷数据、历史记录
│ (Supabase)        │    延迟: < 10ms
└──────────────────┘

CDN 层 (独立):
  预生成的图片/视频 → Supabase Storage + Vercel Edge
  命中率目标 > 95%
```

#### 缓存策略

| 数据类型 | 缓存层级 | 更新策略 | TTL |
|---------|---------|---------|-----|
| 汉字元数据 | L1 + L2 | Write-Through | L1: 1h, L2: 24h + 启动预热 |
| 用户会话 | L2 | Write-Through | 30min + 主动删除 |
| 学习进度摘要 | L2 | Write-Behind (异步) | 1h + 事件驱动刷新 |
| 待复习队列 | L2 | Write-Behind | 1h + 学习完成时刷新 |
| 生成图片 | CDN + Storage | Write-Once | 30d (不可变资源) |
| NLP 翻译结果 | L2 | Write-Through | 1h + LRU 淘汰 |

#### 预计算策略（核心性能优势）

```
预计算 = 把运行时计算挪到构建时/低峰时

1. 常用 3500 字可视化资源预生成
   - 离线批量调用 AI API 生成图片 → 存 Supabase Storage
   - 离线批量生成笔画动画视频 → 存 Supabase Storage
   - 用户请求时直接返回 Storage URL，零计算

2. 间隔重复算法预调度
   - 每日凌晨 Cron (Vercel Cron Jobs):
     扫描 next_review < tomorrow 的记录
     → 批量写入 Redis Sorted Set
   - 用户打开 App 时直接读 Redis，不查数据库

3. NLP 翻译缓存
   - 相同输入句子 → SHA256 hash 做 key
   - 命中缓存直接返回，不调 LLM
   - 常见句式（教材例句）预翻译并缓存
```

#### 数据库索引优化（来自方案A）

```sql
-- 黄金法则:
-- 1. 覆盖索引消除回表 —— INCLUDE 所有需要的列
-- 2. 部分索引减少体积 —— WHERE 过滤掉不需要的行
-- 3. 复合索引遵循最左前缀 —— 高选择性列在前
-- 4. 游标分页替代 offset —— 大偏移量性能灾难

-- 获取待复习汉字: 核心学习路径
CREATE INDEX idx_uv_review
    ON word_book_items (book_id, mastery_level, next_review_at)
    WHERE mastery_level < 5;  -- 部分索引，排除已掌握

-- 学习记录按用户+时间查询
CREATE INDEX idx_lr_user_ts
    ON learning_records (user_id, created_at DESC)
    INCLUDE (character, action_type);  -- 覆盖索引
```

### 4.4 创新设计（变异产生，解决共性盲区）

#### 4.4.1 失败标准与终止机制（★ 核心变异）

**三个方案均未定义"什么情况下应该放弃"，这是最大的共性盲区。**

```
┌────────────────────────────────────────────────────────────────┐
│                   项目健康度仪表盘                                │
├────────────────────────────────────────────────────────────────┤
│                                                                │
│  红线指标（任一触发 → 启动"退出评估"）:                          │
│  ├── DAU < 50 持续 60 天（上线 3 个月后计算）                    │
│  ├── 月 AI API 成本 > ¥10,000 但 DAU < 200                    │
│  ├── 核心功能（生图+语言转换）满意度 < 30% 持续 30 天            │
│  ├── 安全事故（数据泄露/不当内容展示给儿童）发生 ≥ 1 次          │
│  └── 技术债务偿还进度落后计划 > 3 个月                          │
│                                                                │
│  黄线指标（任一触发 → 启动"优化评估"）:                          │
│  ├── 周留存率 < 30%                                            │
│  ├── NLP 转换准确率 < 60%（用户评分）                           │
│  ├── API P99 延迟 > 3s（非生成类接口）                          │
│  ├── AI API 服务中断 > 4 小时/月                                │
│  └── Bug 积压 > 20 个超过 2 周未修复                            │
│                                                                │
│  绿线指标（健康运行）:                                           │
│  ├── DAU > 200（3 个月后）                                      │
│  ├── 周留存率 > 50%                                            │
│  ├── NLP 转换准确率 > 80%                                      │
│  └── 零安全事故                                                 │
│                                                                │
└────────────────────────────────────────────────────────────────┘

退出决策流程:
红线触发 → 团队评估（7天内）→ 三选一:
  ├── 1. Pivot（转型）: 改变产品方向，复用技术资产
  ├── 2. Pause（暂停）: 冻结开发，维持最低运营
  └── 3. Terminate（终止）: 数据导出 → 用户通知 → 有序关闭
```

#### 4.4.2 监管合规框架（★ 核心变异）

**面向聋哑群体含儿童的 AI 教育产品，必须满足以下中国法规：**

```
┌────────────────────────────────────────────────────────────────┐
│                     合规清单                                     │
├────────────────────────────────────────────────────────────────┤
│                                                                │
│  1. 《生成式人工智能服务管理暂行办法》(2023.8.15 生效)           │
│     ├── 要求: AI 生成内容需标识为 AI 生成                       │
│     ├── 要求: 不得生成违法内容                                  │
│     ├── 实现: 所有 AI 生成图片/视频添加 AI 标识水印              │
│     └── 实现: 三级内容审核流水线                                │
│                                                                │
│  2. 《儿童个人信息网络保护规定》(2019.10.1 生效)                │
│     ├── 要求: 14 岁以下需监护人同意                             │
│     ├── 要求: 最小化数据收集                                    │
│     ├── 实现: 监护人绑定 + 知情同意书                           │
│     └── 实现: 仅收集必要信息 (不采集位置/通讯录)                │
│                                                                │
│  3. 《个人信息保护法》(PIPL, 2021.11.1 生效)                   │
│     ├── 要求: 明确数据处理目的、方式和范围                      │
│     ├── 要求: 用户可查看、更正、删除个人信息                    │
│     ├── 实现: 隐私政策 + 数据导出/删除功能                      │
│     └── 实现: 字段级加密 + 数据最小化                           │
│                                                                │
│  4. 《网络安全法》+《数据安全法》                               │
│     ├── 要求: 数据存储在中国境内                                │
│     ├── 要求: 网络安全等级保护                                  │
│     ├── 实现: Supabase 部署选择亚太区域 (新加坡/日本)           │
│     │        或迁移到国内云 (阿里云/腾讯云)                     │
│     └── 注意: 若用户数据量大，需考虑等保二级认证                │
│                                                                │
│  5. 《无障碍环境建设法》(2023.9.1 生效)                        │
│     ├── 要求: 网站和移动互联网应用应逐步符合无障碍标准          │
│     ├── 实现: WCAG 2.1 AA 标准                                 │
│     └── 实现: 视觉优先的交互设计 (聋哑人不依赖声音提示)         │
│                                                                │
│  合规检查节点:                                                  │
│  ├── MVP 上线前: 隐私政策 + AI 标识 + 基本内容审核              │
│  ├── v1.5: 儿童保护机制 + 监护人同意流程                       │
│  ├── v2.0: 完整合规审计 + 考虑等保认证                          │
│  └── 持续: 关注法规更新，每季度合规复查                         │
│                                                                │
└────────────────────────────────────────────────────────────────┘
```

#### 4.4.3 架构退出机制 — 反锁定层（★ 核心变异）

**方案C高度依赖 Supabase/Vercel，一旦服务商出问题就是灾难。引入"反锁定层"解决。**

```typescript
// ========== 反锁定层设计原则 ==========
// 每个第三方服务都通过抽象适配器访问
// 更换服务商时只需实现新的适配器，业务代码零改动

// --- 数据库适配器 ---
interface DatabaseAdapter {
  query<T>(sql: string, params: unknown[]): Promise<T[]>;
  transaction(fn: (tx: TransactionClient) => Promise<void>): Promise<void>;
  // ... 基本 CRUD 操作
}
// 当前实现: SupabasePrismaAdapter
// 退出方案: 直接部署 PostgreSQL + Prisma（Prisma 本身不锁定云服务）

// --- 认证适配器 ---
interface AuthAdapter {
  signUp(credentials: Credentials): Promise<AuthResult>;
  signIn(credentials: Credentials): Promise<AuthResult>;
  verifyToken(token: string): Promise<User>;
  signOut(token: string): Promise<void>;
}
// 当前实现: SupabaseAuthAdapter
// 退出方案: 切换到 Auth.js (NextAuth) + 自建 PostgreSQL

// --- 对象存储适配器 ---
interface StorageAdapter {
  upload(path: string, file: Buffer, options?: UploadOptions): Promise<string>;
  getSignedUrl(path: string, expiresIn: number): Promise<string>;
  delete(path: string): Promise<void>;
}
// 当前实现: SupabaseStorageAdapter
// 退出方案: 切换到阿里云 OSS / AWS S3 / MinIO

// --- AI 服务适配器 ---
interface AIAdapter {
  generateImage(prompt: string, options?: ImageOptions): Promise<ImageResult>;
  generateVideo(prompt: string, options?: VideoOptions): Promise<VideoResult>;
  chat(messages: Message[], options?: ChatOptions): Promise<ChatResult>;
}
// 当前实现: DashScopeAdapter (通义系列)
// 退出方案: 切换到 DeepSeek / 智谱 / OpenAI
```

**退出路径规划：**

| 当前依赖 | 退出触发条件 | 退出方案 | 迁移工时 | 数据迁移方式 |
|---------|-------------|---------|---------|------------|
| Supabase (DB) | 服务中断>24h/价格涨>50% | 自建 PG + Prisma | 2-3天 | pg_dump → pg_restore |
| Supabase Auth | 同上 | Auth.js v5 + 自建 | 3-5天 | 用户表导出 + 密码哈希兼容 |
| Supabase Storage | 同上 | 阿里云 OSS / S3 | 1-2天 | 文件批量迁移脚本 |
| Upstash Redis | 同上 | 自建 Redis / 阿里云 Redis | 0.5天 | 缓存冷启动即可 |
| Vercel | 同上 | Docker + 阿里云 ECS | 2-3天 | Next.js standalone build |
| 通义系列 AI API | 同上/质量下降 | DeepSeek / 智谱 | 1天 | 更换 adapter 实现 |

#### 4.4.4 技术债务预算制（★ 核心变异）

**技术债务像信用卡，借了就必须有还款计划。**

```
┌────────────────────────────────────────────────────────────────┐
│                  技术债务管理制度                                 │
├────────────────────────────────────────────────────────────────┤
│                                                                │
│  债务分类:                                                      │
│  ├── 🔴 高危债务: 影响安全/稳定，必须在下个版本偿还              │
│  ├── 🟡 中危债务: 影响可维护性，3 个月内偿还                    │
│  └── 🟢 低危债务: 影响开发体验，6 个月内偿还                    │
│                                                                │
│  债务预算规则:                                                  │
│  ├── 每个版本最多允许新增 3 条中/高危债务                       │
│  ├── 每个版本必须偿还至少 2 条已有债务                          │
│  └── 高危债务存量 > 5 条时，暂停新功能开发，专项还债            │
│                                                                │
│  初始债务清单 (MVP 阶段有意承担):                               │
│                                                                │
│  # │ 债务项              │ 危险度 │ 偿还时间 │ 偿还方案          │
│  ──┼──────────────────────┼───────┼─────────┼─────────────────  │
│  1 │ 无单元测试           │ 🟡     │ v1.5    │ Vitest + 核心模块 │
│  2 │ 无 E2E 测试          │ 🟡     │ v2.0    │ Playwright        │
│  3 │ AI API 降级策略简陋  │ 🔴     │ v1.5    │ 完整熔断+备选API  │
│  4 │ Prompt 未版本化管理  │ 🟡     │ v1.5    │ Prompt 版本管理   │
│  5 │ 日志体系简陋         │ 🟡     │ v1.5    │ Sentry + Pino     │
│  6 │ 限流策略粗粒度       │ 🔴     │ v1.5    │ 用户/IP级细粒度   │
│  7 │ 移动端适配不充分     │ 🟢     │ v1.5    │ 响应式优化+PWA    │
│  8 │ 无国际化             │ 🟢     │ v2.0+   │ next-intl 按需    │
│  9 │ 数据库无手动备份验证 │ 🔴     │ v1.0前  │ 备份恢复演练      │
│ 10 │ 无 A/B 测试能力      │ 🟢     │ v2.0    │ Feature Flags     │
│                                                                │
└────────────────────────────────────────────────────────────────┘
```

#### 4.4.5 数据迁移兼容性方案（★ 核心变异）

```
┌────────────────────────────────────────────────────────────────┐
│                  数据迁移兼容性设计                               │
├────────────────────────────────────────────────────────────────┤
│                                                                │
│  1. Schema 版本化 (Prisma Migrate)                              │
│     ├── 每次 Schema 变更生成带时间戳的迁移文件                  │
│     ├── 迁移支持 up/down 双向                                  │
│     ├── 生产环境迁移前必须在 staging 验证                       │
│     └── 命名规范: YYYYMMDD_HHMMSS_描述                         │
│                                                                │
│  2. API 版本化                                                  │
│     ├── URL 前缀版本: /api/v1/...                              │
│     ├── 新版本上线时旧版本至少保留 90 天                        │
│     ├── 废弃 API 返回 Deprecation 头                           │
│     └── 客户端强制更新机制 (最低版本校验)                       │
│                                                                │
│  3. 数据导出标准                                                │
│     ├── 用户可导出: 个人信息 + 识字库 + 学习记录 (JSON/CSV)    │
│     ├── 系统可导出: 全库 pg_dump + Storage 文件批量导出         │
│     └── 合规要求: 用户数据可携带权 (PIPL)                      │
│                                                                │
│  4. 数据格式契约                                                │
│     ├── 汉字数据: Unicode CJK Unified Ideographs 标准          │
│     ├── 时间格式: ISO 8601 UTC                                 │
│     ├── ID 格式: UUID v7 (时间有序)                            │
│     └── 加密数据: 导出时解密为明文 (授权操作)                   │
│                                                                │
└────────────────────────────────────────────────────────────────┘
```

#### 4.4.6 无障碍优先设计（★ 核心变异）

```
┌────────────────────────────────────────────────────────────────┐
│              无障碍设计规范 (聋哑人用户优先)                       │
├────────────────────────────────────────────────────────────────┤
│                                                                │
│  视觉优先原则:                                                  │
│  ├── 所有提示/通知/错误均为视觉呈现 (不依赖声音)               │
│  ├── 操作反馈使用动画/颜色变化/图标 (不使用音效)               │
│  ├── 加载状态使用进度条/骨架屏 (不使用 spinner+声音)           │
│  └── 成功/失败使用颜色+图标双重提示                            │
│                                                                │
│  界面适配:                                                      │
│  ├── 支持大字体模式 (≥18px 基准)                               │
│  ├── 高对比度模式 (WCAG AAA 对比度)                            │
│  ├── 手势操作友好 (滑动/长按/缩放)                             │
│  ├── 简洁布局 (减少认知负担)                                   │
│  └── 汉字卡片核心信息一屏可见                                  │
│                                                                │
│  技术实现:                                                      │
│  ├── aria-* 属性完整标注                                       │
│  ├── 语义化 HTML (header/nav/main/section)                     │
│  ├── 键盘导航完整支持                                          │
│  ├── 焦点管理 (可见的 focus ring)                              │
│  └── 颜色不作为唯一信息传达方式                                │
│                                                                │
│  WCAG 2.1 AA 合规检查 (每次发版前):                            │
│  ├── [ ] 文本对比度 ≥ 4.5:1                                   │
│  ├── [ ] 所有交互元素可键盘访问                                │
│  ├── [ ] 图片有 alt 文本                                       │
│  ├── [ ] 表单有关联 label                                      │
│  ├── [ ] 错误提示明确且可操作                                  │
│  └── [ ] 不使用仅依赖声音的反馈                                │
│                                                                │
└────────────────────────────────────────────────────────────────┘
```

---

## 5. 技术选型

### 5.1 核心技术栈

| 组件 | 选型 | 来源 | 理由 |
|------|------|------|------|
| **全栈框架** | Next.js 15 (App Router) | C | 前后端一体化，2人团队最高效 |
| **语言** | TypeScript | C | 全栈类型安全，编译期捕获错误 |
| **UI 组件库** | shadcn/ui + Tailwind CSS | B+C | 无外部运行时依赖(安全) + 美观开箱即用(效率) |
| **状态管理** | Zustand | C | 极简 API，零样板代码 |
| **表单校验** | React Hook Form + Zod | B+C | 类型安全 + 前后端共用 Schema |
| **ORM** | Prisma 6 | B+C | 参数化查询防注入 + 类型安全 + 自动迁移 |
| **认证** | Supabase Auth (反锁定层封装) | B+C | 成熟方案 + RLS 数据隔离 + 可替换为Auth.js |
| **数据库** | PostgreSQL 16 (Supabase) | A+B+C | 三方案共识，RLS/覆盖索引/分区表支持 |
| **缓存** | Upstash Redis (Serverless) | A+C | 按请求计费零运维 + 支持缓存策略 |
| **进程内缓存** | lru-cache | A | 汉字元数据热点L1缓存，延迟 < 0.1ms |
| **对象存储** | Supabase Storage (反锁定层) | C | 同平台方便 + 自带CDN + 可切换到OSS/S3 |
| **异步队列** | BullMQ (基于 Redis) | A(变体) | 比 NATS 轻量，共用 Redis，支持延迟/重试/死信 |
| **AI 生图** | 通义万相 (Wanx) | C | 中文理解好，¥0.04/张，备选: 智谱CogView |
| **AI 生视频** | 可灵 AI (Kling) | C | 国产最强视频生成，备选: 通义万相视频 |
| **AI LLM** | 通义千问 (Qwen-Max) | C | 中文能力顶级，¥0.02/千token，备选: DeepSeek |
| **内容审核** | 阿里云内容安全 | B | 实时审核，支持图文视频，儿童保护策略 |
| **日志** | Pino + Sentry | B | 结构化日志 + 实时错误追踪 |
| **部署** | Vercel (反锁定层) | C | 零配置部署 + Edge网络 + 可切换到Docker+ECS |
| **汉字动画** | hanzi-writer | C | 9000+ 汉字笔画数据，开源免费 |
| **汉字数据** | cnchar + pinyin-pro | C | 拼音/笔画/偏旁/结构，开源免费 |

### 5.2 选型不可妥协项（安全底线）

1. **ORM 不可换成裸 SQL** —— 参数化查询是防注入的第一道防线
2. **认证库不可自研** —— 密码学实现极易出错，必须使用成熟方案
3. **AI 输出必须经过内容审核** —— 不可跳过，即使影响响应速度
4. **HTTPS 不可降级** —— 所有传输必须加密
5. **审计日志不可关闭** —— 即使在开发环境也必须保留最低限度日志

---

## 6. 数据库设计

### 6.1 ER 关系图

```
┌──────────────┐     ┌──────────────┐     ┌──────────────────┐
│   profiles   │     │  guardians   │     │  user_sessions   │
│──────────────│     │──────────────│     │──────────────────│
│ id (PK/FK)   │◄──┐ │ id (PK)      │     │ id (PK)          │
│ nickname     │   │ │ guardian_id  │──→──│ user_id (FK)     │
│ phone_enc    │   └─│ child_id    │──→  │ token_hash       │
│ role         │     │ relationship │     │ ip_address       │
│ is_child     │     │ verified     │     │ user_agent       │
│ birth_year   │     │ consent_at   │     │ created_at       │
│ level        │     │ consent_proof│     │ expires_at       │
│ status       │     └──────────────┘     │ revoked_at       │
│ created_at   │                          └──────────────────┘
│ updated_at   │
│ last_login_at│     ┌──────────────────┐
│ login_fail_ct│     │   word_books     │
│ locked_until │     │──────────────────│
└──────┬───────┘     │ id (PK)          │
       │             │ user_id (FK)     │──→ profiles.id
       │       1:N   │ name             │
       ├────────────→│ description      │
       │             │ is_default       │
       │             │ created_at       │
       │             └────────┬─────────┘
       │                      │ 1:N
       │                      ▼
       │             ┌──────────────────┐
       │             │ word_book_items  │
       │             │──────────────────│
       │             │ id (PK)          │
       │             │ book_id (FK)     │
       │             │ character        │
       │             │ mastery_level    │ ← 0-5 掌握程度
       │             │ review_count     │
       │             │ ease_factor      │ ← SM-2 难度因子
       │             │ next_review_at   │ ← 间隔重复预计算
       │             │ created_at       │
       │             └──────────────────┘
       │
       │             ┌──────────────────┐
       │     1:N     │ learning_records │
       ├────────────→│──────────────────│
       │             │ id (PK)          │
       │             │ user_id (FK)     │
       │             │ character        │
       │             │ action_type      │ ← view/practice/master
       │             │ accuracy         │ ← 0-100 正确率
       │             │ dur_ms           │ ← 练习耗时
       │             │ context (JSONB)  │
       │             │ created_at       │
       │             └──────────────────┘
       │
       │             ┌──────────────────────┐
       │     1:N     │  translate_history   │
       ├────────────→│──────────────────────│
       │             │ id (PK)              │
       │             │ user_id (FK)         │
       │             │ input_text           │ ← 手语式原文
       │             │ output_text          │ ← 书面语译文
       │             │ confidence           │ ← 置信度 0-1
       │             │ ai_provider          │
       │             │ is_fallback          │ ← 是否降级方案
       │             │ created_at           │
       │             └──────────────────────┘
       │
       │             ┌──────────────────────┐
       │     1:N     │  visual_contents     │
       └────────────→│──────────────────────│
                     │ id (PK)              │
                     │ user_id (FK, NULL)   │ ← 预生成时为 NULL
                     │ character            │
                     │ content_type         │ ← image/video
                     │ style                │ ← cartoon/ink/3d
                     │ storage_url          │
                     │ prompt_hash          │
                     │ review_status        │ ← pending/approved/rejected
                     │ ai_provider          │
                     │ is_pregenerated      │ ← 是否为预生成
                     │ access_count         │
                     │ created_at           │
                     │ expires_at           │
                     └──────────┬───────────┘
                                │ 1:1
                                ▼
                     ┌──────────────────────┐
                     │  content_reviews     │
                     │──────────────────────│
                     │ id (PK)              │
                     │ content_id (FK)      │
                     │ review_level         │ ← 1/2/3 审核级别
                     │ review_engine        │
                     │ review_result        │ ← pass/review/block
                     │ risk_labels (JSONB)  │
                     │ confidence           │
                     │ reviewer_id          │ ← 人工审核时非空
                     │ created_at           │
                     └──────────────────────┘

                     ┌──────────────────────┐
                     │  audit_logs          │
                     │──────────────────────│
                     │ id (PK)              │ ← 独立存储
                     │ trace_id             │
                     │ event_type           │
                     │ actor_id             │
                     │ actor_role           │
                     │ actor_ip             │
                     │ target_resource      │
                     │ target_id            │
                     │ action               │
                     │ result               │
                     │ metadata (JSONB)     │
                     │ prev_hash            │ ← 前一条哈希 (链式校验)
                     │ created_at           │
                     └──────────────────────┘
```

### 6.2 Row Level Security (RLS)

```sql
-- 用户只能访问自己的数据
ALTER TABLE profiles ENABLE ROW LEVEL SECURITY;
CREATE POLICY "users_own_profile"
  ON profiles FOR ALL USING (auth.uid() = id);

-- 识字库数据隔离
ALTER TABLE word_books ENABLE ROW LEVEL SECURITY;
CREATE POLICY "users_own_wordbooks"
  ON word_books FOR ALL USING (auth.uid() = user_id);

-- 监护人可以访问被监护人的学习记录
ALTER TABLE learning_records ENABLE ROW LEVEL SECURITY;
CREATE POLICY "user_own_records"
  ON learning_records FOR ALL
  USING (user_id = auth.uid());
CREATE POLICY "guardian_access_records"
  ON learning_records FOR SELECT
  USING (
    user_id IN (
      SELECT child_id FROM guardians
      WHERE guardian_id = auth.uid() AND verified = true
    )
  );

-- 预生成可视化内容全局可读 (节省 AI 调用费)
ALTER TABLE visual_contents ENABLE ROW LEVEL SECURITY;
CREATE POLICY "pregenerated_public_read"
  ON visual_contents FOR SELECT
  USING (is_pregenerated = true AND review_status = 'approved');
CREATE POLICY "user_own_generated"
  ON visual_contents FOR ALL
  USING (user_id = auth.uid());

-- 审计日志: 只允许追加
ALTER TABLE audit_logs ENABLE ROW LEVEL SECURITY;
CREATE POLICY "audit_insert_only"
  ON audit_logs FOR INSERT USING (true);
-- 不创建 UPDATE/DELETE 策略 = 禁止修改
```

### 6.3 关键索引

```sql
-- 待复习汉字查询 (核心学习路径, 必须极快)
CREATE INDEX idx_wbi_review
  ON word_book_items (book_id, mastery_level, next_review_at)
  WHERE mastery_level < 5;

-- 学习记录按用户+时间 (高频查询)
CREATE INDEX idx_lr_user_ts
  ON learning_records (user_id, created_at DESC)
  INCLUDE (character, action_type, accuracy);

-- 可视化内容精确查找 (缓存命中)
CREATE UNIQUE INDEX idx_vc_char_style
  ON visual_contents (character, style)
  WHERE is_pregenerated = true AND review_status = 'approved';

-- 审计日志按时间查询
CREATE INDEX idx_audit_created
  ON audit_logs (created_at DESC);
CREATE INDEX idx_audit_actor
  ON audit_logs (actor_id, created_at DESC);
```

---

## 7. 接口定义

### 7.1 认证模块

```typescript
// ========== 验证码发送 ==========
POST /api/v1/auth/sms-code
Request:  { phone: string }
Response: { success: true }
限流: 1次/60s/手机号
安全: 不区分手机号是否已注册

// ========== 登录/注册一体 (手机号 + 验证码) ==========
POST /api/v1/auth/login
Request:  { phone: string; code: string }
Response: {
  accessToken: string;
  refreshToken: string;
  expiresIn: number;
  isNewUser: boolean;
  requiresGuardianVerification?: boolean;
}
安全: 连续5次失败锁定30分钟

// ========== Token 续期 ==========
POST /api/v1/auth/refresh
Header:   Authorization: Bearer {refreshToken}
Response: { accessToken: string; expiresIn: number }

// ========== 监护人绑定验证 ==========
POST /api/v1/auth/verify-guardian
Request:  {
  childUserId: string;
  verificationCode: string;
  consentAgreed: boolean;
}
Response: { guardianshipVerified: boolean }
```

### 7.2 汉字可视化模块

```typescript
// ========== 查询汉字详情 ==========
GET /api/v1/chars/:char
Response: {
  character: string;
  pinyin: string;
  strokes: number;
  strokeOrder: number[];    // hanzi-writer 格式
  radical: string;
  structure: string;
  meanings: string[];
  examples: string[];
  imageUrl?: string;        // 预生成图片 URL
  videoUrl?: string;        // 预生成视频 URL
  mnemonic?: string;        // 记忆口诀
}
性能: L1缓存命中 < 0.1ms | L2命中 < 2ms

// ========== 生成汉字可视化图片 ==========
POST /api/v1/chars/:char/visualize
Request:  {
  type: 'image' | 'video';
  style: 'cartoon' | 'ink' | '3d' | 'pictographic';
}
Response: {
  // 预生成命中:
  url: string;
  cached: true;
  // 或需要生成:
  taskId: string;
  estimatedSeconds: number;
  cached: false;
}
安全: 儿童用户限制 ≤20次/天
性能: 预生成命中 < 5ms | 现场生成 3-8s

// ========== 查询异步任务状态 ==========
GET /api/v1/tasks/:taskId
Response: {
  status: 'pending' | 'processing' | 'reviewing' | 'completed' | 'failed';
  progress: number;          // 0-100
  resultUrl?: string;        // 完成后的签名 URL
  failReason?: string;
}
性能: Redis直读 < 1ms
```

### 7.3 语言转换模块

```typescript
// ========== 手语式文本 → 标准书面语 ==========
POST /api/v1/convert
Request:  {
  text: string;              // 最大500字符
  context?: 'daily' | 'academic' | 'formal';
}
Response: {
  original: string;
  converted: string;
  confidence: number;        // 0-1
  alternatives?: string[];   // 备选结果 (最多3个)
  isFallback: boolean;       // 是否降级方案
  diff: DiffSegment[];       // 差异对比 (前端高亮)
}
性能: 缓存命中 < 2ms | 短文本同步 < 500ms | 长文本走异步

interface DiffSegment {
  type: 'keep' | 'add' | 'remove' | 'modify';
  original?: string;
  translated?: string;
}
```

### 7.4 识字库模块

```typescript
// ========== 获取个人识字库列表 ==========
GET /api/v1/wordbooks
Response: { books: Array<{ id, name, description, itemCount, createdAt }> }

// ========== 获取识字库详情 (含汉字条目) ==========
GET /api/v1/wordbooks/:id?cursor=xxx&limit=20
Response: {
  book: { id, name, description };
  items: Array<{
    id, character, masteryLevel, reviewCount, nextReviewAt
  }>;
  nextCursor: string | null;
}
性能: 游标分页，大偏移量无性能退化

// ========== 添加汉字到识字库 ==========
POST /api/v1/wordbooks/:id/items
Request:  { character: string }
Response: { item: { id, character, masteryLevel: 0, nextReviewAt } }

// ========== 提交学习结果 (更新掌握度) ==========
POST /api/v1/wordbooks/:id/items/:itemId/study
Request:  { result: 'correct' | 'wrong' | 'hint_used' }
Response: {
  masteryLevel: number;      // 更新后的掌握等级
  nextReviewAt: string;      // SM-2 算法计算的下次复习时间
}

// ========== 获取今日待复习汉字 ==========
GET /api/v1/wordbooks/:id/review?limit=10
Response: {
  items: Array<{ id, character, imageUrl, dueAt }>
}
性能: Redis ZRANGEBYSCORE < 1ms

// ========== 获取学习进度摘要 ==========
GET /api/v1/progress
Response: {
  todayLearned: number;
  totalMastered: number;
  totalLearning: number;
  streakDays: number;
  weeklyStats: number[];     // 近7天每日学习数
}
性能: Redis缓存直读 < 1ms
```

### 7.5 WebSocket (实时推送)

```typescript
// WebSocket 连接
WS /api/v1/ws
Authorization: Bearer {token}

// 服务端推送事件:
{ type: 'task_complete', taskId: string, resultUrl: string }
{ type: 'task_failed', taskId: string, reason: string }
{ type: 'review_reminder', characters: string[] }
```

---

## 8. 容错与降级

### 8.1 容错分层

```
L1: 限流保护
├── 全局: 1000 req/s
├── 用户级: 60 req/min (成人), 30 req/min (儿童)
├── IP 级: 100 req/min
└── AI 接口: 10 req/min/user (防高成本滥用)

L2: 熔断降级 (Circuit Breaker)
├── 阈值: 连续5次失败 或 50%错误率(10s窗口) → 熔断
├── 恢复: 熔断30s后半开状态，3个探针请求
└── 降级策略: 见降级矩阵

L3: 超时控制
├── API 网关总超时: 30s
├── 数据库查询: 5s
├── Redis 操作: 1s
├── AI 生图: 30s
├── AI 生视频: 120s (走异步)
└── AI 语言转换: 10s

L4: 重试策略
├── 最大重试: 3 次
├── 退避: 指数退避 (1s, 2s, 4s) + 随机抖动
├── 可重试: 网络超时, 5xx, 连接失败
└── 不可重试: 4xx, 业务逻辑错误, 认证失败
```

### 8.2 降级矩阵

| 服务 | 正常模式 | 降级模式 | 触发条件 | 用户感知 |
|------|---------|---------|---------|---------|
| 汉字生图 | AI 实时生成 | 返回预缓存的标准图片 | AI 服务熔断 | 图片风格变化，功能可用 |
| 汉字生视频 | AI 实时生成 | 返回静态图片+CSS动画替代 | AI 服务熔断/队列满 | 提示"视频生成繁忙" |
| 语言转换 | AI 实时转换 | 基于规则的简单转换引擎 | AI 服务熔断 | 转换质量下降，基本可用 |
| 用户认证 | 在线验证 | JWT 本地验证(不刷新) | 认证服务不可用 | 已登录不受影响 |
| 识字库同步 | 实时同步 | 本地缓存 + 延迟同步 | 数据库不可用 | 进度延迟更新 |
| **内容审核** | AI 审核 | **阻断生成（绝不降级）** | 审核服务不可用 | 提示"安全服务维护中" |

### 8.3 异常分类体系

```
ZiJianException (基础异常)
├── ClientException (4xx)
│   ├── ValidationException          // 输入验证失败
│   ├── AuthException                // 认证异常 (不区分具体原因)
│   ├── AuthorizationException       // 授权异常 (权限不足)
│   ├── ChildRestrictionException    // 儿童功能限制
│   └── RateLimitException           // 限流异常
├── ServerException (5xx)
│   ├── AIServiceException           // AI 服务异常 (触发降级)
│   ├── DatabaseException            // 数据库异常 (触发重试)
│   ├── StorageException             // 存储异常
│   └── ContentReviewException       // 内容审核异常 (阻断生成)
└── SecurityException (立即告警)
    ├── InjectionAttemptException     // 注入攻击嫌疑
    ├── BruteForceException          // 暴力破解嫌疑
    └── DataLeakageRiskException     // 数据泄露风险
```

### 8.4 异常响应规范

```json
{
  "success": false,
  "error": {
    "code": "VALIDATION_FAILED",
    "message": "输入内容不符合要求",
    "details": [{ "field": "character", "message": "请输入一个有效的汉字" }],
    "traceId": "req-abc123"
  }
}
```

**安全原则：**
- 不暴露内部实现（无堆栈、无SQL、无文件路径）
- 不区分用户名/密码错误（统一"认证失败"）
- 不暴露限流阈值（只返回 Retry-After）
- 携带 traceId（内部排查用）

---

## 9. 异步任务处理

```
Client                API Server              BullMQ (Redis)    Worker
  │                      │                        │              │
  │  POST /visualize     │                        │              │
  │─────────────────────>│                        │              │
  │                      │  enqueue(img.gen)       │              │
  │                      │───────────────────────>│              │
  │                      │  set task status        │              │
  │                      │──> Redis                │              │
  │  { taskId }          │                        │              │
  │<─────────────────────│                        │              │
  │                      │                        │   dequeue    │
  │                      │                        │─────────────>│
  │                      │                        │              │
  │                      │                        │  AI 生图     │
  │                      │                        │  (3-8s)      │
  │                      │                        │              │
  │                      │                        │  内容审核     │
  │                      │                        │  (1-5s)      │
  │                      │                        │              │
  │                      │                        │◄─────────────│
  │                      │                        │ 上传Storage  │
  │                      │                        │ 更新Redis    │
  │  WS: task_complete   │                        │              │
  │◄─ ─ ─ ─ ─ ─ ─ ─ ─ ─│◄───────────────────────│              │
  │                      │                        │              │

保障机制:
├── 重试: 失败自动重试3次 (指数退避)
├── 死信队列: 3次失败后进入 DLQ，不阻塞正常任务
├── 超时: 单任务30s超时 (生图) / 120s (生视频)
├── 幂等: taskId 去重，重复提交不产生重复任务
└── 进度: WebSocket 实时推送，替代轮询
```

---

## 10. 项目目录结构

```
zijian/
├── prisma/
│   ├── schema.prisma              # 数据库 Schema (单一事实源)
│   ├── migrations/                # Schema 迁移文件 (版本化)
│   └── seed.ts                    # 种子数据 (3500常用字)
├── public/
│   └── fonts/                     # 汉字相关字体
├── src/
│   ├── app/                       # Next.js App Router
│   │   ├── (auth)/                # 认证页面组
│   │   │   ├── login/
│   │   │   └── register/
│   │   ├── (main)/                # 主功能页面组 (需认证)
│   │   │   ├── learn/             # 汉字学习
│   │   │   ├── convert/           # 语言转换
│   │   │   ├── wordbook/          # 识字库
│   │   │   └── dashboard/         # 学习仪表盘
│   │   ├── (admin)/               # 管理后台 (需管理员权限)
│   │   │   ├── users/
│   │   │   ├── content-review/
│   │   │   └── audit-logs/
│   │   ├── api/                   # API Routes
│   │   │   └── v1/
│   │   │       ├── auth/
│   │   │       ├── chars/
│   │   │       ├── convert/
│   │   │       ├── wordbooks/
│   │   │       ├── tasks/
│   │   │       └── ws/
│   │   ├── layout.tsx
│   │   └── page.tsx
│   ├── server/                    # 服务端逻辑
│   │   ├── services/              # 业务服务层
│   │   │   ├── auth.service.ts
│   │   │   ├── visualize.service.ts
│   │   │   ├── convert.service.ts
│   │   │   ├── library.service.ts
│   │   │   ├── content-review.service.ts
│   │   │   └── audit.service.ts
│   │   ├── middleware/            # 中间件
│   │   │   ├── auth.middleware.ts
│   │   │   ├── rbac.middleware.ts
│   │   │   ├── rate-limit.middleware.ts
│   │   │   ├── sanitize.middleware.ts
│   │   │   ├── child-guard.middleware.ts
│   │   │   └── audit.middleware.ts
│   │   ├── adapters/              # ★ 反锁定层 (适配器)
│   │   │   ├── db.adapter.ts
│   │   │   ├── auth.adapter.ts
│   │   │   ├── storage.adapter.ts
│   │   │   ├── cache.adapter.ts
│   │   │   └── ai.adapter.ts
│   │   ├── queue/                 # 异步任务队列
│   │   │   ├── bullmq.config.ts
│   │   │   ├── workers/
│   │   │   │   ├── image-gen.worker.ts
│   │   │   │   ├── video-gen.worker.ts
│   │   │   │   └── content-review.worker.ts
│   │   │   └── jobs.ts
│   │   └── lib/                   # 工具库
│   │       ├── ai/                # AI 服务封装
│   │       │   ├── qwen.ts
│   │       │   ├── wanx.ts
│   │       │   ├── kling.ts
│   │       │   ├── circuit-breaker.ts
│   │       │   └── dispatcher.ts
│   │       ├── crypto/            # 加密工具
│   │       │   ├── encrypt.ts
│   │       │   └── hash.ts
│   │       ├── errors/            # 异常定义
│   │       │   ├── base.error.ts
│   │       │   ├── client.errors.ts
│   │       │   ├── server.errors.ts
│   │       │   └── security.errors.ts
│   │       ├── logger/            # 日志
│   │       │   ├── logger.ts
│   │       │   └── audit-logger.ts
│   │       ├── validators/        # Zod 校验器
│   │       │   ├── character.validator.ts
│   │       │   ├── user.validator.ts
│   │       │   └── common.validator.ts
│   │       ├── cache.ts           # L1 进程内缓存
│   │       ├── prisma.ts          # Prisma 客户端
│   │       └── redis.ts           # Upstash Redis
│   ├── components/                # 前端组件
│   │   ├── ui/                    # shadcn/ui 基础组件
│   │   ├── auth/                  # 认证组件
│   │   ├── learn/                 # 学习相关组件
│   │   │   ├── char-card.tsx
│   │   │   ├── stroke-player.tsx
│   │   │   └── review-card.tsx
│   │   ├── convert/               # 翻译组件
│   │   │   ├── translate-box.tsx
│   │   │   └── diff-viewer.tsx
│   │   ├── wordbook/              # 识字库组件
│   │   └── shared/                # 共享组件
│   │       ├── error-boundary.tsx
│   │       ├── loading-skeleton.tsx
│   │       └── accessibility/     # 无障碍组件
│   ├── hooks/                     # 自定义 Hooks
│   ├── stores/                    # Zustand 状态管理
│   ├── types/                     # TypeScript 类型
│   └── config/                    # 配置
│       ├── security.config.ts
│       ├── rate-limit.config.ts
│       ├── ai.config.ts
│       └── feature-flags.ts
├── scripts/
│   ├── pregenerate-chars.ts       # 预生成3500常用字资源
│   ├── backup-verify.ts           # 备份验证脚本
│   └── migrate-data.ts            # 数据迁移工具
├── .env.example                   # 配置模板 (提交Git)
├── .env.local                     # 本地环境 (不提交)
├── next.config.ts
├── tailwind.config.ts
├── tsconfig.json
└── package.json
```

---

## 11. 实施路径

### 阶段一：MVP-1 快速上线（4 周）— 基因来自方案C

**目标**: 跑通核心链路，拿到真实用户反馈

```
Week 1: 基础骨架
├── 项目初始化 (Next.js + Supabase + Prisma)
├── Auth 系统 (登录/注册，Supabase Auth)
├── UI 系统初始化 (shadcn/ui + 无障碍基础)
├── DB Schema + 迁移
└── 反锁定层适配器骨架

Week 2: 核心功能
├── 汉字信息展示 (hanzi-writer + cnchar 集成)
├── 汉字生图 API 集成 (通义万相)
├── 语言转换功能 (通义千问 + few-shot prompt)
└── 基础内容审核 (阿里云内容安全 - 第一级)

Week 3: 完善功能
├── 个人识字库 CRUD
├── 学习进度仪表盘
├── Redis 缓存层 (L2)
├── 异步任务队列 (BullMQ 基础版)
└── 错误处理 + Loading 状态

Week 4: 测试上线
├── 集成测试 + Bug 修复
├── 安全基线检查 (HTTPS/CSP/输入验证)
├── 隐私政策 + AI 标识
├── Vercel 部署 + 监控
└── 预生成 TOP 500 常用字图片
```

**MVP-1 交付清单：**
- [x] 手机号登录/注册
- [x] 汉字查询 + AI 生图
- [x] 笔画顺序动画 (hanzi-writer)
- [x] 手语式→书面语转换
- [x] 个人识字库
- [x] 学习进度统计
- [x] 基础内容审核 (第一级)
- [x] HTTPS + 基础安全

### 阶段二：安全加固 + 性能优化（+3 周）— 基因来自方案A+B

**目标**: 补齐安全短板，优化性能体验

```
Week 5-6: 安全加固
├── RBAC 权限系统完整实现
├── 儿童保护机制 (监护人绑定/时长限制/夜间限制)
├── 三级内容审核完整实现 (第二级 + 人工审核队列)
├── 字段级加密 (手机号)
├── 审计日志系统 (Append-Only + 哈希链)
├── 精细化限流 (用户级/IP级/接口级)
└── 异常处理框架完整实现

Week 7: 性能优化
├── L1 进程内缓存 (lru-cache)
├── 预生成 3500 常用字图片 (批量脚本)
├── 间隔重复复习算法 (SM-2) + Redis 预调度
├── 覆盖索引 + 部分索引优化
├── NLP 翻译缓存 (SHA256 key)
└── WebSocket 实时推送 (替代轮询)
```

### 阶段三：增强与扩展（+4 周）— 融合创新

**目标**: 补齐功能，偿还技术债务

```
Week 8-9: 功能增强
├── 汉字生视频 (可灵 AI 集成)
├── 微信 OAuth 登录
├── 相似字对比学习 ("己已巳")
├── 离线 PWA 支持
├── Prompt 版本管理系统
└── 单元测试覆盖 (Vitest)

Week 10-11: 技术债务偿还
├── E2E 测试 (Playwright)
├── 完整日志体系 (Sentry)
├── 备份恢复演练
├── 移动端响应式优化
├── 性能基线建立 + 监控告警
└── 合规审计 (等保评估)
```

### 版本里程碑

| 版本 | 目标 | 周期 | 核心交付 |
|------|------|------|---------|
| **v0.1** | 技术验证 | 3天 | 跑通 AI 生图 + 语言转换 + Auth |
| **v0.5** | 内测版 | 2周 | 核心功能可用 |
| **v1.0** | 上线版 | 4周 | MVP-1 完整 + 基础安全 |
| **v1.5** | 安全版 | +3周 | 安全加固 + 性能优化 + 儿童保护 |
| **v2.0** | 完善版 | +4周 | 生视频 + PWA + 技术债务清零 |

---

## 12. 成本估算

### 12.1 初期月度成本 (MVP 阶段)

| 服务 | 方案 | 月费用 |
|------|------|--------|
| Vercel | Hobby → Pro ($20) | ¥0 ~ ¥140 |
| Supabase | Free → Pro ($25) | ¥0 ~ ¥175 |
| Upstash Redis | Free (10K req/day) | ¥0 |
| 通义万相 API | 按量 (~5000次/月) | ~¥200 |
| 可灵 AI API (v2.0+) | 按量 (~1000次/月) | ~¥300 |
| 通义千问 API | 按量 (~50万token/月) | ~¥50 |
| 阿里云内容安全 | 按量 | ~¥100 |
| 域名 | .com | ~¥6/月 |
| **初期总计** | | **¥350 ~ ¥1,000/月** |

### 12.2 成长期月度成本 (1000 DAU)

| 服务 | 方案 | 月费用 |
|------|------|--------|
| Vercel Pro | $20/月 | ¥140 |
| Supabase Pro | $25/月 | ¥175 |
| Upstash Redis Pro | $10/月 | ¥70 |
| AI API 总计 | 按量增长 | ~¥3,000 |
| 阿里云内容安全 | 按量增长 | ~¥500 |
| Sentry | Free → Team | ¥0 ~ ¥200 |
| **成长期总计** | | **~¥4,000/月** |

### 12.3 红线: AI 成本失控预案

```
如果 AI API 月度成本超过 ¥10,000:
├── 1. 提高预生成覆盖率 (从 3500 字扩展到 8000 字)
├── 2. 延长 NLP 翻译缓存 TTL (1h → 24h)
├── 3. 非会员用户限制每日生成次数
├── 4. 评估自建模型的 ROI (仅在 DAU > 5000 时考虑)
└── 5. 参考方案A: 引入 GPU Worker + 自建推理服务
```

---

## 13. 性能指标预估

```
┌─────────────────────────────────────────────────────────────┐
│                    性能指标 SLA                               │
├──────────────────┬──────────┬──────────┬────────────────────┤
│ 接口类型          │ P50      │ P99      │ 说明               │
├──────────────────┼──────────┼──────────┼────────────────────┤
│ 汉字查询(缓存命中)│ < 5ms    │ < 20ms   │ L1/L2缓存          │
│ 学习进度查询      │ < 5ms    │ < 20ms   │ Redis 直读          │
│ 待复习队列        │ < 5ms    │ < 20ms   │ Redis SortedSet    │
│ 提交学习记录      │ < 20ms   │ < 50ms   │ 写入 + 异步更新缓存│
│ 登录/认证         │ < 50ms   │ < 200ms  │ Supabase Auth      │
│ NLP转换(缓存命中) │ < 5ms    │ < 20ms   │ Redis 缓存          │
│ NLP转换(模型推理) │ < 500ms  │ < 1.5s   │ 通义千问 API        │
│ 生图(入队)        │ < 20ms   │ < 50ms   │ BullMQ enqueue     │
│ 生图(端到端)      │ < 8s     │ < 15s    │ API + 审核          │
│ 生视频(端到端)    │ < 30s    │ < 60s    │ API + 审核          │
├──────────────────┴──────────┴──────────┴────────────────────┤
│ 说明: 非自建 GPU，性能受第三方 API 限制                       │
│ 优化方向: 预生成覆盖率越高，实时生成需求越少                  │
│ 进阶方向: DAU > 5000 后考虑方案A的自建GPU推理                 │
└─────────────────────────────────────────────────────────────┘
```

---

## 14. 风险与缓解

### 高风险

| 风险 | 概率 | 影响 | 缓解措施 |
|------|------|------|---------|
| AI 生成不当内容展示给儿童 | 低 | **灾难性** | 三级审核 + 儿童额外复查 + 审核不降级 |
| 用户数据泄露 | 低 | **灾难性** | 字段加密 + RLS + 最小权限 + 审计日志 |
| AI API 服务长时间中断 | 中 | 高 | 主备双通道 + 预缓存降级 + 备选API |
| 手语→书面语转换准确率低 | 高 | 高 | few-shot持续优化 + 用户反馈纠错 + 备选LLM |
| 监管合规不达标 | 中 | 高 | 分阶段合规 + 法律顾问咨询 + 定期复查 |

### 中风险

| 风险 | 概率 | 影响 | 缓解措施 |
|------|------|------|---------|
| Supabase 服务中断/涨价 | 低 | 中 | 反锁定层 + 退出方案文档化 |
| DDoS 攻击 | 中 | 中 | Vercel Edge + CDN + 多层限流 |
| 第三方依赖漏洞 | 中 | 中 | npm audit + 最小依赖 + 48h内修复 |
| AI 成本失控 | 中 | 中 | 预生成覆盖 + 缓存 + 限额 + 成本监控 |

### 低风险

| 风险 | 概率 | 影响 | 缓解措施 |
|------|------|------|---------|
| Vercel 冷启动延迟 | 低 | 低 | Edge Runtime + Keep-Alive |
| 密钥泄露 | 低 | 高 | KMS管理 + 轮转 + 环境隔离 |

---

## 15. 已知权衡

| # | 决策 | 牺牲了什么 | 获得了什么 | 判断 |
|---|------|-----------|-----------|------|
| 1 | Next.js 单体而非微服务 | 无法独立扩展单个服务 | 2人团队最高效，消灭协调成本 | **MVP阶段正确**，DAU>5000后再拆 |
| 2 | API调用而非自建模型 | 无法定制模型，依赖第三方 | 省去数月训练时间，快速验证 | **值得**，验证后再考虑自建 |
| 3 | 内容审核增加1-5s延迟 | 生成速度变慢 | 100%内容安全保障 | **必须**，面向儿童群体不可妥协 |
| 4 | Supabase BaaS而非自建 | 定制灵活度低，有锁定风险 | 省80%基础设施工作 | **值得**，反锁定层兜底 |
| 5 | 预生成3500字占~42GB存储 | 存储成本 + 预生成时间 | 用户请求时零计算零等待 | **值得**，存储便宜，体验无价 |
| 6 | MVP缺少单元测试 | 代码质量保障不足 | 节省1周开发时间，加速上线 | **有意承担**，v1.5偿还 |
| 7 | 学习进度异步更新 | 可能丢失最近几秒数据 | 进度展示延迟<1s | **可接受**，丢失1-2条影响极小 |
| 8 | 儿童用户功能受限 | 部分功能不可用 | 儿童保护合规 | **法律要求**，不是权衡 |

---

## 16. 后续演进

### 短期 (v2.0 后，6个月内)

```
├── 自建 NLP 语言转换模型 (积累足够训练数据后)
├── PWA 离线学习能力
├── 教师端管理后台 (班级管理/作业布置)
├── 学习数据分析报告 (给监护人/教师)
└── A/B 测试框架 (优化学习路径)
```

### 中期 (6-12个月)

```
├── 移动端 App (React Native / Expo)
├── 手语视频识别 (输入方式扩展)
├── 社区功能 (学习小组/排行榜，仅成人用户)
├── 考虑等保二级认证
└── 如 DAU > 5000: 评估微服务拆分 + 自建推理
```

### 长期 (12个月+)

```
├── 个性化学习路径 AI (基于用户数据训练)
├── 多语言支持 (手语→英语/日语)
├── 线下教育机构合作 (B2B)
├── 如 DAU > 10000: 引入方案A的高性能架构
│   ├── 自建 GPU 推理集群
│   ├── 考虑 Go/Rust 重写热点服务
│   └── 引入消息队列 (NATS/Kafka)
└── 开源汉字可视化资源库
```

---

## 17. 部署安全检查清单 (上线前必须全部通过)

**MVP-1 上线前（最低要求）：**
- [ ] HTTPS 全站启用，HTTP 自动跳转
- [ ] CSP 策略已配置
- [ ] 所有 API 端点有认证保护
- [ ] 输入验证覆盖所有用户输入 (Zod)
- [ ] SQL 注入防护 (Prisma 参数化查询) 已验证
- [ ] 密码使用安全哈希存储
- [ ] 环境变量无硬编码密钥
- [ ] AI 内容审核第一级已就绪
- [ ] 隐私政策已发布
- [ ] AI 生成内容标识已添加
- [ ] 基础限流已配置
- [ ] 错误响应不暴露内部信息
- [ ] 数据库自动备份已启用 (Supabase)

**v1.5 上线前（安全加固）：**
- [ ] RBAC 权限矩阵覆盖所有接口
- [ ] XSS 防护 (CSP + 输出转义) 已验证
- [ ] CSRF Token 机制已启用
- [ ] 敏感字段已加密存储
- [ ] 审计日志已启用且不可篡改
- [ ] 三级内容审核完整就绪
- [ ] 儿童保护机制已完善
- [ ] 熔断降级机制已测试
- [ ] 监护人同意流程已就绪
- [ ] 数据库备份恢复已演练
- [ ] 依赖安全审计无高危漏洞

---

> **演化版宣言：**
>
> 这份架构不是任何一个原始方案的妥协版——它是站在三位架构师肩膀上的进化版。
>
> - 它有方案C的**速度**：4周上线MVP，先活下来
> - 它有方案B的**安全**：内容审核永不降级，儿童保护不可妥协
> - 它有方案A的**性能基因**：预计算+三级缓存，用户体感极速
> - 它还有原始方案都没有的**退路**：失败标准、退出机制、合规框架
>
> **对聋哑人用户的承诺：**
> 我们的系统将是快的、安全的、可用的。
> 快——因为等待不应该成为他们的日常。
> 安全——因为信任不应该被辜负，特别是对孩子。
> 可用——因为无障碍不是附加功能，而是基础权利。
