# 变更日志

所有重要的项目变更都将记录在此文件中。

格式基于 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.0.0/)，
版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)。

---

## [v0.2.0] - 2026-03-13

### 新增

#### 前端页面
- 汉字学习页面 `/learn` - 搜索、笔画动画、可视化展示
- 语言转换页面 `/convert` - 手语式转标准书面语
- 识字库页面 `/wordbooks` - 列表、详情、闪卡复习
- ESP32-S3实物识字页面 `/scan` - 摄像头连接、实时识别

#### 后端服务
- 语言转换服务 - Few-shot Prompt、缓存、降级
- 识字库服务 - SM-2算法、分页、统计
- 识别API - 物体识别接口（Mock实现）

#### 组件
- CharCard/CharSearch/StrokePlayer - 汉字学习组件
- ConvertInput/ConvertResult - 语言转换组件
- FlashCard/ProgressStats - 闪卡复习组件
- CameraConnect/CameraStream - 摄像头组件

### 变更
- 完善前端无障碍支持
- 统一API响应格式

### 代码审查结果
- 综合评分: 7.0/10
- 发现17个问题（4致命、4高危、5中危、4低危）
- 主要问题：安全相关，需优先修复

---

## [v0.1.0] - 2026-03-13

### 新增

#### 项目初始化
- 创建项目目录结构
- 配置pnpm作为包管理器
- 初始化Next.js 15项目骨架

#### 数据库
- 完成9张核心表的Schema设计
- 实现RLS行级安全策略
- 创建高级索引（部分索引、覆盖索引）

#### 后端API
- 用户认证模块（登录/登出/刷新Token/获取用户信息）
- 汉字可视化服务层（三级缓存、任务队列）
- 中间件体系（JWT验证/RBAC/限流/错误处理）

#### AI服务
- AI调度器实现（主备切换、熔断降级）
- 熔断器实现（closed/open/half-open状态机）
- Prompt模板版本化管理
- 多Provider支持（通义千问/DeepSeek/通义万相/智谱CogView/阿里云内容安全）

#### 文档
- PRD产品需求文档 v1.1
- 三个架构方案文档
- 最终演化版架构文档
- 红蓝对抗辩论记录
- 伪代码预演报告
- ESP32-S3硬件集成规格
- 文档存储规范
- 所有Agent输出记录

#### 硬件集成
- ESP32-S3视觉识别模块规格定义
- 实物识字功能需求（摄像头识别→汉字显示）

### 变更

- 包管理器从npm改为pnpm
- WebSocket方案改为Supabase Realtime
- BullMQ改为Trigger.dev（待实现）

### 技术栈确认

| 层级 | 技术 |
|------|------|
| 前端 | Next.js 15 + shadcn/ui + Tailwind CSS |
| 后端 | Next.js API Routes + Prisma |
| 数据库 | Supabase (PostgreSQL + RLS) |
| 缓存 | Upstash Redis |
| 任务队列 | Trigger.dev |
| 实时推送 | Supabase Realtime |
| AI | 通义万相 + 可灵AI + 通义千问 |
| 部署 | Vercel |

---

## 待发布

### [v0.3.0] - 计划中

#### 安全修复
- [ ] 手机号加密使用随机IV
- [ ] JWT密钥强度验证
- [ ] JWT算法校验
- [ ] CSRF保护

#### 功能完善
- [ ] 内容审核集成
- [ ] 真实OCR服务接入
- [ ] 性能监控

---

> **维护者**: 项目团队
> **最后更新**: 2026-03-13
