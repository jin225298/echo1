# 架构设计 v3 - 极速开发方案

> **"字见"聋哑人识字辅助系统 - 架构师C（极速开发派）**
> 
> 设计哲学：**能复用绝不造轮子，先上线再优化，最小可行方案优先。**

---

## 1. 核心设计理念

| 原则 | 说明 |
|------|------|
| **全栈一体化** | Next.js 前后端合一，消灭前后端协调成本 |
| **BaaS 优先** | 认证、数据库、存储全部交给 Supabase，不自己搭基础设施 |
| **API 即能力** | AI 能力（生图/生视频/语言转换）100% 调用第三方 API，零模型训练 |
| **Convention over Configuration** | 选择约定优于配置的框架，减少决策疲劳 |
| **渐进增强** | 先做核心功能上线，后续按用户反馈迭代 |

---

## 2. 系统架构图

```
┌─────────────────────────────────────────────────────────────────────┐
│                          用户层（Browser / PWA）                      │
│                                                                      │
│  ┌──────────┐  ┌──────────┐  ┌──────────┐  ┌──────────────────┐    │
│  │ 汉字学习 │  │ 语言转换 │  │ 识字库   │  │ 用户中心/设置    │    │
│  │   页面   │  │   页面   │  │   页面   │  │     页面         │    │
│  └──────────┘  └──────────┘  └──────────┘  └──────────────────┘    │
│                                                                      │
│  ┌─────────── React 组件库 (shadcn/ui + Tailwind) ──────────────┐   │
│  │  CharCard  │ VideoPlayer │ TranslateBox │ WordBook │ AuthForm │   │
│  └───────────────────────────────────────────────────────────────┘   │
└──────────────────────────────┬───────────────────────────────────────┘
                               │ HTTP / WebSocket
                               ▼
┌─────────────────────────────────────────────────────────────────────┐
│                     应用层（Next.js 15 App Router）                   │
│                                                                      │
│  ┌──────────── API Routes (/api/*) ────────────────────────────┐    │
│  │                                                              │    │
│  │  /api/char/visualize   → 汉字可视化（生图/生视频）            │    │
│  │  /api/char/explain     → 汉字拆解与讲解                      │    │
│  │  /api/translate        → 手语式文本 → 书面语转换              │    │
│  │  /api/wordbook/*       → 识字库 CRUD                         │    │
│  │  /api/auth/*           → 认证（代理 Supabase Auth）           │    │
│  │  /api/user/progress    → 学习进度                            │    │
│  │                                                              │    │
│  └──────────────────────────────────────────────────────────────┘    │
│                                                                      │
│  ┌──── 中间件层 ────┐  ┌──── 缓存层 ────┐  ┌──── 工具层 ────┐     │
│  │ Auth Middleware  │  │ Redis (Upstash) │  │ Rate Limiter   │     │
│  │ Error Handler   │  │ API Response    │  │ Logger (Pino)  │     │
│  │ CORS            │  │ Cache           │  │ Zod Validator  │     │
│  └─────────────────┘  └─────────────────┘  └────────────────┘     │
└──────────┬──────────────────┬──────────────────┬────────────────────┘
           │                  │                  │
           ▼                  ▼                  ▼
┌──────────────────┐ ┌────────────────┐ ┌────────────────────────────┐
│  Supabase (BaaS) │ │  AI API 集群    │ │   对象存储                  │
│                  │ │                │ │                            │
│ ◆ PostgreSQL     │ │ ◆ 通义万相     │ │ ◆ Supabase Storage         │
│   (数据库)       │ │   (文生图)     │ │   (图片/视频缓存)           │
│ ◆ Auth           │ │ ◆ 可灵 AI     │ │                            │
│   (认证/OAuth)   │ │   (文生视频)   │ │ ◆ Cloudflare R2            │
│ ◆ Realtime       │ │ ◆ 通义千问     │ │   (CDN 加速, 备选)         │
│   (实时订阅)     │ │   (语言转换)   │ │                            │
│ ◆ Row Level      │ │ ◆ DeepSeek     │ └────────────────────────────┘
│   Security       │ │   (备选LLM)    │
│   (数据隔离)     │ │ ◆ 智谱 AI     │
│ ◆ Edge Functions │ │   (备选生图)   │
│   (Serverless)   │ └────────────────┘
└──────────────────┘
```

