# 架构设计 v2 - 安全稳健方案

> **架构师B（稳健派）** | "字见"聋哑人识字辅助系统
>
> 设计哲学：**墨菲定律永远生效——任何可能出错的地方都会出错。**
>
> 本系统服务于聋哑群体（含未成年人），安全与稳定是不可妥协的底线。

---

## 1. 核心设计理念

### 1.1 六大安全原则

| 原则 | 说明 | 在本项目中的体现 |
|------|------|------------------|
| **最小权限** | 每个模块仅获得完成任务所需的最少权限 | API Key 按功能隔离，数据库用户按读写分离 |
| **纵深防御** | 不依赖任何单一安全措施 | 网关→服务→数据库三层校验 |
| **故障安全** | 故障时系统进入安全状态而非开放状态 | AI 服务不可用时展示预缓存内容，而非跳过审核 |
| **零信任** | 不信任任何输入，包括内部服务间调用 | 所有接口均做参数校验，服务间通信带签名 |
| **数据最小化** | 只收集业务必需的最少数据 | 不采集定位、通讯录等无关数据 |
| **可审计性** | 所有关键操作留痕 | 全链路追踪 + 审计日志不可篡改 |

### 1.2 特殊群体保护承诺

本系统用户群体的特殊性要求我们做到：

- **儿童保护**：严格遵守《儿童个人信息网络保护规定》，14岁以下用户需监护人同意
- **无障碍安全**：安全提示不能仅依赖声音，必须有视觉反馈
- **内容安全**：AI 生成内容必须经过审核，确保适合所有年龄段
- **容错友好**：系统出错时的提示必须简洁、善意、可理解

---

## 2. 系统架构图（含安全边界）

```
                            ┌─────────────────────────────┐
                            │        安全边界 0            │
                            │   CDN + WAF (DDoS 防护)     │
                            │   ┌─────────────────────┐   │
                            │   │ Cloudflare / 阿里云  │   │
                            │   │ - DDoS 缓解         │   │
                            │   │ - Bot 检测          │   │
                            │   │ - TLS 终止          │   │
                            │   └──────────┬──────────┘   │
                            └──────────────┼──────────────┘
                                           │ HTTPS Only
                            ┌──────────────┼──────────────┐
                            │        安全边界 1            │
                            │      API 网关层              │
                            │  ┌───────────┴───────────┐  │
                            │  │     API Gateway        │  │
                            │  │  ┌─────────────────┐   │  │
                            │  │  │ [熔断] Rate      │   │  │
                            │  │  │  Limiter         │   │  │
                            │  │  ├─────────────────┤   │  │
                            │  │  │ [校验] JWT       │   │  │
                            │  │  │  Validator       │   │  │
                            │  │  ├─────────────────┤   │  │
                            │  │  │ [过滤] Input     │   │  │
                            │  │  │  Sanitizer       │   │  │
                            │  │  ├─────────────────┤   │  │
                            │  │  │ [追踪] Request   │   │  │
                            │  │  │  Logger          │   │  │
                            │  │  ├─────────────────┤   │  │
                            │  │  │ [防护] CSRF      │   │  │
                            │  │  │  Token Check     │   │  │
                            │  │  └─────────────────┘   │  │
                            │  └───────────┬───────────┘  │
                            └──────────────┼──────────────┘
                                           │ 内部通信 (mTLS)
                  ┌────────────────────────┼────────────────────────┐
                  │                  安全边界 2                      │
                  │               应用服务层                         │
                  │                                                 │
    ┌─────────────┼─────────────┬─────────────┬─────────────┐      │
    │             │             │             │             │      │
    v             v             v             v             v      │
┌────────┐  ┌────────┐  ┌────────┐  ┌────────┐  ┌────────┐│      │
│ 认证   │  │ 汉字   │  │ 语言   │  │ 识字库 │  │ 内容   ││      │
│ 服务   │  │ 可视化 │  │ 转换   │  │ 服务   │  │ 审核   ││      │
│        │  │ 服务   │  │ 服务   │  │        │  │ 服务   ││      │
│[熔断]  │  │[熔断]  │  │[熔断]  │  │[熔断]  │  │[熔断]  ││      │
│[重试]  │  │[降级]  │  │[降级]  │  │[重试]  │  │[超时]  ││      │
│[限流]  │  │[缓存]  │  │[缓存]  │  │[限流]  │  │[限流]  ││      │
└───┬────┘  └───┬────┘  └───┬────┘  └───┬────┘  └───┬────┘│      │
    │           │           │           │           │     │      │
    │     ┌─────┴───────────┴───────┐   │           │     │      │
    │     │   AI 调度器 (带熔断)    │   │           │     │      │
    │     │  ┌──────┐  ┌──────┐    │   │           │     │      │
    │     │  │主模型│  │备用  │    │   │           │     │      │
    │     │  │      │→ │模型  │    │   │           │     │      │
    │     │  └──────┘  └──────┘    │   │           │     │      │
    │     │  [超时30s] [自动切换]   │   │           │     │      │
    │     └────────────┬───────────┘   │           │     │      │
    │                  │               │           │     │      │
    └──────────┬───────┴───────────────┘           │     │      │
               │                                   │     │      │
               │                  安全边界 3        │     │      │
               │               ┌───────────────────┴─┐   │      │
               │               │    数据访问层 (DAL)  │   │      │
               │               │  ┌───────────────┐   │   │      │
               │               │  │ ORM 防注入     │   │   │      │
               │               │  │ 参数化查询     │   │   │      │
               │               │  │ 字段级加密     │   │   │      │
               │               │  │ 读写分离      │   │   │      │
               │               │  └───────┬───────┘   │   │      │
               │               └──────────┼───────────┘   │      │
               │                          │               │      │
               │            ┌─────────────┼───────────┐   │      │
               │            │       安全边界 4         │   │      │
               │            │      数据存储层          │   │      │
               │            │                         │   │      │
               │            │  ┌──────┐  ┌──────┐    │   │      │
               │            │  │ 主库 │→ │ 从库 │    │   │      │
               │            │  │(写入)│  │(只读)│    │   │      │
               │            │  └──────┘  └──────┘    │   │      │
               │            │  ┌──────┐  ┌──────┐    │   │      │
               │            │  │Redis │  │ OSS  │    │   │      │
               │            │  │缓存  │  │文件  │    │   │      │
               │            │  └──────┘  └──────┘    │   │      │
               │            │  ┌──────────────────┐  │   │      │
               │            │  │ 审计日志(只追加) │  │   │      │
               │            │  │ Append-Only Log  │  │   │      │
               │            │  └──────────────────┘  │   │      │
               │            └─────────────────────────┘   │      │
               │                                          │      │
               └──────────────────────────────────────────┘      │
                                                                 │
                  └─────────────────────────────────────────────┘

图例:
  [熔断] = Circuit Breaker    [降级] = Graceful Degradation
  [重试] = Retry with Backoff  [缓存] = Cache Fallback
  [限流] = Rate Limiting       [超时] = Timeout Control
  ────→  = 数据流向            ═════  = 安全边界
```

