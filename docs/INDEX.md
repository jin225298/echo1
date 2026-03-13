# 字见 (ZiJian) 项目文档索引

## 项目概述

**项目名称**：字见 - AI驱动的聋哑人识字辅助系统
**创建日期**：2026-03-13
**当前状态**：P0基础层已完成，P1核心功能开发中
**包管理器**：pnpm

---

## 文档目录结构

```
docs/
├── prd/                    # 产品需求文档
│   └── PRD_v1.md          # 产品需求文档 v1.1（含ESP32-S3功能）
│
├── arch/                   # 架构设计文档
│   ├── ARCH_DESIGN_v1.md  # 性能派架构方案
│   ├── ARCH_DESIGN_v2.md  # 安全派架构方案
│   ├── ARCH_DESIGN_v3.md  # 快速派架构方案
│   └── Evolved_ARCH.md    # 最终演化版架构（整合方案）
│
├── debate/                 # 辩论记录
│   └── DEBATE_RECORD.md   # 三轮红蓝对抗辩论记录
│
├── validation/             # 验证文档
│   └── PSEUDO_CODE_REVIEW.md  # 伪代码预演报告
│
├── hardware/               # 硬件集成文档
│   └── ESP32_S3_SPEC.md   # ESP32-S3视觉识别模块集成规格
│
├── agents/                 # Agent输出存档
│   ├── product-manager/   # 产品经理输出
│   ├── architect-a/       # 性能架构师输出
│   ├── architect-b/       # 安全架构师输出
│   ├── architect-c/       # 快速架构师输出
│   ├── critical-reviewer/ # 批判审核员输出
│   ├── synthesizer/       # 整合者输出
│   ├── senior-developer/  # 高级程序员输出
│   ├── database-developer/# 数据库程序员输出
│   ├── backend-developer/ # 后端程序员输出
│   ├── ai-developer/      # AI程序员输出
│   ├── frontend-developer/# 前端程序员输出（待完成）
│   ├── code-reviewer/     # 代码审查员输出（待完成）
│   └── product-tester/    # 产品测试员输出（待完成）
│
├── tasks/                  # 任务分发文档
│
├── changes/                # 变更记录
│   └── CHANGELOG.md       # 变更日志
│
├── STORAGE_SPEC.md         # 文档存储规范
└── INDEX.md               # 本文件
```

---

## 文档详情

### 1. 产品需求文档

| 文件 | 路径 | 说明 |
|------|------|------|
| PRD_v1.md | `docs/prd/PRD_v1.md` | 完整产品需求文档v1.1，包含5个功能模块 |

**模块列表**：
- 模块一：汉字可视化系统（生图/生视频）
- 模块二：语言转换系统（手语式→标准书面语）
- 模块三：用户认证系统
- 模块四：个性化识字库
- 模块五：ESP32-S3实物识字系统（v1.1新增）

---

### 2. 架构设计文档

| 文件 | 路径 | 架构师 | 核心特点 |
|------|------|--------|---------|
| ARCH_DESIGN_v1.md | `docs/arch/ARCH_DESIGN_v1.md` | 性能派 | Rust + Redis + NATS，极致性能 |
| ARCH_DESIGN_v2.md | `docs/arch/ARCH_DESIGN_v2.md` | 安全派 | 多层安全防护，容错机制 |
| ARCH_DESIGN_v3.md | `docs/arch/ARCH_DESIGN_v3.md` | 快速派 | Next.js + Supabase，快速交付 |
| Evolved_ARCH.md | `docs/arch/Evolved_ARCH.md` | 整合者 | 最终演化版，杂交+变异 |

---

### 3. Agent输出记录

| Agent | 输出文件 | 状态 |
|-------|---------|------|
| product-manager | `docs/agents/product-manager/20260313_PRD_OUTPUT.md` | ✅ 完成 |
| architect-a | `docs/agents/architect-a/20260313_ARCH_V1_OUTPUT.md` | ✅ 完成 |
| architect-b | `docs/agents/architect-b/20260313_ARCH_V2_OUTPUT.md` | ✅ 完成 |
| architect-c | `docs/agents/architect-c/20260313_ARCH_V3_OUTPUT.md` | ✅ 完成 |
| critical-reviewer | `docs/agents/critical-reviewer/20260313_DEBATE_OUTPUT.md` | ✅ 完成 |
| synthesizer | `docs/agents/synthesizer/20260313_EVOLVED_ARCH_OUTPUT.md` | ✅ 完成 |
| senior-developer | `docs/agents/senior-developer/20260313_VALIDATION_OUTPUT.md` | ✅ 完成 |
| database-developer | `docs/agents/database-developer/20260313_SCHEMA_OUTPUT.md` | ✅ 完成 |
| backend-developer | `docs/agents/backend-developer/20260313_BACKEND_OUTPUT.md` | ✅ 完成 |
| ai-developer | `docs/agents/ai-developer/20260313_AI_DISPATCHER_OUTPUT.md` | ✅ 完成 |
| frontend-developer | - | ⏳ 进行中 |
| code-reviewer | - | ⏳ 待开始 |
| product-tester | - | ⏳ 待开始 |

---

### 4. 开发进度

#### P0 基础层 ✅ 已完成

| 任务ID | 类型 | 描述 | 状态 |
|--------|------|------|------|
| TASK-DB-001 | 数据库 | Schema设计与迁移 | ✅ 完成 |
| TASK-BE-001 | 后端 | 项目骨架初始化 | ✅ 完成 |
| TASK-BE-003 | 后端 | 中间件体系 | ✅ 完成 |
| TASK-BE-004 | 后端 | 异常处理框架 | ✅ 完成 |
| TASK-BE-006 | 后端 | 认证模块API | ✅ 完成 |
| TASK-BE-008 | 后端 | 汉字可视化服务层 | ✅ 完成 |
| TASK-AI-001 | AI | AI调度器与熔断器 | ✅ 完成 |

#### P1 核心功能 ⏳ 进行中

| 任务ID | 类型 | 描述 | 状态 |
|--------|------|------|------|
| TASK-FE-003 | 前端 | 汉字学习页面 | ⏳ 进行中 |
| TASK-BE-009 | 后端 | 语言转换服务层 | ⏳ 待开始 |
| TASK-BE-010 | 后端 | 识字库服务层 | ⏳ 待开始 |
| TASK-AI-002 | AI | 汉字生图集成 | ⏳ 待开始 |
| TASK-AI-003 | AI | 语言转换集成 | ⏳ 待开始 |

---

## 技术栈确认

| 层级 | 技术选型 |
|------|---------|
| 全栈框架 | Next.js 15 (App Router) |
| UI组件 | shadcn/ui + Tailwind CSS |
| BaaS | Supabase (Auth + DB + Storage) |
| ORM | Prisma |
| 缓存 | Upstash Redis |
| 任务队列 | Trigger.dev |
| 实时推送 | Supabase Realtime |
| 文生图 | 通义万相 |
| 文生视频 | 可灵AI |
| LLM | 通义千问 |
| 内容审核 | 阿里云内容安全 |
| 部署 | Vercel |
| 包管理 | pnpm |

---

## 下一步行动

1. ~~用户确认架构方案~~ → ✅ 已确认
2. ~~P0基础层开发~~ → ✅ 已完成
3. **P1核心功能开发** → ⏳ 进行中
4. 代码审查 → 待完成
5. 产品测试 → 待完成

---

> **最后更新**：2026-03-13
> **文档版本**：v1.1