### 数据流概览

```
用户输入汉字 "龙"
    │
    ▼
[Next.js API Route: /api/char/visualize]
    │
    ├─→ 查询 Redis 缓存 → 命中 → 直接返回
    │
    ├─→ 未命中 → 调用通义千问生成 Prompt
    │              │
    │              ├─→ 调用通义万相生成图片 → 存 Supabase Storage
    │              └─→ 调用可灵AI生成视频   → 存 Supabase Storage
    │
    ├─→ 结果写入 Redis 缓存（TTL: 24h）
    │
    └─→ 返回图片/视频 URL 给前端

手语式文本 "我 想 吃饭 你 一起 好不好"
    │
    ▼
[Next.js API Route: /api/translate]
    │
    ├─→ 调用通义千问（含 few-shot prompt）
    │   Prompt: "将以下手语式表达转为标准书面语：..."
    │
    └─→ 返回: "我想吃饭，你要一起吗？"
```

---

## 3. 关键技术选型

### 3.1 框架与运行时

| 组件 | 选型 | 理由（开发效率） |
|------|------|------------------|
| **全栈框架** | Next.js 15 (App Router) | 前后端一体、SSR/SSG 自带、Vercel 零配置部署、社区生态最大 |
| **UI 组件库** | shadcn/ui + Tailwind CSS | 可复制粘贴的组件、不锁定依赖、美观开箱即用 |
| **状态管理** | Zustand | 极简 API、零样板代码、比 Redux 快 10 倍上手 |
| **表单处理** | React Hook Form + Zod | 类型安全的表单验证、声明式、零重渲染 |
| **语言** | TypeScript | 全栈类型安全、减少运行时错误 |
| **包管理** | pnpm | 速度快、磁盘效率高 |

### 3.2 后端与基础设施

| 组件 | 选型 | 理由（开发效率） |
|------|------|------------------|
| **BaaS 平台** | Supabase | 认证+数据库+存储+实时订阅 一站式搞定，免去 80% 后端工作 |
| **数据库** | PostgreSQL (Supabase 内置) | 成熟稳定、Supabase 自带管理面板、内置全文搜索 |
| **ORM** | Prisma | 类型安全、自动迁移、Schema 即文档、生态最成熟 |
| **缓存** | Upstash Redis (Serverless) | 按请求计费、零运维、与 Vercel 原生集成 |
| **认证** | Supabase Auth | 邮箱/手机号/微信 OAuth 开箱即用、JWT 自动管理、RLS 数据隔离 |
| **文件存储** | Supabase Storage | 与数据库同平台、自带 CDN、权限与 RLS 联动 |

### 3.3 第三方 AI 服务选型

| 能力 | 首选服务 | 备选服务 | 选择理由 |
|------|---------|---------|---------|
| **文生图（汉字可视化）** | 通义万相 (Wanx) | 智谱 CogView-4 | 中文理解好、价格低（¥0.04/张）、API 稳定 |
| **文生视频（汉字动画）** | 可灵 AI (Kling) | 通义万相视频 | 国产最强视频生成、5s 视频 ¥0.3、支持图生视频 |
| **LLM（语言转换+讲解）** | 通义千问 (Qwen-Max) | DeepSeek-V3 | 中文能力顶级、价格低（¥0.02/千token）、百万级上下文 |
| **LLM（Prompt 增强）** | 通义千问 (Qwen-Plus) | - | 用便宜模型做 Prompt 增强，再喂给生图模型 |

> **成本估算**：假设单用户日均学习 20 个汉字
> - 文生图：20 × ¥0.04 = ¥0.8/天
> - 文生视频：5 × ¥0.3 = ¥1.5/天（仅重点汉字生成视频）
> - LLM 调用：约 ¥0.1/天
> - **单用户日均 AI 成本 ≈ ¥2.4**

### 3.4 关键第三方库