---

## 3. 关键技术选型

### 3.1 核心技术栈

| 组件 | 选型 | 版本要求 | 理由（安全角度） |
|------|------|---------|------------------|
| **前端框架** | Next.js (App Router) | >=14 LTS | 内置 XSS 防护、CSP 支持、SSR 减少客户端攻击面 |
| **前端 UI** | shadcn/ui + Tailwind CSS | 最新稳定版 | 无外部运行时依赖，减少供应链攻击风险 |
| **后端框架** | Next.js API Routes + tRPC | 最新稳定版 | 类型安全的端到端通信，编译期阻止类型错误 |
| **运行时** | Node.js | >=20 LTS | LTS 版本有长期安全补丁支持 |
| **数据库** | PostgreSQL | >=16 | 行级安全策略(RLS)、字段级加密、成熟的审计机制 |
| **ORM** | Prisma | >=5 | 参数化查询（天然防 SQL 注入）、类型安全 |
| **认证** | NextAuth.js (Auth.js v5) | >=5 | 成熟的认证库，内置 CSRF 防护、会话管理 |
| **缓存** | Redis (Upstash) | >=7 | 内存隔离、TLS 加密连接、ACL 权限控制 |
| **对象存储** | 阿里云 OSS / AWS S3 | - | 服务端加密(SSE)、访问策略精细控制、防盗链 |
| **AI 生图** | 通义万相 / DALL-E 3 | - | 国内合规、内置内容安全过滤 |
| **AI 生视频** | 通义万相视频 / 可灵 | - | 国内合规、支持内容审核回调 |
| **AI 语言模型** | 通义千问 / DeepSeek | - | 支持内容安全标记、国内数据合规 |
| **内容审核** | 阿里云内容安全 | - | 实时审核、支持图文视频、儿童保护策略 |
| **日志监控** | Pino + Sentry | - | 结构化日志、实时错误追踪、性能监控 |
| **部署平台** | Vercel + 阿里云 | - | 边缘部署、自动 HTTPS、DDoS 防护 |

### 3.2 选型不可妥协项

以下选型决策是安全底线，**不可为了性能或开发效率而替换**：

1. **ORM 不可换成裸 SQL** —— 参数化查询是防注入的第一道防线
2. **认证库不可自研** —— 密码学实现极易出错，必须使用成熟方案
3. **AI 输出必须经过内容审核** —— 不可跳过，即使影响响应速度
4. **HTTPS 不可降级** —— 所有传输必须加密，包括内部服务间通信
5. **审计日志不可关闭** —— 即使在开发环境也必须保留

---

## 4. 安全防护体系（四层纵深防御）

### 4.1 第一层：输入验证层

```
用户输入 → [前端校验] → [网关校验] → [服务校验] → [数据库约束]
              ↓              ↓            ↓              ↓
          即时反馈        恶意拦截     业务规则       最后兜底
```

#### 输入验证规则清单

| 输入类型 | 验证规则 | 拒绝策略 |
|---------|---------|---------|
| 用户名 | 2-20字符，仅允许中文/字母/数字/下划线 | 返回具体错误提示 |
| 密码 | 8-64字符，至少含大小写+数字 | 返回强度提示 |
| 手语文本输入 | 最大 500 字符，过滤 HTML/JS 标签 | 静默过滤危险字符 |
| 汉字查询 | 仅允许单个有效 Unicode 汉字（CJK 区段） | 返回"请输入有效汉字" |
| 文件上传 | 仅 PNG/JPG/GIF，≤5MB，Magic Number 校验 | 拒绝并提示格式要求 |
| URL 参数 | 白名单校验，禁止路径穿越 | 返回 400 |
| JSON Body | Schema 校验（zod），禁止额外字段 | 返回 422 + 字段错误详情 |

#### XSS 防护矩阵

| 防护层 | 措施 | 说明 |
|--------|------|------|
| 框架层 | React 自动转义 | JSX 默认对所有插值做 HTML 转义 |
| 网关层 | Content-Security-Policy | 严格 CSP，禁止 inline script |
| 存储层 | 入库前清洗 | DOMPurify 清洗所有用户输入 |
| 输出层 | 上下文转义 | 根据输出位置（HTML/JS/URL）做对应转义 |
| Cookie | HttpOnly + Secure + SameSite=Strict | 防止 JS 读取会话 Cookie |

#### CSP 策略（严格模式）

```
Content-Security-Policy:
  default-src 'self';
  script-src 'self' 'nonce-{random}';
  style-src 'self' 'unsafe-inline';
  img-src 'self' blob: data: https://*.aliyuncs.com;
  media-src 'self' blob: https://*.aliyuncs.com;
  connect-src 'self' https://api.*.aliyuncs.com;
  frame-ancestors 'none';
  base-uri 'self';
  form-action 'self';
```

### 4.2 第二层：权限控制层

#### RBAC 角色模型

```
┌────────────────────────────────────────────────────────────┐
│                     角色层级结构                              │
├────────────────────────────────────────────────────────────┤
│                                                            │
│  超级管理员 (SUPER_ADMIN)                                   │
│    ├── 系统管理员 (ADMIN)                                    │
│    │     ├── 内容审核员 (MODERATOR)                          │
│    │     └── 客服人员 (SUPPORT)                              │
│    │                                                       │
│    ├── 教师 (TEACHER)                                       │
│    │     └── 管理所属班级学生                                  │
│    │                                                       │
│    ├── 监护人 (GUARDIAN)                                     │
│    │     └── 管理被监护的儿童账户                              │
│    │                                                       │
│    ├── 成人用户 (ADULT_USER)                                 │
│    │     └── 完整功能权限                                     │
│    │                                                       │
│    └── 儿童用户 (CHILD_USER)  ← 受限模式                     │
│          └── 仅限学习功能，无社交/分享功能                      │
│                                                            │
└────────────────────────────────────────────────────────────┘
```

#### 权限矩阵

| 功能 | 儿童用户 | 成人用户 | 监护人 | 教师 | 管理员 |
|------|---------|---------|--------|------|--------|
| 汉字可视化（查看） | ✅ | ✅ | ✅ | ✅ | ✅ |
| 汉字可视化（生成） | ✅(有限) | ✅ | ✅ | ✅ | ✅ |
| 语言转换 | ✅ | ✅ | ✅ | ✅ | ✅ |
| 个人识字库 | ✅ | ✅ | ✅ | ✅ | ✅ |
| 修改个人信息 | ❌ | ✅ | ✅ | ✅ | ✅ |
| 查看学习报告 | ❌ | ✅(自己) | ✅(被监护人) | ✅(班级) | ✅(全部) |
| 内容分享 | ❌ | ✅ | ✅ | ✅ | ✅ |
| 删除账号 | ❌ | ✅ | ✅(含被监护人) | ❌ | ✅ |
| 用户管理 | ❌ | ❌ | ❌ | ❌ | ✅ |
| 审核管理 | ❌ | ❌ | ❌ | ❌ | ✅ |

