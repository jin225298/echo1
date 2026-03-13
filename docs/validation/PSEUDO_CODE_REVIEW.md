# 伪代码预演报告

## 项目：字见 (ZiJian) - AI驱动的聋哑人识字辅助系统

---

> **预演时间**：2026-03-13
> **执行者**：高级程序员
> **目的**：验证架构可行性，分解任务，准备分发

---

## 一、核心模块伪代码

### 模块一：用户认证系统

```
=== 伪代码：POST /api/v1/auth/login ===

FUNCTION handleLogin(phone, verificationCode):
  
  [第一层-输入验证]
  VALIDATE phone → Zod schema (11位手机号格式)
  VALIDATE code  → Zod schema (6位数字)
  IF 验证失败 → THROW ValidationException → 返回400
  
  [检查账号锁定状态]
  lockedUntil = db.profiles.findLockedUntil(phone)
  IF lockedUntil > now() → THROW AuthException("认证失败")
  
  [验证码校验]
  storedCode = redis.get(key=`sms_code:{phone}`)
  IF NOT storedCode OR storedCode !== verificationCode:
    failCount = redis.incr(`login_fail:{phone}`, TTL=30min)
    IF failCount >= 5:
      db.profiles.update(phone, { locked_until: now() + 30min })
      audit.log(BRUTE_FORCE_DETECTED, ip, phone)
      THROW AuthException("认证失败")
    THROW AuthException("认证失败")
  
  [查找/创建用户]
  user = db.profiles.findByPhone(phone)
  isNewUser = false
  IF NOT user:
    isNewUser = true
    user = db.profiles.create({
      phone: encrypt(phone),
      role: 'adult',
      status: 'active'
    })
    db.word_books.create({ userId: user.id, name: '我的识字库', is_default: true })
  
  [生成 JWT]
  accessToken  = jwt.sign({ userId, role }, expiresIn: 15min)
  refreshToken = jwt.sign({ userId }, expiresIn: 30d)
  db.user_sessions.create({ userId, tokenHash: bcrypt(refreshToken) })
  
  [清理 + 审计]
  redis.del(`login_fail:{phone}`)
  redis.del(`sms_code:{phone}`)
  audit.log(AUTH_LOGIN_SUCCESS, userId)
  
  RETURN {
    accessToken, refreshToken, expiresIn: 900, isNewUser,
    requiresGuardianVerification: user.is_child AND NOT hasVerifiedGuardian(userId)
  }
```

---

### 模块二：汉字可视化系统

```
=== 伪代码：POST /api/v1/chars/:char/visualize ===

FUNCTION handleVisualizeRequest(char, type, style, userId):
  
  [权限控制 - 儿童限制]
  user = getAuthenticatedUser(userId)
  IF user.is_child:
    todayCount = redis.get(`child_gen_count:{userId}:{date}`)
    IF todayCount >= 20 → THROW ChildRestrictionException
  
  [L1进程内缓存查找]
  cacheKey = `visual:{char}:{style}:{type}`
  IF lruCache.has(cacheKey):
    RETURN { url: lruCache.get(cacheKey), cached: true }
  
  [L2 Redis缓存查找]
  cached = redis.get(cacheKey)
  IF cached:
    lruCache.set(cacheKey, cached)
    RETURN { url: cached, cached: true }
  
  [数据库预生成内容查找]
  pregenerated = db.visual_contents.findOne({
    character: char, style: style,
    is_pregenerated: true, review_status: 'approved'
  })
  IF pregenerated:
    redis.set(cacheKey, pregenerated.storage_url, TTL=30d)
    RETURN { url: pregenerated.storage_url, cached: true }
  
  [入队异步任务]
  taskId = uuid_v7()
  redis.set(`task:{taskId}`, { status: 'pending', userId, char, style })
  
  queueName = type == 'video' ? 'video.gen' : 'img.gen'
  bullmq.enqueue(queueName, { char, style, taskId, userId }, {
    jobId: taskId,
    attempts: 3,
    backoff: { type: 'exponential', delay: 1000 }
  })
  
  RETURN { taskId, estimatedSeconds: type=='video' ? 30 : 8, cached: false }

=== 伪代码：Worker img-gen-worker ===

WORKER processImageGenJob(job):
  { char, style, taskId, userId } = job.data
  
  redis.set(`task:{taskId}`, { status: 'processing', progress: 10 })
  
  [Prompt模板化生成（防注入）]
  prompt = PromptTemplates.charVisualization.Render({ char, style })
  
  [AI生图 - 带熔断]
  TRY:
    imageBuffer = aiAdapter.generateImage(prompt, { style, size: '1024x1024' })
  CATCH AIServiceException:
    [降级：返回预缓存静态图片]
    fallbackUrl = db.visual_contents.findFallback(char)
    redis.set(`task:{taskId}`, { status: 'completed', resultUrl: fallbackUrl })
    ws.push(userId, { type: 'task_complete', taskId, resultUrl: fallbackUrl })
    RETURN
  
  [内容审核 - 绝不降级]
  TRY:
    reviewResult = contentReview.checkImage(imageBuffer, {
      isChildContent: user.is_child,
      threshold: user.is_child ? 0.98 : 0.95
    })
  CATCH ContentReviewException:
    redis.set(`task:{taskId}`, { status: 'failed', reason: '安全服务维护中' })
    RETURN
  
  IF reviewResult.status == 'BLOCK':
    redis.set(`task:{taskId}`, { status: 'failed', reason: '内容不符合规范' })
    RETURN
  
  [上传存储]
  storageUrl = storage.upload(`chars/${char}/${style}_${taskId}.webp`, imageBuffer)
  
  [持久化 + 缓存更新]
  db.visual_contents.upsert({
    character: char, style, content_type: 'image',
    storage_url: storageUrl, review_status: 'approved',
    user_id: userId
  })
  redis.set(cacheKey, storageUrl, TTL=30d)
  
  [WebSocket推送]
  ws.push(userId, { type: 'task_complete', taskId, resultUrl: storageUrl })
```