| 用途 | 库名 | 说明 |
|------|------|------|
| API 请求 | `openai` (npm) | 通义千问兼容 OpenAI SDK，一套代码切换模型 |
| 数据校验 | `zod` | 前后端共用 Schema，类型安全 |
| 日期处理 | `dayjs` | 轻量级，2KB |
| 动画效果 | `framer-motion` | 汉字笔画动画、页面转场 |
| 汉字数据 | `hanzi-writer` | 开源汉字笔画动画库，直接复用 |
| 汉字拆解 | `cnchar` | 开源汉字拆解库（拼音、笔画、偏旁） |
| 拼音标注 | `pinyin-pro` | 最全的中文拼音标注库 |
| 富文本 | `@tiptap/react` | 语言转换结果的高亮展示 |
| 图标 | `lucide-react` | shadcn/ui 默认图标库 |
| Toast 通知 | `sonner` | shadcn/ui 推荐、极简美观 |

---

## 4. 复用资源清单

### 4.1 开源库直接复用（零开发成本）

| 资源 | 复用方式 | 节省工时 |
|------|---------|---------|
| `hanzi-writer` | 汉字笔画顺序动画，内置 9000+ 汉字数据 | 2 周 |
| `cnchar` | 汉字拆解（拼音、笔画数、偏旁部首、五笔） | 1 周 |
| `pinyin-pro` | 拼音标注与声调处理 | 3 天 |
| Supabase Auth | 整套认证系统（注册/登录/OAuth/JWT） | 1 周 |
| Supabase RLS | 数据行级安全隔离，不需写权限逻辑 | 3 天 |
| shadcn/ui | 30+ 高质量 UI 组件 | 1 周 |

### 4.2 第三方服务（开箱即用）

| 服务 | 复用方式 | 节省工时 |
|------|---------|---------|
| 通义万相 API | 直接调用生图，无需训练模型 | 4 周+ |
| 可灵 AI API | 直接调用生视频，无需视频处理 | 8 周+ |
| 通义千问 API | 语言转换、Prompt 增强、汉字讲解 | 4 周+ |
| Supabase Storage | 文件存储 + CDN，不需搭对象存储 | 3 天 |
| Upstash Redis | Serverless 缓存，不需运维 Redis | 2 天 |
| Vercel | 零配置部署、自动 CI/CD、免费 SSL | 2 天 |

### 4.3 可复用模板与工具

| 工具 | 用途 |
|------|------|
| `create-next-app` | 项目脚手架，秒级初始化 |
| `npx shadcn@latest init` | UI 系统初始化 |
| `npx prisma init` | 数据库 ORM 初始化 |
| Vercel AI SDK (`ai`) | 流式 AI 响应的 React Hooks |
| `next-intl` | 如需国际化（预留） |

---

## 5. 数据库设计

### 5.1 ER 关系图

```
┌──────────────┐     ┌──────────────────┐     ┌───────────────────┐
│   profiles   │     │   word_books     │     │  word_book_items  │
│──────────────│     │──────────────────│     │───────────────────│
│ id (FK auth) │◄───┤│ id               │◄───┤│ id                │
│ nickname     │  1:N│ user_id (FK)     │  1:N│ book_id (FK)      │
│ avatar_url   │     │ name             │     │ character         │
│ level        │     │ description      │     │ mastery_level     │
│ created_at   │     │ is_default       │     │ review_count      │
│ updated_at   │     │ created_at       │     │ next_review_at    │
└──────────────┘     └──────────────────┘     │ created_at        │
       │                                       └───────────────────┘
       │ 1:N
       ▼
┌──────────────────┐     ┌───────────────────────┐
│ learning_records │     │  char_visual_cache     │
│──────────────────│     │───────────────────────│
│ id               │     │ id                     │
│ user_id (FK)     │     │ character              │  ← 全局共享缓存
│ character        │     │ image_url              │
│ action_type      │     │ video_url              │
│ context          │     │ prompt_used            │
│ created_at       │     │ style                  │
└──────────────────┘     │ created_at             │
                         └───────────────────────┘
       │ 1:N
       ▼
┌──────────────────────┐
│  translate_history   │
│──────────────────────│
│ id                   │
│ user_id (FK)         │
│ input_text           │  ← 手语式原文
│ output_text          │  ← 书面语译文
│ model_used           │
│ created_at           │
└──────────────────────┘
```