#### 关键安全规则

1. **儿童用户生成限制**：每日最多生成 20 次可视化内容（防止 API 滥用）
2. **监护人绑定**：儿童账户必须绑定至少一个监护人，否则功能受限
3. **越权检测**：任何试图访问非自身数据的请求，记录告警并拒绝
4. **会话管理**：单设备登录，异地登录强制二次验证（视觉验证码）

### 4.3 第三层：数据加密层

#### 加密策略总览

```
┌───────────────────────────────────────────────────┐
│                 加密层级                             │
├───────────────────────────────────────────────────┤
│                                                   │
│  传输层加密 (Encryption in Transit)                │
│  ├── 客户端 ↔ 服务器: TLS 1.3                     │
│  ├── 服务器 ↔ 数据库: TLS (强制)                   │
│  ├── 服务器 ↔ Redis: TLS (强制)                    │
│  └── 服务器 ↔ OSS: HTTPS (强制)                    │
│                                                   │
│  存储层加密 (Encryption at Rest)                   │
│  ├── 数据库: PostgreSQL TDE (透明数据加密)          │
│  ├── 对象存储: SSE-KMS (服务端加密)                 │
│  ├── Redis: 内存加密 (Upstash 默认)                │
│  └── 备份: AES-256-GCM 加密                        │
│                                                   │
│  字段级加密 (Field-Level Encryption)               │
│  ├── 手机号: AES-256-GCM + 密钥轮转               │
│  ├── 身份证号: AES-256-GCM + 密钥轮转             │
│  ├── 监护人关系信息: AES-256-GCM                   │
│  └── 密码: Argon2id (单向哈希，不可逆)             │
│                                                   │
│  密钥管理 (Key Management)                         │
│  ├── 主密钥: 阿里云 KMS / AWS KMS                  │
│  ├── 数据密钥: 由主密钥派生，定期轮转（90天）       │
│  └── 密钥版本: 支持多版本共存，平滑轮转             │
│                                                   │
└───────────────────────────────────────────────────┘
```

#### 密码存储规范

| 属性 | 规范 |
|------|------|
| 算法 | Argon2id（抗 GPU/ASIC 暴力破解） |
| 内存开销 | 64 MB |
| 迭代次数 | 3 |
| 并行度 | 4 |
| 盐值 | 16 字节随机盐，每用户唯一 |

### 4.4 第四层：审计日志层

#### 审计事件分类

| 事件类别 | 记录内容 | 保留期限 |
|---------|---------|---------|
| 认证事件 | 登录/登出/密码修改/Token 刷新 | 180 天 |
| 授权事件 | 权限变更/角色分配/越权尝试 | 365 天 |
| 数据访问 | 敏感数据查询/导出/批量操作 | 365 天 |
| 内容生成 | AI 生图/生视频请求及结果 | 90 天 |
| 内容审核 | 审核结果/人工复审/申诉处理 | 365 天 |
| 系统事件 | 服务启停/配置变更/异常告警 | 90 天 |
| 儿童相关 | 儿童账户的一切操作 | 365 天 |

#### 审计日志格式

```json
{
  "timestamp": "2026-03-13T10:30:00.000Z",
  "traceId": "req-abc123-def456",
  "level": "AUDIT",
  "event": "DATA_ACCESS",
  "actor": {
    "userId": "usr_xxx",
    "role": "TEACHER",
    "ip": "192.168.1.100",
    "userAgent": "Mozilla/5.0..."
  },
  "target": {
    "resource": "learning_report",
    "resourceId": "rpt_yyy",
    "ownerId": "usr_zzz"
  },
  "action": "READ",
  "result": "ALLOWED",
  "metadata": {
    "reason": "teacher_class_access",
    "classId": "cls_001"
  }
}
```

#### 审计日志安全要求

1. **只追加不可改** —— 审计日志存储使用 Append-Only 模式
2. **独立存储** —— 审计日志与业务数据分库，防止业务操作影响日志
3. **哈希链** —— 每条日志附带前一条的哈希，形成链式校验，防篡改
4. **异地备份** —— 审计日志实时同步到异地存储

---

## 5. 容错机制

### 5.1 容错架构总览

```
┌────────────────────────────────────────────────────────────────┐
│                      容错分层策略                                │
├────────────────────────────────────────────────────────────────┤
│                                                                │
│  L1: 限流保护 (Rate Limiting)                                   │
│  ├── 全局限流: 1000 req/s                                       │
│  ├── 用户级限流: 60 req/min (普通), 30 req/min (儿童)           │
│  ├── IP 级限流: 100 req/min                                     │
│  └── AI 接口限流: 10 req/min/user (防止高成本滥用)              │
│                                                                │
│  L2: 熔断降级 (Circuit Breaker)                                 │
│  ├── 状态: CLOSED → OPEN → HALF_OPEN → CLOSED                  │
│  ├── 阈值: 连续 5 次失败 或 50% 错误率 (10s 窗口) → 触发熔断   │
│  ├── 恢复: 熔断 30s 后进入半开状态，放行 3 个探针请求           │
│  └── 降级策略: 见下表                                           │
│                                                                │
│  L3: 超时控制 (Timeout)                                         │
│  ├── API 网关总超时: 60s                                        │
│  ├── 数据库查询: 5s                                             │
│  ├── Redis 操作: 1s                                             │
│  ├── AI 生图: 30s                                               │
│  ├── AI 生视频: 120s (长任务走异步)                              │
│  └── AI 语言转换: 10s                                           │
│                                                                │
│  L4: 重试策略 (Retry)                                           │
│  ├── 最大重试: 3 次                                             │
│  ├── 退避算法: 指数退避 (1s, 2s, 4s) + 随机抖动 (±500ms)       │
│  ├── 可重试: 网络超时, 5xx 错误, 数据库连接失败                  │
│  └── 不可重试: 4xx 错误, 业务逻辑错误, 认证失败                  │
│                                                                │
│  L5: 数据备份 (Backup)                                          │
│  ├── 数据库: 每日全量备份 + 实时 WAL 归档                       │
│  ├── 用户文件: OSS 跨区域复制                                    │
│  ├── 备份保留: 全量备份 30 天, WAL 7 天                         │
│  └── 恢复演练: 每季度一次恢复演练                                │
│                                                                │
└────────────────────────────────────────────────────────────────┘
```

