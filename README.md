# HeartHarbor Agent

HeartHarbor 是基于 Java / Spring Boot 开发的**校园心理支持与智能预警多 Agent 平台**，支持意图路由、心理知识混合检索、后台风险识别、独立安全审核修订以及高风险异步预警闭环。

## 核心特性

- **Agent Runtime Harness**：通过 `HeartHarborAgentHarness` 将 Agent 调度、消息落库、运行轨迹（Run Trace）、用户画像更新、心理报告保存与后置工具编排解耦，保证调用链可审计、可追踪。
- **Blackboard 多 Agent 协作与安全审核闭环**：基于 `CollaborationBlackboard` 与 `CoordinatorTaskBoard` 维护每轮任务板与产物（Artifact），由独立 `SafetyAgent` 审核候选回复提案，支持有限轮次修订（默认最多 2 轮，每次修订生成新 `artifactId`），超限或审核异常时 fail-closed 走确定性安全兜底。
- **动态路由混合 RAG**：`SupervisorAgent` 先识别 `CHAT / CONSULT / RISK`，闲聊直接走陪伴路径不查知识库；咨询与高风险路径执行 Chroma 向量检索（空结果本地兜底）+ BM25 混合融合与重排，并支持检索不足时自动改写补查。
- **分层记忆与上下文压缩**：`MemoryAgent` 优先读取 Redis 短期会话记忆，缺失时回源 MySQL 并回填 Redis；结合历史滑窗裁剪、摘要压缩与 Chroma 长期用户画像召回，生成 `memoryBrief` 与受限长度的 `modelHistory`。
- **动态业务 Skill**：`HeartHarborSkillRegistry` 支持从 classpath 及可选外部目录动态加载与校验 `SKILL.md`，支持 `reload()` 原子热刷新；高风险场景强制叠加安全处理计划，管理员端支持生成交接摘要。
- **MCP 工具与持久化异步队列**：通过 Spring AI MCP 封装 Excel 台账写入、风险个案创建/备注与高风险预警工具；后台持久化队列支持报告行悲观锁幂等入队、依赖顺序（`EXCEL_REPORT -> CASE_CREATE -> ALERT_SEND`）、数据库固定窗口限流、有限重试、死信队列（Dead Letter）与过期租约恢复，避免阻塞学生端 SSE 流式回复。
- **Engineering Harness 与评测体系**：内置确定性自动化回归套件（Agent 协作、安全审核与修订、上下文压缩、Skill 动态加载、工具治理与 MCP 鉴权）以及 Java 端到端输出/风险评测（`ResponseEvaluationService`）和 RAG 评测能力。

## 技术栈

- **核心框架**：Java 17、Spring Boot 3.3.5、Spring AI 1.0.0、Spring WebFlux（SSE）、Spring Data JPA、Spring Security
- **存储与检索**：MySQL 8 / H2、Redis、Chroma（向量检索）
- **协议与工具**：MCP（Model Context Protocol）、Apache POI（Excel）、Spring Mail（SMTP）、Docker / Docker Compose

## 项目目录

```text
src/main/java/com/heartharbor/agent
├── config                 # AI/MCP/Security/MySQL 表隔离配置
├── controller             # Chat(SSE) / Knowledge / Report / Profile / Memory API
├── domain                 # JPA 实体（消息、会话、报告、轨迹、队列、死信、审计、限流桶等）
├── dto                    # 请求与响应对象
├── repository             # Spring Data JPA Repository（含悲观锁查询）
├── security               # 认证主体与 MCP 内部令牌过滤器
└── service
    ├── agent              # HeartHarborAgentHarness、Blackboard、Coordinator、7 个专家 Agent 与 SkillRegistry
    ├── ai                 # Spring AI 模型适配器、Prompt 模板与风险词库
    ├── eval               # ResponseEvaluationService 端到端输出与风险评测
    ├── knowledge          # 切块、Chroma/BM25 混合检索、Reranker 与 RAG 评测
    ├── memory             # Redis 短期记忆与 MySQL/Chroma 长期用户画像
    └── mcp                # MCP Server/Client 工具、Excel 写入、SMTP/日志预警与幂等审计
```

## 多 Agent 协作与安全审核流

每轮对话在硬性步数预算（`MAX_ROUNDS = 12`）内运行，防止心理安全场景中出现无限循环：