---

### 模块三：语言转换系统

```
=== 伪代码：POST /api/v1/convert ===

FUNCTION handleConvert(text, context, userId):
  
  [输入验证]
  VALIDATE text.length <= 500
  VALIDATE context IN ['daily', 'academic', 'formal']
  text = sanitize(text)
  
  [缓存查找]
  cacheKey = `nlp:${sha256(text + ':' + context)}`
  cached = redis.get(cacheKey)
  IF cached:
    RETURN { ...JSON.parse(cached), fromCache: true }
  
  [构建Prompt]
  prompt = PromptTemplates.signToStandard.render({
    context,
    examples: FEW_SHOT_EXAMPLES[context],
    inputText: text
  })
  
  [调用LLM - 带超时和熔断]
  TRY:
    WITH TIMEOUT(10s):
      llmResult = aiAdapter.chat([
        { role: 'system', content: SYSTEM_PROMPT },
        { role: 'user', content: prompt }
      ])
    converted = parseStructuredResult(llmResult)
  CATCH AIServiceException | TimeoutException:
    [降级：返回原文+提示]
    RETURN {
      original: text, converted: text,
      confidence: 0.4, isFallback: true
    }
  
  [构建响应]
  result = {
    original: text,
    converted: converted.text,
    confidence: converted.confidence,
    alternatives: converted.alternatives?.slice(0, 3),
    isFallback: false,
    diff: computeDiff(text, converted.text)
  }
  
  [缓存写入]
  redis.set(cacheKey, JSON.stringify(result), TTL=3600)
  
  RETURN result
```

---

### 模块四：个性化识字库（SM-2算法）

```
=== 伪代码：POST /api/v1/wordbooks/:id/items/:itemId/study ===

FUNCTION handleStudyResult(bookId, itemId, result, userId):
  
  [权限校验 + 数据获取]
  book = db.word_books.findById(bookId)
  IF book.user_id !== userId → THROW AuthorizationException
  
  item = db.word_book_items.findById(itemId)
  
  [SM-2算法计算]
  quality = MAP(result, { 'correct': 5, 'hint_used': 3, 'wrong': 1 })
  
  newEaseFactor = max(1.3, item.ease_factor + (0.1 - (5-quality) * (0.08 + (5-quality)*0.02)))
  
  IF quality < 3:
    newInterval = 1
    newMastery = max(0, item.mastery_level - 1)
  ELSE IF item.review_count == 0:
    newInterval = 1
  ELSE IF item.review_count == 1:
    newInterval = 6
  ELSE:
    newInterval = round(item.review_count * newEaseFactor)
    newMastery = min(5, item.mastery_level + 1)
  
  nextReviewAt = now() + newInterval * 24h
  
  [数据库更新]
  db.word_book_items.update(itemId, {
    mastery_level: newMastery,
    ease_factor: newEaseFactor,
    next_review_at: nextReviewAt,
    review_count: item.review_count + 1
  })
  
  [学习记录]
  db.learning_records.insert({
    user_id: userId, character: item.character,
    action_type: quality >= 4 ? 'master' : 'practice',
    accuracy: quality * 20
  })
  
  RETURN { masteryLevel: newMastery, nextReviewAt: nextReviewAt.iso() }
```

---

## 二、发现的问题汇总

| # | 问题 | 严重程度 | 解决方案 |
|---|------|---------|---------|
| 1 | SMS短信服务商缺失 | 中危 | 补充阿里云短信选型 |
| 2 | 人工审核回调链路缺失 | 中危 | 增加审核完成→WebSocket推送链路 |
| 3 | **BullMQ Worker运行环境未定义** | **高危** | 使用 Trigger.dev 替代 |
| 4 | 规则引擎降级方案过度承诺 | 中危 | 调整为透明降级+质量提示 |
| 5 | **WebSocket在Vercel中不支持** | **高危** | 使用 Supabase Realtime 替代 |
| 6 | L1缓存在Serverless冷启动后失效 | 中危 | 降低L1命中率预期 |
| 7 | 预生成视频存储成本超预期 | 低危 | MVP仅预生成图片 |
| 8 | 儿童计数器持久化策略未定义 | 低危 | Redis计数器+数据库兜底 |