### 5.2 Prisma Schema（核心表）

```prisma
// 用户资料（扩展 Supabase Auth）
model Profile {
  id        String   @id @default(uuid()) @db.Uuid
  nickname  String?
  avatarUrl String?  @map("avatar_url")
  level     Int      @default(1)
  createdAt DateTime @default(now()) @map("created_at")
  updatedAt DateTime @updatedAt @map("updated_at")

  wordBooks       WordBook[]
  learningRecords LearningRecord[]
  translateHistory TranslateHistory[]

  @@map("profiles")
}

// 识字库
model WordBook {
  id          String   @id @default(uuid()) @db.Uuid
  userId      String   @map("user_id") @db.Uuid
  name        String
  description String?
  isDefault   Boolean  @default(false) @map("is_default")
  createdAt   DateTime @default(now()) @map("created_at")

  user  Profile        @relation(fields: [userId], references: [id])
  items WordBookItem[]

  @@map("word_books")
}

// 识字库条目
model WordBookItem {
  id           String   @id @default(uuid()) @db.Uuid
  bookId       String   @map("book_id") @db.Uuid
  character    String   // 单个汉字或词语
  masteryLevel Int      @default(0) @map("mastery_level") // 0-5 掌握程度
  reviewCount  Int      @default(0) @map("review_count")
  nextReviewAt DateTime? @map("next_review_at") // 间隔重复算法
  createdAt    DateTime @default(now()) @map("created_at")

  book WordBook @relation(fields: [bookId], references: [id])

  @@unique([bookId, character])
  @@map("word_book_items")
}

// 学习记录
model LearningRecord {
  id         String   @id @default(uuid()) @db.Uuid
  userId     String   @map("user_id") @db.Uuid
  character  String
  actionType String   @map("action_type") // view, practice, master
  context    Json?    // 额外上下文数据
  createdAt  DateTime @default(now()) @map("created_at")

  user Profile @relation(fields: [userId], references: [id])

  @@index([userId, createdAt])
  @@map("learning_records")
}

// 汉字可视化缓存（全局共享）
model CharVisualCache {
  id        String   @id @default(uuid()) @db.Uuid
  character String
  imageUrl  String?  @map("image_url")
  videoUrl  String?  @map("video_url")
  promptUsed String? @map("prompt_used")
  style     String   @default("default")
  createdAt DateTime @default(now()) @map("created_at")

  @@unique([character, style])
  @@map("char_visual_cache")
}

// 翻译历史
model TranslateHistory {
  id         String   @id @default(uuid()) @db.Uuid
  userId     String   @map("user_id") @db.Uuid
  inputText  String   @map("input_text")
  outputText String   @map("output_text")
  modelUsed  String   @map("model_used")
  createdAt  DateTime @default(now()) @map("created_at")

  user Profile @relation(fields: [userId], references: [id])

  @@index([userId, createdAt])
  @@map("translate_history")
}
```

### 5.3 Row Level Security（Supabase RLS）

```sql
-- 用户只能访问自己的数据（零代码权限控制）
ALTER TABLE profiles ENABLE ROW LEVEL SECURITY;
CREATE POLICY "Users can view own profile"
  ON profiles FOR SELECT USING (auth.uid() = id);
CREATE POLICY "Users can update own profile"
  ON profiles FOR UPDATE USING (auth.uid() = id);

-- 识字库隔离
ALTER TABLE word_books ENABLE ROW LEVEL SECURITY;
CREATE POLICY "Users can CRUD own word books"
  ON word_books FOR ALL USING (auth.uid() = user_id);

-- 可视化缓存全局可读（节省 AI 调用费）
ALTER TABLE char_visual_cache ENABLE ROW LEVEL SECURITY;
CREATE POLICY "Anyone can read visual cache"
  ON char_visual_cache FOR SELECT USING (true);
```

---

## 6. 最小功能集（MVP）

### MVP-1（核心体验，上线版）