```text
MemoryAgent (读取 Redis/MySQL 与画像、滑窗压缩)
  -> SupervisorAgent (意图分类：CHAT / CONSULT / RISK)
     ├── CHAT    -> CompanionAgent (普通陪伴回复提案)
     └── CONSULT / RISK
           -> KnowledgeAgent (混合 RAG 检索与补查)
           -> RiskGuardianAgent (后台心理状态与风险等级评估)
           -> CounselorAgent (结合 Skill 与知识生成支持提案)
  -> SafetyAgent (独立安全审核)
     ├── APPROVED -> Coordinator 采纳匹配 artifactId -> SSE 最终输出安全门禁 -> 推流
     ├── REVISE   -> 回复 Agent 按脱敏建议修订（最多 2 轮，生成新 artifactId）-> 再次审核
     └── FALLBACK -> 确定性安全兜底
```

## 快速启动

### 1. 环境要求

| 组件 | 版本 / 用途 | 说明 |
| --- | --- | --- |
| JDK | 17+ | 构建与运行必需 |
| Maven | 3.9+ | 构建与测试必需 |
| MySQL / Redis / Chroma | 可选（Docker Compose 一键启动） | 默认本地开发可使用 H2 |

### 2. 配置大模型并启动（本地开发）

默认使用 OpenAI 兼容接口（如 DeepSeek），通过环境变量注入 API Key（切勿将密钥写入配置文件或代码库）：

```bash
export DEEPSEEK_API_KEY=your_api_key
mvn spring-boot:run
```

Windows PowerShell：

```powershell
$env:DEEPSEEK_API_KEY="your_api_key"
mvn spring-boot:run
```

应用启动后默认监听 `http://localhost:8080`，健康检查接口为 `GET /actuator/health`。

> 首次启动会初始化演示账号 `student / student123` 与 `admin / admin123`，仅用于本地开发演示；生产部署前请替换认证与账号初始化逻辑。

### 3. Docker Compose 依赖部署（MySQL / Redis / Chroma / Mailpit）

```bash
docker compose up -d mysql redis chroma mailpit
```

使用 `mysql` profile 启动（默认 `ddl-auto=validate`，并通过 `JavaTableNamingStrategy` 为业务表添加隔离前缀）：

```bash
DB_USERNAME=your_user \
DB_PASSWORD=your_password \
DEEPSEEK_API_KEY=your_api_key \
mvn spring-boot:run -Dspring-boot.run.profiles=mysql
```

## 常用配置项

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `SERVER_PORT` | `8080` | 应用端口 |
| `DEEPSEEK_API_KEY` | 空 | OpenAI 兼容模型 API Key |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | H2 文件库 | 数据库连接配置 |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` | Redis 短期记忆连接 |
| `USE_CHROMA` / `CHROMA_BASE_URL` | `true` / `http://localhost:8000` | Chroma 向量库配置 |
| `MCP_SERVER_ENABLED` / `MCP_CLIENT_ENABLED` | `true` / `false` | Spring AI MCP Server/Client 开关 |
| `MCP_INTERNAL_TOKEN` | 空 | MCP 内部调用鉴权令牌 |
| `MCP_EXCEL_MODE` | `local` | `local`、`http` 或 `mcp` |
| `MCP_EMAIL_MODE` | `log` | `log`、`smtp`、`http` 或 `mcp` |
| `TOOL_ALERT_EMAILS_PER_MINUTE` | `30` | 预警邮件数据库固定窗口限流阈值 |

## 自动化测试与 Engineering Harness

无需外部密钥即可运行完整确定性回归测试：

```bash
# 全量单测与集成测试
mvn test

# Engineering Harness 专项回归（Agent 协作、安全修订、上下文压缩、Skill 动态加载、MCP 与输出评测）
mvn -Pengineering-harness test

# 打包可执行 Jar
mvn -q package
```

## API 调用示例

```bash
# 学生端 SSE 流式对话
curl -N -u student:student123 \
  -H 'Content-Type: application/json' \
  -d '{"message":"我最近很焦虑，晚上总是睡不着"}' \
  http://localhost:8080/api/chat/stream

# 管理员查看后台心理报告
curl -u admin:admin123 http://localhost:8080/api/admin/reports

# 学生查看自身画像记忆
curl -u student:student123 http://localhost:8080/api/profile/memory
```