---

## 三、任务分解清单

### P0 基础层（第1周）

| 任务ID | 类型 | 描述 | 预估工时 |
|--------|------|------|---------|
| TASK-DB-001 | 数据库 | Schema设计与迁移 | 3天 |
| TASK-BE-001 | 后端 | 项目基础骨架初始化 | 1天 |
| TASK-BE-002 | 后端 | 反锁定层适配器骨架 | 2天 |
| TASK-BE-003 | 后端 | 中间件体系 | 3天 |
| TASK-BE-004 | 后端 | 异常处理框架 | 1天 |
| TASK-BE-005 | 后端 | 审计日志系统 | 2天 |
| TASK-BE-006 | 后端 | 认证模块API | 3天 |
| TASK-AI-001 | AI | AI调度器（熔断器） | 2天 |

### P1 核心功能（第2-3周）

| 任务ID | 类型 | 描述 | 预估工时 |
|--------|------|------|---------|
| TASK-BE-007 | 后端 | 异步任务队列 | 2天 |
| TASK-BE-008 | 后端 | 汉字可视化服务层 | 2天 |
| TASK-BE-009 | 后端 | 语言转换服务层 | 2天 |
| TASK-BE-010 | 后端 | 识字库服务层 | 3天 |
| TASK-BE-011 | 后端 | 缓存层实现 | 1天 |
| TASK-BE-012 | 后端 | 实时推送 | 1天 |
| TASK-AI-002 | AI | 汉字生图集成 | 2天 |
| TASK-AI-003 | AI | 语言转换集成 | 3天 |
| TASK-AI-004 | AI | 内容审核服务集成 | 3天 |
| TASK-FE-001 | 前端 | UI基础组件系统 | 2天 |
| TASK-FE-002 | 前端 | 认证页面 | 2天 |
| TASK-FE-003 | 前端 | 汉字学习页面 | 3天 |
| TASK-FE-004 | 前端 | 语言转换页面 | 2天 |
| TASK-FE-005 | 前端 | 识字库页面 | 3天 |

### P2 完善功能（第4周+）

| 任务ID | 类型 | 描述 | 预估工时 |
|--------|------|------|---------|
| TASK-FE-006 | 前端 | 学习仪表盘 | 2天 |
| TASK-FE-007 | 前端 | 无障碍深度优化 | 2天 |
| TASK-BE-013 | 后端 | 预生成脚本 | 1天 |
| TASK-FE-008 | 前端 | 管理后台 | 3天 |
| TASK-AI-005 | AI | 汉字生视频集成 | 2天 |

---

## 四、依赖关系图

```
[P0 基础层 - 并行]
TASK-DB-001 (Schema)   TASK-BE-001 (骨架)
       │                       │
       └──────────┬────────────┘
                  │
    ┌─────────────┼─────────────┐
    │             │             │
TASK-BE-002   TASK-BE-003   TASK-BE-004
(适配器)      (中间件)      (异常框架)
    │             │             │
    └─────────────┼─────────────┘
                  │
    ┌─────────────┼─────────────┐
    │             │             │
TASK-BE-005   TASK-BE-006   TASK-AI-001
(审计日志)    (认证API)     (AI调度器)

[P1 业务层]
    │
    ├─ TASK-BE-007 (任务队列)
    │      │
    │      ├─ TASK-AI-002 (生图)
    │      ├─ TASK-AI-004 (审核)
    │      └─ TASK-BE-011 (缓存层)
    │
    ├─ TASK-BE-008 (可视化服务)
    │      │
    │      └─ TASK-FE-003 (学习页面)
    │
    ├─ TASK-BE-009 (转换服务)
    │      │
    │      └─ TASK-FE-004 (转换页面)
    │
    └─ TASK-BE-010 (识字库服务)
           │
           └─ TASK-FE-005 (识字库页面)

关键路径：约 18-20 个工作日
```

---

## 五、技术风险清单

| 风险ID | 风险描述 | 严重度 | 应对策略 |
|--------|---------|--------|---------|
| RISK-001 | BullMQ在Serverless中无法运行Worker | 高危 | 使用 Trigger.dev 替代 |
| RISK-002 | Vercel不支持持久WebSocket | 高危 | 使用 Supabase Realtime |
| RISK-003 | 语言转换准确率不达标 | 中危 | few-shot调优+专项测试 |
| RISK-004 | 预生成视频存储成本超预期 | 中危 | MVP仅预生成图片 |
| RISK-005 | 人工审核队列积压 | 中危 | MVP暂不开放儿童用户 |

---

## 六、预演结论

- [x] 核心架构可行，整体设计合理
- [x] BullMQ部署和WebSocket方案已确定替代方案
- [x] 任务分解完成，可立即分发执行
- [x] 预计MVP交付：4周（2人团队并行）

---

> **高级程序员声明**：本报告完成了架构预演、问题识别、任务拆解、依赖分析与子程序员任务单准备。架构的两个关键技术决策已确定替代方案，其余任务可立即分发执行。