### 5.2 降级策略矩阵

| 服务 | 正常模式 | 降级模式 | 触发条件 | 用户感知 |
|------|---------|---------|---------|---------|
| 汉字生图 | AI 实时生成 | 返回预缓存的标准图片 | AI 服务熔断 | 图片风格变化，但功能可用 |
| 汉字生视频 | AI 实时生成 | 返回静态图片+动画效果替代 | AI 服务熔断或队列满 | 提示"视频生成繁忙，先用图片" |
| 语言转换 | AI 实时转换 | 基于规则的简单转换 | AI 服务熔断 | 转换质量下降，但基本可用 |
| 用户认证 | 在线验证 | JWT 本地验证(不刷新) | 认证服务不可用 | 已登录用户不受影响 |
| 识字库同步 | 实时同步 | 本地缓存 + 延迟同步 | 数据库不可用 | 学习进度延迟更新 |
| 内容审核 | AI 审核 | **阻断生成（不降级）** | 审核服务不可用 | 提示"内容安全服务维护中" |

> **关键决策**：内容审核服务 **绝不降级**。宁可暂停生成功能，也不允许未审核内容展示给用户（特别是儿童用户）。这是安全底线。

### 5.3 AI 服务高可用方案

```
                    AI 请求
                       │
                       v
              ┌─────────────────┐
              │   AI 调度器      │
              │  (带熔断状态)    │
              └────────┬────────┘
                       │
           ┌───────────┼───────────┐
           v           v           v
      ┌─────────┐ ┌─────────┐ ┌─────────┐
      │ 主通道   │ │ 备用通道 │ │ 本地降级 │
      │通义万相  │ │ DALL-E  │ │ 预缓存  │
      │         │ │ /可灵   │ │ 静态库  │
      └────┬────┘ └────┬────┘ └────┬────┘
           │           │           │
           │  主通道     │ 主通道     │
           │  正常 ──→  │ 熔断 ──→  │ 备用也熔断
           │           │           │
           v           v           v
      ┌─────────────────────────────────┐
      │       内容安全审核（必经）         │
      │   主通道/备用通道结果均需审核      │
      │   本地降级内容已预审核（白名单）   │
      └─────────────────────────────────┘
```

---

## 6. 异常处理规范

### 6.1 异常分类体系

```
ZiJianException (基础异常)
├── ClientException (客户端异常, 4xx)
│   ├── ValidationException          // 输入验证失败
│   │   ├── InvalidCharacterException    // 无效汉字
│   │   ├── InputTooLongException        // 输入过长
│   │   └── FileFormatException          // 文件格式错误
│   ├── AuthException                // 认证异常
│   │   ├── InvalidCredentialsException  // 凭证无效
│   │   ├── TokenExpiredException        // Token 过期
│   │   └── SessionHijackException       // 会话劫持嫌疑
│   ├── AuthorizationException       // 授权异常
│   │   ├── InsufficientPermissionException // 权限不足
│   │   ├── ChildRestrictionException       // 儿童功能限制
│   │   └── ResourceOwnershipException      // 资源归属错误
│   └── RateLimitException           // 限流异常
│       ├── UserRateLimitException       // 用户级限流
│       └── GlobalRateLimitException     // 全局限流
│
├── ServerException (服务端异常, 5xx)
│   ├── AIServiceException           // AI 服务异常
│   │   ├── AITimeoutException           // AI 超时
│   │   ├── AIContentFilterException     // AI 内容被过滤
│   │   └── AIQuotaExceededException     // AI 配额耗尽
│   ├── DatabaseException            // 数据库异常
│   │   ├── ConnectionPoolException      // 连接池耗尽
│   │   ├── DataIntegrityException       // 数据完整性错误
│   │   └── DeadlockException            // 死锁
│   ├── StorageException             // 存储异常
│   │   ├── UploadFailedException        // 上传失败
│   │   └── StorageQuotaException        // 存储配额
│   └── ExternalServiceException     // 外部服务异常
│       ├── ContentReviewException       // 内容审核异常
│       └── SMSServiceException          // 短信服务异常
│
└── SecurityException (安全异常, 需告警)
    ├── InjectionAttemptException     // 注入攻击嫌疑
    ├── CSRFViolationException        // CSRF 违规
    ├── BruteForceException          // 暴力破解嫌疑
    └── DataLeakageRiskException     // 数据泄露风险
```

### 6.2 异常传播规则

| 异常类型 | 对外响应 | 内部处理 | 日志级别 | 是否告警 |
|---------|---------|---------|---------|---------|
| ValidationException | 返回具体字段错误 | 记录请求内容 | WARN | 否 |
| AuthException | "认证失败"（不暴露具体原因） | 记录 IP + User-Agent | WARN | 连续失败时告警 |
| AuthorizationException | "权限不足" | 记录尝试访问的资源 | WARN | 越权尝试时告警 |
| RateLimitException | "请求过于频繁" + Retry-After | 记录触发阈值 | INFO | 否 |
| AIServiceException | "生成服务暂时繁忙" | 触发降级 + 记录详情 | ERROR | 是 |
| DatabaseException | "服务暂时不可用" | 触发重试 + 记录堆栈 | ERROR | 是 |
| SecurityException | "请求被拒绝" | **完整记录攻击特征** | **CRITICAL** | **立即告警** |

### 6.3 异常响应格式

```json
{
  "success": false,
  "error": {
    "code": "VALIDATION_FAILED",
    "message": "输入内容不符合要求",
    "details": [
      {
        "field": "character",
        "message": "请输入一个有效的汉字"
      }
    ],
    "traceId": "req-abc123"
  },
  "timestamp": "2026-03-13T10:30:00.000Z"
}
```

#### 安全响应原则

1. **不暴露内部实现** —— 错误信息不包含堆栈、SQL、文件路径
2. **不区分用户名/密码错误** —— 统一返回"认证失败"，防止用户枚举
3. **不暴露限流细节** —— 不告知具体阈值，只返回 Retry-After
4. **携带 traceId** —— 方便内部排查，但不暴露内部逻辑

### 6.4 异常恢复策略

| 场景 | 自动恢复策略 | 人工介入条件 |
|------|-------------|-------------|
| AI 服务超时 | 自动重试 → 切换备用通道 → 降级 | 持续 30 分钟不可用 |
| 数据库连接断开 | 自动重连（指数退避）| 连续 5 分钟无法恢复 |
| Redis 不可用 | 绕过缓存直读数据库 | 持续 10 分钟不可用 |
| 内容审核服务异常 | **不自动恢复，阻断生成** | 立即通知运维 |
| 磁盘空间不足 | 自动清理临时文件 | 清理后仍不足 |
| 内存使用过高 | 触发 GC + 拒绝新请求 | 持续超过阈值 |

