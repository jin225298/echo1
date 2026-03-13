# 数据库程序员输出

## 元信息
- Agent: database-developer
- 任务ID: TASK-DB-001
- 开始时间: 2026-03-13T16:00:00+08:00
- 完成时间: 2026-03-13T18:00:00+08:00
- 状态: 已完成

## 输入
实现"字见"系统完整的数据库Schema、RLS行级安全策略、关键查询索引。

## 思考过程

### 表设计原则
1. UUID v7作为主键（时间有序）
2. 字段级加密存储敏感数据
3. 软删除vs硬删除的选择
4. 索引策略优化查询

### 关键设计决策
1. 手机号使用AES-256-CBC加密，确定性加密支持WHERE查询
2. 部分索引通过migration.sql补充（Prisma不支持WHERE子句）
3. 覆盖索引消除回表

## 输出

### 文件清单

| 文件 | 说明 |
|------|------|
| `zijing/prisma/schema.prisma` | Prisma Schema主文件 |
| `zijing/prisma/migrations/.../migration.sql` | 初始迁移SQL |

### 表结构概览

| 表名 | 说明 | 关键字段 |
|------|------|---------|
| profiles | 用户表 | phone_enc, role, status |
| user_sessions | 会话表 | token_hash, revoked_at |
| word_books | 识字库表 | user_id, name, is_default |
| word_book_items | 识字库条目 | mastery_level, ease_factor, next_review_at |
| learning_records | 学习记录 | character, action_type, accuracy |
| translate_history | 转换历史 | input_text, output_text |
| visual_contents | 可视化内容 | character, style, storage_url |
| object_char_mappings | 物体-汉字映射 | object_label_en, char_zh |
| object_recognition_records | 物体识别记录 | label_zh, confidence |

### 索引设计

| 索引名 | 类型 | 说明 |
|--------|------|------|
| idx_wbi_review | 部分索引 | WHERE mastery_level < 5 |
| idx_lr_user_ts | 覆盖索引 | INCLUDE character, action_type |
| idx_vc_char_style_pregenerated | 部分唯一索引 | WHERE is_pregenerated AND approved |

## 验收
- [x] 所有表通过prisma validate
- [x] 索引设计符合高频查询
- [x] 字段类型正确
- [x] 关联关系正确

## 执行命令
```bash
cd zijing
pnpm install
npx prisma generate
npx prisma migrate dev --name init_schema
```

## 备注
- 需配置PHONE_ENCRYPTION_KEY和PHONE_ENCRYPTION_IV环境变量
- IV一旦投产不可更改
