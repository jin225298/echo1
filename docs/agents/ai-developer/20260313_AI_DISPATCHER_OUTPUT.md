# AI程序员输出

## 元信息
- Agent: ai-developer
- 任务ID: TASK-AI-001
- 开始时间: 2026-03-13T16:00:00+08:00
- 完成时间: 2026-03-13T19:00:00+08:00
- 状态: 已完成

## 输入
实现AI调度器和熔断器，统一管理所有AI服务调用。

## 思考过程

### 熔断器状态机
```
closed ──[失败≥5次]──▶ open ──[等待30s]──▶ half-open
    ▲                                            │
    └──────────[成功≥3次]────────────────────────┘
                              [任意失败]──▶ open
```

### 主备切换策略
- 生图: 通义万相 → 智谱CogView → 降级占位图
- 文本: 通义千问 → DeepSeek → 直接抛异常
- 审核: 阿里云内容安全 → 不降级

## 输出

### 文件清单

| 文件 | 说明 |
|------|------|
| `src/config/ai.config.ts` | AI服务配置 |
| `src/server/lib/ai/circuit-breaker.ts` | 熔断器实现 |
| `src/server/lib/ai/dispatcher.ts` | AI调度器 |
| `src/server/lib/ai/prompts/index.ts` | Prompt模板 |
| `src/server/lib/ai/providers/qwen.ts` | 通义千问 |
| `src/server/lib/ai/providers/deepseek.ts` | DeepSeek |
| `src/server/lib/ai/providers/wanx.ts` | 通义万相 |
| `src/server/lib/ai/providers/cogview.ts` | 智谱CogView |
| `src/server/lib/ai/providers/content-review.ts` | 内容审核 |
| `src/__tests__/ai/circuit-breaker.test.ts` | 单元测试 |

### 超时控制

| Provider | 超时时间 |
|---------|---------|
| 通义千问/DeepSeek | 30s |
| 通义万相（轮询） | 60s |
| 智谱CogView | 60s |
| 阿里云内容安全 | 10s |

### Prompt版本化
```typescript
// 自动使用activeVersion
buildCharVisualizationPrompt('水', '水墨')
buildSignToStandardPrompt('我 买 苹果 超市', 'daily')
```

## 验收
- [x] 熔断器单元测试通过（9个用例）
- [x] 主备切换逻辑正常
- [x] Prompt模板版本化管理
- [x] 所有AI调用有超时控制

## 使用示例
```typescript
import { getAIDispatcher, PromptTemplates } from '@/server/lib/ai'

const dispatcher = getAIDispatcher()

// 生图
const result = await dispatcher.generateImage(
  PromptTemplates.build.charVisualization('水', '水墨')
)

// 文本
const text = await dispatcher.generateText(
  PromptTemplates.build.signToStandard('我 买 苹果', 'daily')
)

// 审核（不降级）
const review = await dispatcher.reviewContent(imageBuffer, 'image')
```

## 备注
- 需配置各AI服务的API Key
- 内容审核服务不可用时直接报错