---

## 7. 数据库设计（含安全字段）

### 7.1 ER 关系图

```
┌──────────────┐     ┌──────────────┐     ┌──────────────────┐
│   users      │     │  guardians   │     │  user_sessions   │
│──────────────│     │──────────────│     │──────────────────│
│ id (PK)      │←──┐ │ id (PK)      │     │ id (PK)          │
│ username     │   │ │ guardian_id  │──→──│ user_id (FK)     │
│ email_enc    │   │ │ child_id    │──→  │ token_hash       │
│ phone_enc    │   └─│ relationship │     │ ip_address       │
│ password_hash│     │ verified     │     │ user_agent       │
│ role         │     │ consent_at   │     │ created_at       │
│ is_child     │     │ consent_proof│     │ expires_at       │
│ birth_year   │     └──────────────┘     │ revoked_at       │
│ status       │                          └──────────────────┘
│ created_at   │
│ updated_at   │     ┌──────────────────┐
│ deleted_at   │     │ learning_records │
│ last_login_at│     │──────────────────│
│ login_fail_ct│     │ id (PK)          │
│ locked_until │     │ user_id (FK)     │──→ users.id
└──────┬───────┘     │ character        │
       │             │ visual_type      │
       │             │ mastery_level    │
       │             │ review_count     │
       │             │ next_review_at   │
       │             │ created_at       │
       │             │ updated_at       │
       │             └──────────────────┘
       │
       │             ┌──────────────────┐     ┌──────────────────┐
       │             │ visual_contents  │     │ content_reviews  │
       │             │──────────────────│     │──────────────────│
       └────────→    │ id (PK)          │     │ id (PK)          │
                     │ user_id (FK)     │     │ content_id (FK)  │──→ visual_contents.id
                     │ character        │     │ review_engine    │
                     │ content_type     │     │ review_result    │
                     │ storage_url      │     │ risk_labels      │
                     │ ai_provider      │     │ confidence       │
                     │ prompt_hash      │     │ manual_review    │
                     │ review_status    │     │ reviewer_id      │
                     │ is_cached        │     │ reviewed_at      │
                     │ access_count     │     │ created_at       │
                     │ created_at       │     └──────────────────┘
                     │ expires_at       │
                     └──────────────────┘

       ┌──────────────────┐     ┌──────────────────┐
       │ conversion_logs  │     │  audit_logs      │
       │──────────────────│     │──────────────────│
       │ id (PK)          │     │ id (PK)          │
       │ user_id (FK)     │     │ trace_id         │
       │ input_text       │     │ event_type       │
       │ output_text      │     │ actor_id         │
       │ ai_provider      │     │ actor_role       │
       │ confidence_score │     │ actor_ip         │
       │ is_fallback      │     │ target_resource  │
       │ created_at       │     │ target_id        │
       └──────────────────┘     │ action           │
                                │ result           │
                                │ metadata (JSONB) │
                                │ prev_hash        │
                                │ created_at       │
                                └──────────────────┘
```

### 7.2 关键表详细设计

#### users 表（核心安全字段说明）

| 字段 | 类型 | 安全说明 |
|------|------|---------|
| `email_enc` | BYTEA | AES-256-GCM 加密存储，查询时通过加密索引匹配 |
| `phone_enc` | BYTEA | AES-256-GCM 加密存储，同上 |
| `password_hash` | VARCHAR(255) | Argon2id 单向哈希，不可逆 |
| `is_child` | BOOLEAN | 标记儿童账户，触发额外保护逻辑 |
| `birth_year` | SMALLINT | 仅存年份（非完整生日），最小化数据收集 |
| `status` | ENUM | ACTIVE / SUSPENDED / LOCKED / DELETED |
| `login_fail_count` | SMALLINT | 连续失败次数，达阈值自动锁定 |
| `locked_until` | TIMESTAMP | 账户锁定到期时间 |
| `deleted_at` | TIMESTAMP | 软删除标记，数据保留 30 天后硬删除 |

#### 行级安全策略 (RLS)

```sql
-- 用户只能访问自己的学习记录
CREATE POLICY user_own_records ON learning_records
  FOR ALL
  USING (user_id = current_setting('app.current_user_id')::UUID);

-- 监护人可以访问被监护人的学习记录
CREATE POLICY guardian_access ON learning_records
  FOR SELECT
  USING (
    user_id IN (
      SELECT child_id FROM guardians
      WHERE guardian_id = current_setting('app.current_user_id')::UUID
      AND verified = true
    )
  );

-- 审计日志只允许追加，禁止更新和删除
CREATE POLICY audit_append_only ON audit_logs
  FOR INSERT
  USING (true);
-- 不创建 UPDATE/DELETE 策略 = 禁止修改和删除
```

### 7.3 数据保留与清理策略

| 数据类型 | 保留期限 | 清理方式 | 理由 |
|---------|---------|---------|------|
| 用户账号数据 | 永久（至用户删除） | 软删除后 30 天硬删除 | 合规要求 |
| 儿童用户数据 | 监护人请求时立即删除 | 硬删除 + 备份脱敏 | 儿童保护法规 |
| 学习记录 | 永久 | 账号删除时级联删除 | 业务需要 |
| AI 生成内容 | 90 天未访问自动清理 | 物理删除 + OSS 清理 | 节省存储 |
| 审计日志 | 365 天 | 归档后删除 | 合规审计 |
| 会话记录 | 过期后 7 天 | 自动清理 | 安全要求 |

---

## 8. 内容审核流程

### 8.1 三级审核机制

```
┌────────────────────────────────────────────────────────────┐
│                   内容审核流水线                              │
├────────────────────────────────────────────────────────────┤
│                                                            │
│  第一级：AI 预审核（实时，<1s）                               │
│  ├── 阿里云内容安全 API                                     │
│  ├── 检测维度：涉黄/暴力/政治敏感/违禁品/恐怖               │
│  ├── 输出：PASS / REVIEW / BLOCK                           │
│  │   ├── PASS (置信度>95%) → 直接通过                      │
│  │   ├── REVIEW (置信度60-95%) → 进入第二级                │
│  │   └── BLOCK (置信度<60% 或命中黑名单) → 直接拦截         │
│  └── 特殊规则：儿童用户的内容阈值更严格（PASS 需>98%）      │
│                                                            │
│  第二级：增强 AI 审核（准实时，<5s）                          │
│  ├── 二次模型交叉验证                                       │
│  ├── 汉字教育场景专属规则                                    │
│  │   ├── 检查是否为有效的汉字学习内容                       │
│  │   ├── 检查生成图片是否与汉字语义相关                     │
│  │   └── 检查是否存在隐蔽的不良暗示                        │
│  ├── 输出：PASS / REJECT / ESCALATE                        │
│  └── ESCALATE → 进入第三级人工审核队列                      │
│                                                            │
│  第三级：人工审核（异步，<24h）                               │
│  ├── 内容审核员人工复查                                     │
│  ├── 审核结果需两人独立审核一致                              │
│  ├── 争议内容升级至审核主管                                  │
│  └── 审核记录完整留痕                                       │
│                                                            │
└────────────────────────────────────────────────────────────┘
```

