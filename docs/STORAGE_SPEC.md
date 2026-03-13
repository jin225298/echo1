# 文档存储规范

## 概述

本文档定义了"字见"项目中所有Agent输出和沟通内容的存储规范，确保后续可访问性和人工可检查性。

---

## 目录结构

```
docs/
├── prd/                        # 产品需求文档
│   ├── PRD_v1.md              # 最新版PRD
│   └── history/               # 历史版本归档
│
├── arch/                       # 架构设计文档
│   ├── ARCH_DESIGN_v1.md      # 性能派架构方案
│   ├── ARCH_DESIGN_v2.md      # 安全派架构方案
│   ├── ARCH_DESIGN_v3.md      # 快速派架构方案
│   ├── Evolved_ARCH.md        # 最终演化版架构
│   └── decisions/             # 架构决策记录(ADR)
│
├── debate/                     # 辩论与审查记录
│   └── DEBATE_RECORD.md       # 红蓝对抗辩论记录
│
├── validation/                 # 验证文档
│   └── PSEUDO_CODE_REVIEW.md  # 伪代码预演报告
│
├── hardware/                   # 硬件集成文档
│   └── ESP32_S3_SPEC.md       # ESP32-S3规格
│
├── tasks/                      # 任务分发记录
│   ├── TASK-DB-001.md         # 数据库任务单
│   ├── TASK-BE-001.md         # 后端任务单
│   ├── TASK-AI-001.md         # AI任务单
│   └── ...                    # 其他任务单
│
├── agents/                     # Agent输出存档
│   ├── product-manager/       # 产品经理输出
│   ├── architect-a/           # 性能架构师输出
│   ├── architect-b/           # 安全架构师输出
│   ├── architect-c/           # 快速架构师输出
│   ├── critical-reviewer/     # 批判审核员输出
│   ├── synthesizer/           # 整合者输出
│   ├── senior-developer/      # 高级程序员输出
│   ├── database-developer/    # 数据库程序员输出
│   ├── backend-developer/     # 后端程序员输出
│   ├── frontend-developer/    # 前端程序员输出
│   ├── ai-developer/          # AI程序员输出
│   ├── code-reviewer/         # 代码审查员输出
│   └── product-tester/        # 产品测试员输出
│
├── meetings/                   # 会议与沟通记录
│   └── YYYY-MM-DD_topic.md    # 按日期命名
│
├── changes/                    # 变更记录
│   └── CHANGELOG.md           # 变更日志
│
└── INDEX.md                    # 文档索引
```

---

## 命名规范

### 文件命名

| 类型 | 格式 | 示例 |
|------|------|------|
| PRD | `PRD_v{major}.{minor}.md` | `PRD_v1.1.md` |
| 架构方案 | `ARCH_DESIGN_v{n}.md` | `ARCH_DESIGN_v1.md` |
| 任务单 | `TASK-{TYPE}-{seq}.md` | `TASK-BE-001.md` |
| 会议记录 | `{YYYY}-{MM}-{DD}_{topic}.md` | `2026-03-13_架构评审.md` |
| Agent输出 | `{timestamp}_{task}.md` | `20260313_schema设计.md` |

### 版本控制

- 每次重大更新递增版本号
- 历史版本移至 `history/` 目录
- 变更内容记录在 `CHANGELOG.md`

---

## Agent输出存储规范

### 存储时机

1. **任务开始时**：创建任务单文件
2. **任务进行中**：记录关键决策和思考过程
3. **任务完成时**：保存完整输出和验收结果

### 存储内容

每个Agent输出文件应包含：

```markdown
# {任务名称}

## 元信息
- Agent: {agent名称}
- 任务ID: {TASK-XXX-NNN}
- 开始时间: {ISO 8601}
- 完成时间: {ISO 8601}
- 状态: {进行中|已完成|已阻塞}

## 输入
{接收到的任务描述和上下文}

## 思考过程
{决策过程、方案选择理由}

## 输出
{最终交付物}

## 验收
- [ ] 验收项1
- [ ] 验收项2

## 备注
{其他需要记录的信息}
```

---

## 变更日志格式

```markdown
# 变更日志

## [v1.1.0] - 2026-03-13

### 新增
- ESP32-S3实物识字功能模块

### 变更
- 包管理器从npm改为pnpm

### 修复
- 修复XXX问题

### 移除
- 移除XXX功能
```

---

## 人工审查指南

### 审查清单

1. **PRD审查**
   - [ ] 需求是否完整
   - [ ] 用户故事是否清晰
   - [ ] 验收标准是否可测试

2. **架构审查**
   - [ ] 技术选型是否合理
   - [ ] 是否有明确的失败标准
   - [ ] 是否考虑了退出机制

3. **代码审查**（六维度）
   - [ ] 冗余性
   - [ ] 安全性
   - [ ] 合理性
   - [ ] 文档合规性
   - [ ] 可维护性
   - [ ] 性能

4. **测试审查**
   - [ ] 功能完整性
   - [ ] 边界测试
   - [ ] 集成测试

---

## 文档维护责任

| 角色 | 职责 |
|------|------|
| 产品经理 | 维护PRD、用户故事 |
| 架构师 | 维护架构文档、ADR |
| 高级程序员 | 维护任务单、进度跟踪 |
| 代码审查员 | 维护代码审查记录 |
| 所有Agent | 保存自己的输出到对应目录 |

---

> **最后更新**: 2026-03-13
> **维护者**: 项目团队
