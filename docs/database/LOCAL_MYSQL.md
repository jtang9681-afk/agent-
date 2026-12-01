# 本机 MySQL：Java / Python 共存

Java 的 `mysql` profile 连接 `127.0.0.1:3306/heartharbor_py`。已有 Python 表的字段和 Java JPA 映射不兼容，因此 Java 的实体表、角色集合表统一使用 `java_` 前缀；外键仍关联 Java 表。Python 历史账号、会话和报告不会自动迁移到 Java。

凭据保存在 `%LOCALAPPDATA%\HeartHarbor\mysql-credential.xml`，采用当前 Windows 用户的 DPAPI 加密，不写入 YAML。`scripts/run-mysql.ps1` 仅在启动子进程时注入 `DB_USERNAME` / `DB_PASSWORD`。IDEA 单独启动仍需设置这两个环境变量并启用 `mysql` profile。

```powershell
mvn package
# 首次建 java_* 表：仅在已核对映射后使用。
.\scripts\run-mysql.ps1 -InitializeSchema
# 后续启动只检查映射；缺表或字段不兼容会明确失败。
.\scripts\run-mysql.ps1
```

可用 `-Background` 隐藏启动并将日志写到 `logs/`。额外 Spring 参数使用 `-ApplicationArguments` 传入。正常启动默认 `ddl-auto=validate`；初始化模式采用 `update`，作用范围是所有 Java 前缀表，不会改动 Python 同名表。此方式用于本机开发；正式部署仍需审阅独立迁移。

`V20261130_01__create_mcp_invocation_audits.sql` 是原来无前缀部署的人工脚本，**不要直接在此共存配置中执行**；这里审计表实际名称为 `java_mcp_invocation_audits`，由首次 Java 初始化一起创建。该脚本不会自动执行。

MySQL profile 的 Chroma 默认集合也隔离为 `heartharbor_java_knowledge` 与 `heartharbor_java_user_memory`，避免 Python 文档 ID 与 Java 数据库 ID 混用。Redis 短期会话键两版原本使用不同前缀。

数据库启动和账号验证不等于模型/MCP/SMTP/Excel 端到端验证；各外部服务需要单独配置和验收。模型密钥继续通过 `DEEPSEEK_API_KEY` 注入。

2026-11-30 本机验证：MySQL 8.0.41，已初始化 17 张 Java 表及 46 个知识分块；原有 13 张 Python 表的 CHECKSUM、列数前后一致。初始化修复了长文本默认映射为 TINYTEXT 的问题，相关列实际为 MEDIUMTEXT。初始化后使用 validate 再次启动成功，健康检查及账号/角色权限检查通过。临时验证进程已停止；日常使用上述脚本启动，并配置真实模型等依赖。