### 8.2 审核流程图

```
  用户请求生成
       │
       v
  ┌─────────────┐
  │ Prompt 预检  │ ← 检查输入汉字是否在合法字库内
  └──────┬──────┘
         │ 合法
         v
  ┌─────────────┐
  │ AI 生成内容  │
  └──────┬──────┘
         │
         v
  ┌─────────────┐    BLOCK    ┌─────────────┐
  │ 第一级审核   │ ──────────→ │ 拦截 + 记录  │
  │ (AI 预审)   │             └─────────────┘
  └──────┬──────┘
         │ PASS / REVIEW
         v
  ┌──────┴──────┐
  │   PASS?     │
  │ (>95%/98%)  │
  └──────┬──────┘
    是   │     否
    │    │     │
    │    │     v
    │    │  ┌─────────────┐    REJECT    ┌─────────────┐
    │    │  │ 第二级审核   │ ──────────→ │ 拦截 + 记录  │
    │    │  │ (增强 AI)   │             └─────────────┘
    │    │  └──────┬──────┘
    │    │         │ PASS / ESCALATE
    │    │    ┌────┴────┐
    │    │    │ PASS?   │
    │    │    └────┬────┘
    │    │   是    │    否 (ESCALATE)
    │    │   │     │    │
    v    v   v     │    v
  ┌──────────┐    │ ┌─────────────┐
  │ 内容入库  │    │ │ 人工审核队列 │
  │ 返回用户  │    │ │ (异步)      │
  └──────────┘    │ └──────┬──────┘
                  │        │
                  │        v
                  │   ┌─────────┐   通过    ┌──────────┐
                  │   │ 人工审核 │ ────────→ │ 通知用户  │
                  │   └────┬────┘           │ 内容可用  │
                  │        │ 拒绝           └──────────┘
                  │        v
                  │   ┌─────────┐
                  │   │ 通知用户 │
                  │   │ 内容违规 │
                  │   └─────────┘
                  │
                  └── 儿童用户：即使第一级 PASS，
                      也异步进入第二级复查
```

### 8.3 Prompt 安全防护

针对 AI 生图/生视频的 Prompt 注入攻击：

| 防护措施 | 说明 |
|---------|------|
| **Prompt 模板化** | 用户不直接编写 Prompt，系统根据汉字自动组装安全 Prompt |
| **关键词黑名单** | 维护不良关键词库，Prompt 组装前过滤 |
| **Prompt 白名单** | 仅允许预定义的 Prompt 模板变量（汉字、风格、颜色等） |
| **输出二次审核** | AI 输出的图片/视频必须经过内容安全审核 |
| **Prompt 日志** | 完整记录每次 Prompt 及对应输出，便于事后审计 |

### 8.4 儿童专属保护机制

```
┌────────────────────────────────────────────────────────────┐
│                    儿童保护策略                               │
├────────────────────────────────────────────────────────────┤
│                                                            │
│  注册环节:                                                  │
│  ├── 必须提供监护人手机号                                    │
│  ├── 监护人需完成身份验证                                    │
│  ├── 监护人签署电子知情同意书                                │
│  └── 系统记录同意时间戳和同意证明                            │
│                                                            │
│  使用环节:                                                  │
│  ├── 内容审核阈值更严格（98% vs 95%）                       │
│  ├── 每日使用时长限制（可由监护人配置，默认 60 分钟）        │
│  ├── 夜间使用限制（21:00-07:00 默认禁止，可配置）           │
│  ├── 生成次数限制（每日 20 次）                              │
│  ├── 禁止分享/社交功能                                      │
│  └── 禁止修改个人信息                                       │
│                                                            │
│  数据环节:                                                  │
│  ├── 不收集非必要个人信息                                    │
│  ├── 不进行用户画像/行为分析                                │
│  ├── 监护人可随时查看儿童数据                               │
│  ├── 监护人可随时删除儿童数据                               │
│  └── 儿童数据不用于模型训练                                  │
│                                                            │
│  告警环节:                                                  │
│  ├── 异常使用行为通知监护人                                  │
│  ├── 内容审核触发告警时通知监护人                            │
│  └── 账户安全事件通知监护人                                  │
│                                                            │
└────────────────────────────────────────────────────────────┘
```

---

## 9. 可维护性设计

### 9.1 模块划分

```
src/
├── app/                          # Next.js App Router 页面
│   ├── (auth)/                   # 认证相关页面（分组路由）
│   │   ├── login/
│   │   ├── register/
│   │   └── forgot-password/
│   ├── (main)/                   # 主功能页面（需认证）
│   │   ├── dashboard/
│   │   ├── visualize/            # 汉字可视化
│   │   ├── convert/              # 语言转换
│   │   ├── library/              # 个人识字库
│   │   └── settings/
│   ├── (admin)/                  # 管理后台（需管理员权限）
│   │   ├── users/
│   │   ├── content-review/
│   │   └── audit-logs/
│   └── api/                      # API Routes
│       └── trpc/
│
├── server/                       # 服务端逻辑
│   ├── routers/                  # tRPC 路由定义
│   │   ├── auth.router.ts
│   │   ├── visualize.router.ts
│   │   ├── convert.router.ts
│   │   ├── library.router.ts
│   │   └── admin.router.ts
│   ├── services/                 # 业务服务层
│   │   ├── auth.service.ts
│   │   ├── visualize.service.ts
│   │   ├── convert.service.ts
│   │   ├── library.service.ts
│   │   ├── content-review.service.ts
│   │   └── audit.service.ts
│   ├── middleware/                # 中间件
│   │   ├── auth.middleware.ts        # 认证中间件
│   │   ├── rbac.middleware.ts        # 权限中间件
│   │   ├── rate-limit.middleware.ts  # 限流中间件
│   │   ├── sanitize.middleware.ts    # 输入清洗中间件
│   │   ├── child-guard.middleware.ts # 儿童保护中间件
│   │   └── audit.middleware.ts       # 审计中间件
│   ├── lib/                      # 工具库
│   │   ├── ai/                       # AI 调度器
│   │   │   ├── dispatcher.ts         # 主备切换逻辑
│   │   │   ├── circuit-breaker.ts    # 熔断器
│   │   │   └── providers/            # AI 提供商适配器
│   │   ├── crypto/                   # 加密工具
│   │   │   ├── encrypt.ts            # 字段加密
│   │   │   ├── hash.ts              # 密码哈希
│   │   │   └── key-manager.ts       # 密钥管理
│   │   ├── errors/                   # 异常定义
│   │   │   ├── base.error.ts
│   │   │   ├── client.errors.ts
│   │   │   ├── server.errors.ts
│   │   │   └── security.errors.ts
│   │   ├── logger/                   # 日志
│   │   │   ├── logger.ts
│   │   │   └── audit-logger.ts
│   │   └── validators/              # 校验器
│   │       ├── character.validator.ts
│   │       ├── user.validator.ts
│   │       └── common.validator.ts
│   └── db/                       # 数据库
│       ├── schema.prisma
│       ├── migrations/
│       └── seed.ts
│
├── components/                   # 前端组件
│   ├── ui/                       # 基础 UI 组件 (shadcn)
│   ├── auth/                     # 认证组件
│   ├── visualize/                # 可视化组件
│   ├── convert/                  # 转换组件
│   ├── library/                  # 识字库组件
│   └── shared/                   # 共享组件
│       ├── error-boundary.tsx    # 全局错误边界
│       ├── loading-fallback.tsx  # 加载降级
│       └── accessibility/        # 无障碍组件
│
└── config/                       # 配置
    ├── security.config.ts        # 安全配置
    ├── rate-limit.config.ts      # 限流配置
    ├── ai.config.ts              # AI 服务配置
    └── feature-flags.ts          # 功能开关
```