| # | 功能 | 优先级 | 说明 |
|---|------|--------|------|
| 1 | 汉字可视化（生图） | **P0** | 输入汉字→AI 生成形象图片→展示 |
| 2 | 汉字基础信息展示 | **P0** | 拼音、笔画、偏旁、笔顺动画（hanzi-writer） |
| 3 | 手语式→书面语转换 | **P0** | 输入手语式文本→LLM 转换→高亮对比展示 |
| 4 | 用户注册/登录 | **P0** | 邮箱+手机号注册（Supabase Auth） |
| 5 | 个人识字库 | **P1** | 收藏汉字、标记掌握程度 |
| 6 | 学习进度仪表盘 | **P1** | 今日学习数、累计掌握数 |

### MVP-2（增强版，后续迭代）

| # | 功能 | 说明 |
|---|------|------|
| 7 | 汉字可视化（生视频） | 汉字演变动画视频 |
| 8 | 间隔重复复习 | 艾宾浩斯遗忘曲线算法 |
| 9 | 微信 OAuth 登录 | 国内用户主流登录方式 |
| 10 | 离线 PWA 支持 | 离线访问已缓存汉字 |
| 11 | 汉字对比学习 | 相似字对比（如 "己已巳"） |

---

## 7. 快速迭代路径与开发计划

### 7.1 总体时间线

```
Week 1          Week 2          Week 3          Week 4
│               │               │               │
▼               ▼               ▼               ▼
┌───────────────┬───────────────┬───────────────┬──────────────┐
│  基础骨架     │  核心功能     │  完善功能     │  测试上线    │
│               │               │               │              │
│ • 项目初始化  │ • 汉字可视化  │ • 识字库CRUD  │ • 集成测试   │
│ • Supabase   │   (生图API)   │ • 学习进度    │ • 性能优化   │
│   配置       │ • 汉字信息    │ • 翻译历史    │ • 部署上线   │
│ • Auth 系统  │   展示页面    │ • 缓存优化    │ • 监控配置   │
│ • UI 系统    │ • 语言转换    │ • 错误处理    │              │
│ • DB Schema  │   功能       │ • Loading态   │              │
│ • 页面骨架   │               │               │              │
└───────────────┴───────────────┴───────────────┴──────────────┘
         ▲                                              ▲
         │                                              │
     MVP 可演示                                     MVP-1 上线
      (Day 5)                                       (Day 28)
```

### 7.2 模块开发计划

| 模块 | 预估工时 | 复用比例 | 负责角色 | 依赖 |
|------|----------|----------|---------|------|
| 项目初始化与配置 | 0.5 天 | 90% | 前端+后端 | 无 |
| Supabase 配置（Auth+DB+Storage） | 1 天 | 80% | 后端+数据库 | 无 |
| Prisma Schema + 迁移 | 0.5 天 | 70% | 数据库 | Supabase |
| 认证系统（注册/登录/中间件） | 1 天 | 85% | 后端 | Supabase Auth |
| UI 系统初始化（shadcn + 布局） | 1 天 | 90% | 前端 | 无 |
| 汉字可视化 - 生图 API 集成 | 2 天 | 60% | AI 开发 | LLM API |
| 汉字可视化 - 前端展示 | 2 天 | 50% | 前端 | 生图 API |
| 汉字基础信息组件 | 1 天 | 80% | 前端 | cnchar + hanzi-writer |
| 语言转换 - Prompt 工程 + API | 2 天 | 40% | AI 开发 | LLM API |
| 语言转换 - 前端交互 | 1.5 天 | 60% | 前端 | 转换 API |
| 个人识字库 CRUD | 2 天 | 70% | 前端+后端 | Auth + DB |
| 学习进度仪表盘 | 1.5 天 | 60% | 前端 | 学习记录 |
| Redis 缓存层 | 0.5 天 | 80% | 后端 | Upstash |
| 错误处理 + Loading 状态 | 1 天 | 70% | 前端 | 全部 |
| 集成测试 + Bug 修复 | 2 天 | - | 全员 | 全部 |
| 部署 + 监控 | 1 天 | 90% | 后端 | 全部 |
| **总计** | **~20 人天** | **~68%** | | |

> 按 2 人全栈团队计算：**约 2.5 周可上线 MVP-1**

### 7.3 快速迭代路径

