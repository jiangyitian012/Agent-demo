# AI Center LangGraph4j

这是独立的 AI 服务端与控制台。后端使用 Spring Boot、MyBatis-Plus、LangGraph4j，以及基于 Redisson 的 RedisSaver；代码包名为 `com.aic4j`，业务数据保存在独立的 `ai-lg4j` 数据库中。前后端不依赖原 AI 中台服务。

## 目录

- `backend`：后端代码和 Maven 配置。
- `database/mysql`：MySQL 建表、现有表注释升级及 Mapper XML。
- `database/milvus`：Milvus 向量集合与索引实现说明。
- `frontend`：Vue 控制台；顶部“使用文档”包含架构图和第三方接入说明。
- `docs/langgraph4j-guide.md`：图的结构、节点职责与调试路径。
- `docs/architecture-and-internals.md`：完整架构图、各技术实现、知识检索与长期记忆原理。
- `scripts`：启动脚本与基础验证脚本。

## 本地启动

仓库不包含本机配置文件 `backend/src/main/resources/application.yml` 和运行时密钥 `backend/data/master.key`。首次克隆后，将 `application-example.yml` 复制为 `application.yml`，并通过环境变量设置 `DB_PASSWORD`；模型密钥可在控制台中配置。不要提交本机配置文件、主密钥或构建产物。

准备 JDK 17、Maven、Node.js 20.19 以上或 22.12 以上，以及 MySQL、Redis 和 Milvus。默认 MySQL 地址为 `127.0.0.1:3307`，Redis 地址为 `127.0.0.1:6380`；向量数据库在控制台模型配置页面维护。

首次使用时创建独立数据库，以下语句不会删除现有库：

```sql
CREATE DATABASE IF NOT EXISTS `ai-lg4j` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

后端启动时只创建本项目所需的数据表并保留已有记录：

```powershell
Set-Location .\backend
mvn spring-boot:run
```

另开终端启动前端：

```powershell
Set-Location .\frontend
npm ci
npm run dev
```

控制台默认为 http://127.0.0.1:18112 ，后端默认为 http://127.0.0.1:28092 ，均默认只监听本机。Windows 用户也可从项目根目录运行 `.\scripts\start.ps1`。环境变量包括 `DB_HOST`、`DB_PORT`、`DB_USER`、`DB_PASSWORD`、`REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`、`REDIS_DATABASE` 和 `SERVER_PORT`；单独启动前端时，可用 `VITE_API_TARGET` 指定后端地址。

## 模型、知识与记忆

“模型配置”中可维护 DeepSeek、智谱 GLM、百炼对话模型，以及百炼的向量和重排序模型。每种模型均提供连通性测试。检索模型通过百炼 DashScope Java SDK 调用；默认建议 1024 维、召回 20 条候选、重排序保留 5 条。知识库可选择模型和本地 Milvus 实例，上传文档后预览分片、创建版本并发布；索引任务、召回记录、问答和对比结果可在知识库详情中查看。支持 TXT、Markdown、DOC、DOCX、PDF、XLS、XLSX 文本解析。

“文档与语音模型”可分别配置和测试 DeepSeek OCR、ASR 和 TTS，可复用已配置的 DeepSeek 对话密钥。知识上传可选择本地解析或 OCR；自动分片保留可识别的章节、问答、表格和列表。智能体可设置携带 0–30 轮短期对话，以及纯文本或三段式语音管线。语音调试使用浏览器授权的麦克风录制 WAV，依次执行 ASR、对话和 TTS，并由当前扬声器播放；识别为整段处理。

记忆库支持事实与事件、用户画像和技能规则，支持画像字段、有效期、确认、变更历史、抽取任务和按实体清除。智能体可挂载记忆库并选择只读或读写规则。读写挂载在会话完成后创建抽取任务；模型只分析用户本轮原话，服务端对结果进行原文与敏感信息校验，不将助手的推测直接保存为记忆。事件明确改期、取消或完成时，会核验唯一目标并保存变更历史；目标不明确时保留为待关联。记忆库可选启用语义索引，索引保存在本项目 MySQL，语义召回仍按库和实体隔离。

模型密钥及向量数据库凭据使用 AES-GCM 加密保存在独立数据库中，接口不会返回密文或明文。主密钥默认位于后端目录 `data/master.key`，备份数据库时必须一并安全备份；删除或替换该文件会使已有密钥无法解密。可通过 `AIC4J_MASTER_KEY_FILE` 指定路径。请勿将密钥放进源码或版本控制。

## 第三方接入

打开控制台顶部“使用文档”，在“第三方接入”中创建绑定智能体的凭据。凭据只展示一次，服务端保存 SHA-256 哈希。

```http
POST /api/open/v1/chat
Authorization: Bearer <接入凭据>
Content-Type: application/json

{
  "agentId": 1,
  "userId": "external-user-001",
  "sessionId": "conversation-001",
  "message": "你好"
}
```

`userId` 与 `sessionId` 用于区分 Redis 会话，记忆库中同一 userId 跨会话共享长期记忆。旧字段 `userKey` 仍兼容，若两个字段同时提供，值必须一致。自定义记忆挂载字段从 `memoryEntities` 获取；也可通过 `memoryEntities.userId` 显式指定 userId 挂载的实体。接入方必须验证实体身份。只暴露受保护的 `/api/open/v1`，管理接口应留在可信网络。对外部署需要 HTTPS 网关、限流、审计以及数据库、Redis、Milvus 的访问控制；当前实现没有多租户隔离和高可用保障。

第三方可在 `/api/open/v1/agents/{agentId}/memory-libraries/{libraryId}` 下搜索和管理授权记忆、提交异步抽取与查询任务；新增和抽取要求 `Idempotency-Key`。语音接口为 `/api/open/v1/agents/{agentId}/voice/asr` 和 `/tts`，使用绑定智能体的 Bearer 凭据及该智能体已配置的语音模型。详细字段见 [架构与技术实现](docs/architecture-and-internals.md)。

## 已知边界

- 文件上限为 32 MB；解析预览使用本进程有限队列和短期内存，重启后需要重新预览，大文档的 OCR 可能需要较长时间。
- 向量索引任务在当前单实例进程中执行，失败后在“处理任务”中手动重试；尚无分布式任务租约和跨库事务。
- 记忆抽取通过模型生成 JSON，事件关联需要唯一证据；歧义会保留待关联并可手动处理，复杂指代与原 AI 中台的完整生产机制仍有差异。
- RedisSaver 检查点默认不会自动过期，可能包含对话内容；可在调试页清除当前会话。示例没有实现多实例会话锁、流式输出或管理端登录权限。
- 模型输出和文本召回结果不构成事实保证；检索效果受切片、问题表达和模型配置共同影响。

## 验证

```powershell
Set-Location .\backend
mvn test
Set-Location ..\frontend
npm run build
```