### 9.2 依赖管理规范

| 规范 | 说明 |
|------|------|
| **锁定版本** | 使用 package-lock.json 精确锁定依赖版本 |
| **安全审计** | CI 中集成 `npm audit`，高危漏洞阻断部署 |
| **最小依赖** | 优先使用平台原生能力，减少第三方依赖 |
| **供应链安全** | 仅从 npm 官方源安装，禁止私有源未审核包 |
| **定期更新** | 每月审查依赖更新，安全补丁 48 小时内应用 |

### 9.3 配置管理

```
环境变量分层:
├── .env.example          # 配置模板（提交到 Git）
├── .env.local            # 本地开发（不提交）
├── .env.production       # 生产配置（不提交，通过 CI/CD 注入）
│
├── 敏感配置:
│   ├── DATABASE_URL          → 密钥管理服务 (KMS)
│   ├── AI_API_KEY            → 密钥管理服务 (KMS)
│   ├── ENCRYPTION_KEY        → 密钥管理服务 (KMS)
│   └── JWT_SECRET            → 密钥管理服务 (KMS)
│
└── 非敏感配置:
    ├── RATE_LIMIT_*          → 配置文件
    ├── FEATURE_FLAG_*        → 功能开关服务
    └── LOG_LEVEL             → 环境变量
```

### 9.4 日志规范

#### 日志级别使用标准

| 级别 | 使用场景 | 示例 |
|------|---------|------|
| **CRITICAL** | 安全事件、数据泄露风险 | 检测到 SQL 注入尝试 |
| **ERROR** | 影响功能的异常 | AI 服务超时、数据库连接失败 |
| **WARN** | 潜在问题 | 认证失败、输入验证失败 |
| **INFO** | 关键业务事件 | 用户注册、内容生成完成 |
| **DEBUG** | 开发调试（生产环境关闭） | 请求参数、SQL 查询 |

#### 日志脱敏规则

| 数据类型 | 脱敏规则 | 示例 |
|---------|---------|------|
| 手机号 | 保留前3后4 | 138****1234 |
| 邮箱 | 保留首字母和域名 | a***@gmail.com |
| 身份证 | 保留前4后4 | 3101****5678 |
| Token | 保留前8位 | eyJhbGci****** |
| 密码 | 完全遮蔽 | ******** |

---

## 10. 接口定义（核心接口签名，含异常声明）

### 10.1 认证模块

```typescript
// ========== 用户注册 ==========
POST /api/trpc/auth.register
Input: {
  username: string;          // 2-20字符，中文/字母/数字/下划线
  password: string;          // 8-64字符，含大小写+数字
  isChild: boolean;          // 是否为儿童账户
  guardianPhone?: string;    // 儿童账户必填，监护人手机号
  birthYear?: number;        // 儿童账户必填
}
Output: {
  success: true;
  data: { userId: string; requiresGuardianVerification: boolean; }
}
Errors:
  - ValidationException: 输入格式不合法
  - ConflictException: 用户名已存在
  - RateLimitException: 注册频率过高

// ========== 用户登录 ==========
POST /api/trpc/auth.login
Input: {
  username: string;
  password: string;
  csrfToken: string;         // CSRF Token
}
Output: {
  success: true;
  data: { accessToken: string; refreshToken: string; expiresIn: number; }
}
Errors:
  - InvalidCredentialsException: 用户名或密码错误（不区分）
  - AccountLockedException: 账户已锁定（连续5次失败）
  - RateLimitException: 登录频率过高

// ========== 监护人验证 ==========
POST /api/trpc/auth.verifyGuardian
Input: {
  childUserId: string;
  verificationCode: string;  // 短信验证码
  consentAgreed: boolean;    // 同意知情书
}
Output: {
  success: true;
  data: { guardianshipVerified: boolean; }
}
Errors:
  - ValidationException: 验证码错误
  - AuthorizationException: 非监护人操作
```

### 10.2 汉字可视化模块

```typescript
// ========== 生成汉字可视化图片 ==========
POST /api/trpc/visualize.generateImage
Input: {
  character: string;         // 单个汉字
  style: "pictographic" | "animated" | "story" | "radical";  // 可视化风格
}
Output: {
  success: true;
  data: {
    contentId: string;
    imageUrl: string;        // 签名 URL，2小时过期
    reviewStatus: "approved" | "pending";
    fromCache: boolean;
  }
}
Errors:
  - InvalidCharacterException: 不是有效汉字
  - ChildRestrictionException: 儿童用户每日生成次数已用完
  - AIServiceException: AI 生成服务暂时不可用（已降级）
  - ContentReviewException: 内容审核服务不可用（阻断生成）
  - RateLimitException: 请求过于频繁

// ========== 生成汉字可视化视频 ==========
POST /api/trpc/visualize.generateVideo
Input: {
  character: string;         // 单个汉字
  style: "stroke_order" | "evolution" | "story_animation";
}
Output: {
  success: true;
  data: {
    taskId: string;          // 异步任务 ID
    estimatedSeconds: number;
    pollUrl: string;         // 轮询进度 URL
  }
}
Errors:
  // 同 generateImage，额外:
  - TaskQueueFullException: 生成队列已满，请稍后重试

// ========== 查询视频生成进度 ==========
GET /api/trpc/visualize.getVideoStatus
Input: { taskId: string; }
Output: {
  success: true;
  data: {
    status: "processing" | "reviewing" | "completed" | "failed";
    progress: number;        // 0-100
    videoUrl?: string;       // 完成后返回签名 URL
    failReason?: string;
  }
}
```