| 版本 | 目标 | 周期 | 核心交付 |
|------|------|------|---------|
| **v0.1 - 骨架版** | 技术验证 | 3 天 | 跑通 AI 生图 + 语言转换 + Auth |
| **v0.5 - 内测版** | 核心体验 | 2 周 | 汉字学习 + 语言转换 + 识字库 |
| **v1.0 - 上线版** | MVP-1 完整 | 4 周 | 全部 P0+P1 功能 + 部署 |
| **v1.5 - 增强版** | 体验提升 | +2 周 | 生视频 + 间隔重复 + PWA |
| **v2.0 - 完善版** | 功能完善 | +3 周 | 微信登录 + 对比学习 + 社区功能 |

---

## 8. 部署方案

### 8.1 部署架构

```
┌────────────────────────────────────────────────┐
│                  Vercel (免费层起步)              │
│                                                 │
│  ┌─────────────┐  ┌──────────────────────────┐ │
│  │ Edge Network │  │ Serverless Functions     │ │
│  │ (全球CDN)   │  │ (API Routes 自动部署)    │ │
│  │             │  │                          │ │
│  │ 静态资源    │  │ /api/char/visualize      │ │
│  │ SSR 页面    │  │ /api/translate           │ │
│  │ ISR 缓存    │  │ /api/wordbook/*          │ │
│  └─────────────┘  └──────────────────────────┘ │
│                                                 │
│  ┌──────────────────────────────────────────┐  │
│  │ Environment Variables                     │  │
│  │ SUPABASE_URL / SUPABASE_ANON_KEY         │  │
│  │ DASHSCOPE_API_KEY (通义系列)              │  │
│  │ KLING_API_KEY (可灵AI)                    │  │
│  │ UPSTASH_REDIS_URL                         │  │
│  └──────────────────────────────────────────┘  │
└──────────┬───────────────────────────────────────┘
           │
    ┌──────┼──────────────────────────┐
    │      │                          │
    ▼      ▼                          ▼
Supabase  Upstash Redis         AI API Endpoints
(新加坡)  (Serverless)          (阿里云/快手)
```

### 8.2 CI/CD 流程（零配置）

```
git push → Vercel 自动构建 → Preview URL → 合并到 main → 自动部署生产
```

| 环节 | 工具 | 说明 |
|------|------|------|
| 代码托管 | GitHub | 免费 |
| CI/CD | Vercel (内置) | Push 自动部署、PR 自动 Preview |
| 域名 + SSL | Vercel (内置) | 免费 SSL、自动续签 |
| 监控 | Vercel Analytics (内置) | Web Vitals、错误追踪 |
| 日志 | Vercel Logs + Pino | 实时日志查看 |
| 数据库管理 | Supabase Dashboard | 可视化管理、SQL 编辑器 |

### 8.3 成本估算（初期）

| 服务 | 方案 | 月费用 |
|------|------|--------|
| Vercel | Hobby (免费) → Pro ($20) | ¥0 ~ ¥140 |
| Supabase | Free → Pro ($25) | ¥0 ~ ¥175 |
| Upstash Redis | Free (10K req/day) | ¥0 |
| 通义万相 API | 按量计费 | ~¥200（预估 5000 次调用） |
| 可灵 AI API | 按量计费 | ~¥300（预估 1000 次调用） |
| 通义千问 API | 按量计费 | ~¥50（预估 50 万 token） |
| 域名 | .com | ~¥70/年 |
| **初期月总成本** | | **~¥550 ~ ¥900** |

---

## 9. 接口定义

### 9.1 汉字可视化接口

```typescript
// POST /api/char/visualize
interface VisualizeRequest {
  character: string;        // 汉字，如 "龙"
  type: 'image' | 'video'; // 生成类型
  style?: string;           // 风格: "cartoon" | "ink" | "3d" (默认 cartoon)
}

interface VisualizeResponse {
  character: string;
  type: 'image' | 'video';
  url: string;              // 生成结果 URL
  cached: boolean;          // 是否命中缓存
  explanation: string;      // AI 生成的汉字讲解
}

// GET /api/char/info?char=龙
interface CharInfoResponse {
  character: string;
  pinyin: string;           // "lóng"
  strokes: number;          // 笔画数
  radical: string;          // 偏旁部首
  structure: string;        // 结构（左右/上下/独体等）
  strokeOrder: number[];    // 笔顺数据 (hanzi-writer 格式)
  meanings: string[];       // 释义列表
  examples: string[];       // 例词
}
```

