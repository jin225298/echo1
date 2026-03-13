# 后端程序员输出

## 元信息
- Agent: backend-developer
- 任务ID: TASK-BE-001, TASK-BE-006, TASK-BE-008
- 开始时间: 2026-03-13T16:00:00+08:00
- 完成时间: 2026-03-13T20:00:00+08:00
- 状态: 已完成

## 输入
1. 初始化Next.js项目骨架
2. 实现用户认证模块
3. 实现汉字可视化服务层

## 思考过程

### 项目结构设计
- App Router模式
- API版本化（/api/v1/）
- 服务层分离
- 反锁定层适配器

### 认证安全设计
- 手机号字段级AES-256-CBC加密
- 验证码失败5次锁定30分钟
- RefreshToken存储SHA-256哈希
- JWT Token Rotation机制

## 输出

### TASK-BE-001: 项目骨架

| 文件 | 说明 |
|------|------|
| `package.json` | 依赖配置（pnpm管理） |
| `tsconfig.json` | TypeScript配置 |
| `tailwind.config.ts` | Tailwind配置 |
| `next.config.js` | Next.js配置 |
| `src/lib/prisma.ts` | Prisma客户端单例 |
| `src/lib/redis.ts` | Redis客户端+限流器 |
| `src/lib/utils.ts` | 工具函数 |
| `src/types/index.ts` | 类型定义 |
| `src/server/middleware/*` | 中间件体系 |

### TASK-BE-006: 认证模块

| API | 说明 |
|-----|------|
| POST /api/v1/auth/sms-code | 发送验证码 |
| POST /api/v1/auth/login | 登录 |
| POST /api/v1/auth/refresh | 刷新Token |
| POST /api/v1/auth/logout | 登出 |
| GET /api/v1/auth/me | 获取用户信息 |

### TASK-BE-008: 可视化服务

| API | 说明 |
|-----|------|
| GET /api/v1/chars/:char | 获取汉字详情 |
| POST /api/v1/chars/:char/visualize | 请求生成 |
| GET /api/v1/tasks/:taskId | 查询任务状态 |

### 三级缓存实现
```
L1: 进程内LRU (max=500)
    ↓ miss
L2: Upstash Redis (TTL=30天)
    ↓ miss
L3: PostgreSQL visual_contents
    ↓ miss
入队异步任务
```

## 验收
- [x] 项目可通过pnpm dev启动
- [x] TypeScript编译无错误
- [x] 认证API可通过测试
- [x] 三级缓存逻辑正确
- [x] Realtime推送正常

## 备注
- 包管理器已改为pnpm
- 需配置环境变量后运行