### 10.3 语言转换模块

```typescript
// ========== 手语式文本 → 标准书面语 ==========
POST /api/trpc/convert.toStandard
Input: {
  text: string;              // 手语式文本，最大 500 字符
  context?: "daily" | "academic" | "formal";  // 语境提示
}
Output: {
  success: true;
  data: {
    standardText: string;
    confidence: number;      // 0-1 置信度
    alternatives?: string[]; // 备选转换结果（最多 3 个）
    isFallback: boolean;     // 是否使用了降级方案
  }
}
Errors:
  - ValidationException: 输入文本为空或超长
  - AIServiceException: AI 服务不可用（已降级到规则引擎）
  - RateLimitException: 请求过于频繁
```

### 10.4 个人识字库模块

```typescript
// ========== 获取个人识字库 ==========
GET /api/trpc/library.getCharacters
Input: {
  page: number;              // 页码
  pageSize: number;          // 每页数量，最大 50
  masteryLevel?: "new" | "learning" | "familiar" | "mastered";
  sortBy?: "recent" | "mastery" | "frequency";
}
Output: {
  success: true;
  data: {
    characters: Array<{
      character: string;
      masteryLevel: string;
      reviewCount: number;
      nextReviewAt: string;  // ISO 日期
      lastStudiedAt: string;
    }>;
    total: number;
    page: number;
  }
}
Errors:
  - AuthorizationException: 未登录或 Token 过期
  - ValidationException: 分页参数不合法

// ========== 添加汉字到识字库 ==========
POST /api/trpc/library.addCharacter
Input: {
  character: string;         // 单个汉字
}
Output: {
  success: true;
  data: { recordId: string; character: string; }
}
Errors:
  - InvalidCharacterException: 不是有效汉字
  - ConflictException: 该汉字已在识字库中
  - RateLimitException: 操作过于频繁

// ========== 更新学习进度 ==========
POST /api/trpc/library.updateProgress
Input: {
  character: string;
  result: "correct" | "wrong" | "hint_used";  // 本次学习结果
}
Output: {
  success: true;
  data: {
    masteryLevel: string;    // 更新后的掌握等级
    nextReviewAt: string;    // 下次复习时间（间隔重复算法）
  }
}
```

---

## 11. 已知权衡

作为安全稳健导向的方案，我坦诚承认以下代价：

| 权衡项 | 为安全牺牲的 | 获得的 | 我的判断 |
|--------|------------|--------|---------|
| AI 响应速度 | 每次生成额外 1-3s（内容审核） | 100% 内容安全保障 | **值得**。面向儿童群体，不安全内容的代价远大于等待时间 |
| 开发周期 | 额外 30-40% 开发时间（安全体系） | 完善的安全防护和异常处理 | **值得**。安全债务的修复成本远高于前期投入 |
| 系统复杂度 | 更多中间层（网关、审核、加密） | 纵深防御能力 | **值得**。复杂度通过清晰的模块划分来管理 |
| 存储成本 | 审计日志 + 加密开销 + 备份冗余 | 可审计、可追溯、可恢复 | **值得**。合规要求，且存储成本远低于安全事故成本 |
| 用户体验 | 儿童用户功能受限 | 儿童保护合规 | **必须**。这不是权衡，这是法律要求 |
| 首次加载 | SSR 比纯 CSR 多 200-300ms | 防止 XSS、改善 SEO | **值得**。SSR 同时提升了安全性和首屏体验 |

---

## 12. 风险点与缓解措施

### 高风险

| 风险 | 概率 | 影响 | 缓解措施 |
|------|------|------|---------|
| AI 生成不当内容展示给儿童 | 低 | **灾难性** | 三级审核 + 儿童额外复查 + 内容审核不降级 |
| 用户数据泄露 | 低 | **灾难性** | 字段级加密 + RLS + 最小权限 + 审计日志 |
| AI 服务长时间不可用 | 中 | 高 | 双通道 + 本地降级 + 预缓存内容库 |
| Prompt 注入攻击 | 中 | 高 | Prompt 模板化 + 白名单 + 输出审核 |

### 中风险

| 风险 | 概率 | 影响 | 缓解措施 |
|------|------|------|---------|
| DDoS 攻击 | 中 | 中 | CDN + WAF + 多层限流 |
| 暴力破解用户账号 | 中 | 中 | 账户锁定 + IP 限流 + 视觉验证码 |
| 第三方依赖漏洞 | 中 | 中 | 自动安全审计 + 最小依赖原则 |
| 数据库故障 | 低 | 高 | 主从复制 + 自动故障转移 + 定期备份 |

### 低风险

| 风险 | 概率 | 影响 | 缓解措施 |
|------|------|------|---------|
| 密钥泄露 | 低 | 高 | KMS 管理 + 定期轮转 + 环境隔离 |
| OSS 文件被篡改 | 低 | 中 | 签名 URL + 防盗链 + 内容 Hash 校验 |
| 审计日志被篡改 | 极低 | 高 | Append-Only + 哈希链 + 异地备份 |

---

## 13. 部署安全检查清单

上线前必须确认的安全项（**任何一项未通过均不可上线**）：

- [ ] HTTPS 全站启用，HTTP 自动跳转
- [ ] CSP 策略已配置并测试
- [ ] 所有 API 端点有认证保护
- [ ] RBAC 权限矩阵覆盖所有接口
- [ ] 输入验证覆盖所有用户输入
- [ ] SQL 注入防护（ORM 参数化查询）已验证
- [ ] XSS 防护（CSP + 输出转义）已验证
- [ ] CSRF Token 机制已启用
- [ ] 密码使用 Argon2id 存储
- [ ] 敏感字段已加密存储
- [ ] 审计日志已启用且不可篡改
- [ ] AI 内容审核流水线已就绪
- [ ] 儿童保护机制已就绪
- [ ] 熔断降级机制已测试
- [ ] 数据库备份策略已验证
- [ ] 错误响应不暴露内部信息
- [ ] 依赖安全审计无高危漏洞
- [ ] 环境变量无硬编码密钥
- [ ] Rate Limiter 已配置并测试
- [ ] 监护人同意流程已完善

---

> **稳健派总结**：
>
> 这份方案或许不是最快的、不是最炫的、也不是成本最低的。但它是**最不容易出事的**。
>
> 对于一个面向聋哑群体（含儿童）的教育类系统，我们承受不起任何安全事故。一次数据泄露可能毁掉用户的信任，一次不当内容展示可能造成不可逆的伤害。
>
> **慢但稳定，好过快但崩溃。**