### 9.2 语言转换接口

```typescript
// POST /api/translate
interface TranslateRequest {
  text: string;             // 手语式文本
  context?: string;         // 可选上下文（提高准确度）
}

interface TranslateResponse {
  original: string;         // 原文
  translated: string;       // 书面语译文
  confidence: number;       // 置信度 0-1
  diff: DiffSegment[];      // 差异对比数据（前端高亮用）
}

interface DiffSegment {
  type: 'keep' | 'add' | 'remove' | 'modify';
  original?: string;
  translated?: string;
}
```

### 9.3 识字库接口

```typescript
// GET    /api/wordbook          → 获取用户所有识字库
// POST   /api/wordbook          → 创建识字库
// GET    /api/wordbook/:id      → 获取识字库详情（含条目）
// PUT    /api/wordbook/:id      → 更新识字库信息
// DELETE /api/wordbook/:id      → 删除识字库

// POST   /api/wordbook/:id/items     → 添加汉字到识字库
// PUT    /api/wordbook/:id/items/:itemId  → 更新掌握程度
// DELETE /api/wordbook/:id/items/:itemId  → 移除汉字

// GET    /api/wordbook/:id/review    → 获取今日待复习汉字列表
```

### 9.4 用户与学习接口

```typescript
// GET  /api/user/profile       → 获取用户资料
// PUT  /api/user/profile       → 更新用户资料
// GET  /api/user/progress      → 获取学习进度统计
// GET  /api/user/history       → 获取学习历史记录

interface ProgressResponse {
  todayLearned: number;     // 今日学习数
  totalMastered: number;    // 累计掌握数
  streak: number;           // 连续学习天数
  weeklyStats: number[];    // 近 7 天每日学习数
}
```

---

## 10. 快速开发工具链

| 工具 | 用途 | 效率提升 |
|------|------|---------|
| **Cursor / VS Code** | IDE | AI 辅助编码 |
| **Prisma Studio** | 数据库可视化管理 | 免写 SQL |
| **Supabase Dashboard** | BaaS 管理面板 | 免搭管理后台 |
| **Thunder Client / Bruno** | API 测试 | 快速接口调试 |
| **Vercel Preview** | PR 预览环境 | 自动部署预览 |
| **pnpm** | 包管理 | 安装速度快 3x |
| **Turborepo** | Monorepo（如需） | 预留扩展 |
| **ESLint + Prettier** | 代码规范 | 自动格式化 |
| **Husky + lint-staged** | Git Hooks | 提交前自动检查 |

---

## 11. 已知权衡

| 权衡点 | 选择 | 牺牲 | 理由 |
|--------|------|------|------|
| **自建模型 vs API 调用** | API 调用 | 无法定制模型、依赖第三方可用性 | 省去数月模型训练时间，MVP 阶段够用 |
| **微服务 vs 单体** | Next.js 单体 | 无法独立扩展单个服务 | 团队小、功能少、单体足够 |
| **自建 Auth vs BaaS** | Supabase Auth | 定制灵活度低 | 省 1 周开发时间、安全性有保障 |
| **PostgreSQL vs MongoDB** | PostgreSQL | 灵活 Schema 变更不如 Mongo 快 | Supabase 内置、Prisma 支持好、关系型数据更适合 |
| **SSR vs CSR** | 混合（App Router） | 学习成本略高于纯 CSR | SEO 友好、首屏快、长期收益大 |
| **Redis vs 内存缓存** | Upstash Redis | 多一个外部依赖 | Serverless 环境无状态，必须外部缓存 |
| **生图质量 vs 速度** | 优先速度 | 首次生图可能不够精美 | 缓存后续请求、后续可换更好模型 |
| **视频生成 MVP 阶段延后** | 仅 MVP-2 | 首版无视频 | 视频 API 成本高、生成慢、非核心体验 |

---

## 12. 技术债务清单

| # | 债务项 | 风险等级 | 预计偿还时间 | 偿还方案 |
|---|--------|---------|-------------|---------|
| 1 | AI API 无降级策略 | **高** | v1.5 | 增加备选 API + 本地缓存兜底 |
| 2 | 无单元测试 | 中 | v1.5 | 补充 Vitest 单元测试 |
| 3 | 无 E2E 测试 | 中 | v2.0 | 补充 Playwright E2E |
| 4 | 未做国际化 | 低 | v2.0+ | 按需引入 next-intl |
| 5 | 无 API 限流精细策略 | **高** | v1.5 | 按用户/IP 细粒度限流 |
| 6 | 日志体系简陋 | 中 | v1.5 | 接入 Sentry 或 Axiom |
| 7 | 无数据库备份策略 | **高** | v1.0 上线前 | Supabase 自动备份 + 定期导出 |
| 8 | Prompt 未版本化管理 | 中 | v1.5 | 建立 Prompt 版本管理系统 |
| 9 | 无 A/B 测试能力 | 低 | v2.0 | 引入 Vercel Feature Flags |
| 10 | 移动端适配不充分 | 中 | v1.5 | 响应式优化 + PWA |

---

## 13. 项目目录结构（建议）

```
zijian/
├── prisma/
│   └── schema.prisma          # 数据库 Schema
├── public/
│   └── fonts/                 # 汉字相关字体
├── src/
│   ├── app/                   # Next.js App Router
│   │   ├── (auth)/            # 认证相关页面组
│   │   │   ├── login/
│   │   │   └── register/
│   │   ├── (main)/            # 主功能页面组
│   │   │   ├── learn/         # 汉字学习
│   │   │   ├── translate/     # 语言转换
│   │   │   ├── wordbook/      # 识字库
│   │   │   └── dashboard/     # 学习仪表盘
│   │   ├── api/               # API Routes
│   │   │   ├── char/
│   │   │   ├── translate/
│   │   │   ├── wordbook/
│   │   │   └── user/
│   │   ├── layout.tsx
│   │   └── page.tsx
│   ├── components/            # 共享组件
│   │   ├── ui/                # shadcn/ui 组件
│   │   ├── char-card.tsx      # 汉字卡片
│   │   ├── stroke-player.tsx  # 笔顺播放器
│   │   └── translate-box.tsx  # 翻译输入框
│   ├── lib/                   # 工具库
│   │   ├── supabase/          # Supabase 客户端
│   │   ├── ai/                # AI API 封装
│   │   │   ├── qwen.ts        # 通义千问
│   │   │   ├── wanx.ts        # 通义万相
│   │   │   └── kling.ts       # 可灵AI
│   │   ├── prisma.ts          # Prisma 客户端
│   │   ├── redis.ts           # Upstash Redis
│   │   └── utils.ts           # 通用工具
│   ├── hooks/                 # 自定义 Hooks
│   ├── stores/                # Zustand 状态
│   └── types/                 # TypeScript 类型
├── .env.local                 # 环境变量
├── next.config.ts
├── tailwind.config.ts
├── tsconfig.json
└── package.json
```

---

## 14. 风险与缓解

| 风险 | 概率 | 影响 | 缓解措施 |
|------|------|------|---------|
| AI API 服务中断 | 中 | 高 | 配置备选 API（DeepSeek/智谱）、本地缓存兜底 |
| AI 生图效果不佳 | 中 | 中 | Prompt 迭代优化、多模型 A/B 对比、人工审核 |
| Supabase 免费额度用尽 | 低 | 中 | 监控用量、按需升级 Pro |
| 手语式→书面语转换准确率低 | 高 | 高 | 积累训练数据、few-shot 持续优化、用户反馈纠错 |
| Vercel 冷启动延迟 | 低 | 低 | 热门接口 Keep-Alive、Edge Runtime |

---

> **总结**：这个方案的核心思路是 **"用钱换时间"** —— 把所有非核心能力外包给成熟的第三方服务（Supabase 管认证和数据库、通义系列管 AI、Vercel 管部署），团队只专注写业务逻辑和用户体验。预计 **2 人团队 4 周可上线 MVP-1**，月运营成本控制在 **¥1000 以内**。先跑起来、先拿到用户反馈，再决定优化方向。
