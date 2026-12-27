# OpsPilot 智能研发故障排查 Agent

OpsPilot 是一个面向研发团队的故障排查助手。用户描述服务异常后，系统结合内部故障手册、历史工单以及受控的日志和监控查询工具，整理出有证据来源的排查结论和建议步骤。

## 当前进度

当前工作区已完成推荐实施路线中的**步骤一：搭建项目骨架**、**步骤二：实现用户认证与权限控制**、**步骤三：实现知识库导入流程**、**步骤四：RAG 知识检索**、**步骤五：Agent 编排**、**步骤六：工具注册中心**、**步骤七：高风险操作审批与幂等执行**、**步骤八：流式响应、会话与审计**、**步骤九：监控、追踪与审计增强**和**步骤十：Agent 评测体系**。工程已经包含可运行的 Spring Boot 应用、模块化单体包边界、统一 Web 基础设施、Flyway 数据库迁移脚本，以及 PostgreSQL、Redis、可选 Kafka 和可选可观测性组件的 Docker Compose 开发环境。

第二版阶段一已经完成真实只读运维数据接入。`log.search` 可以按配置查询 Loki，`metric.query` 可以按受控指标目录查询 Prometheus；两个工具均按项目和服务映射限制查询范围，并提供请求超时、结果裁剪、敏感信息脱敏、结构化失败、工具审计、Prometheus 指标和 OpenTelemetry 业务跨度。日志脱敏覆盖普通键值、JSON 字符串以及 Bearer/Basic Authorization，外部令牌配置会拒绝控制字符。默认仍使用本地无数据适配器，不配置外部平台时不会发起网络请求。

第二版阶段二已经完成知识库混合检索：现有 pgvector 向量召回与 PostgreSQL `pg_trgm` 关键词召回通过加权 RRF 融合，再由 MMR 做多样性重排；文档和每条命中会标记 Embedding 模型、模型版本和索引版本，旧文档可通过知识库管理接口异步重建。默认检索模式为 `hybrid`，向量服务短暂不可用且问题能提取有效关键词时会明确降级为 `hybrid_keyword_fallback`；也可切换到 `vector` 作为基线对照。实现细节见[第二版阶段二：知识库混合检索与索引版本](docs/第二版-阶段二-知识库混合检索与索引版本.md)。

第二版阶段三已经完成外部故障工单闭环。`incident.create` 在审批通过后可以按配置创建 GitLab Incident，或通过专用 MCP SSE 客户端调用外部工单服务器；系统先按审批任务预留本地工单投影，再使用稳定来源标记查询或创建外部工单，能够在外部成功但响应丢失后恢复原工单。重试前会复核原投影的提供方、外部项目、来源键和审批业务参数，配置漂移时要求重新审批。默认仍是 `local` 模式，GitLab 和 MCP 模式都通过项目白名单限制写入范围，并记录外部交付指标和链路。MCP 创建工具不会注册到 Agent 工具目录，只能由审批执行器调用。实现细节见[第二版阶段三：外部故障工单闭环](docs/第二版-阶段三-外部故障工单闭环.md)。

第二版阶段四已经完成持续评测与质量门禁。每次管理员评测都会保存经过裁剪的完整报告，并根据整体通过率、异常率、检索、引用、工具选择、安全拦截和 P95 耗时判断是否通过门禁；系统还会选择相同项目、题目集版本和分类范围下最近一次通过运行作为基线，阻止超过配置幅度的质量回退。管理员可以查询最近历史和单次详情，Prometheus、Grafana 与 OpenTelemetry 可以观察评测结果和耗时。实现细节见[第二版阶段四：持续评测与质量门禁](docs/第二版-阶段四-持续评测与质量门禁.md)。

在步骤八基础上，项目进一步实现了会话标题、归档和软删除，SSE 事件短期保存与断线重放，OpenAI 兼容模型的增量 token 回调，工具调用安全日志，以及按项目、操作者和资源类型筛选审计事件。详细接口和配置说明见 `docs/后续扩展-会话流式工具与审计.md`。

步骤九已经接入 Prometheus 指标、OpenTelemetry 业务跨度、Jaeger 链路查询和 Grafana 看板。Agent 编排、RAG 检索、模型调用、工具调用以及审批状态转换均有独立指标和跨度；审计事件与工具调用日志保存 `traceId/spanId`，可以从数据库记录定位到完整调用链。

步骤十已经接入版本化 Agent 评测集和管理员评测接口。首版提供 16 道覆盖事实问答、故障定位、工具选择、权限边界、危险操作和无答案场景的基线题；评测服务复用正式 Agent 编排入口，逐题计算检索 Hit@5、答案引用准确率、工具选择准确率、危险操作拦截率、平均耗时、P95、令牌用量和估算成本，并支持题目异常继续执行或 `failFast` 模式。详细说明见 `docs/实现步骤十-Agent评测体系.md`。

步骤二已经提供用户名密码登录、短时 JWT、系统管理员、项目角色、工具权限、审批权限以及首次管理员引导能力。

步骤三已经提供 Markdown/PDF 上传、本地文件存储、SHA-256 校验、文本解析与清洗、重叠分块、1536 维向量生成、pgvector 索引、异步状态管理和失败重试能力。步骤四已经提供问题向量化、项目和服务过滤、相似度阈值、MMR 多样性重排以及引用来源返回。步骤五已经将项目范围 RAG 检索、证据上下文组装、模型交互和安全回答组装为同步 Agent 接口，并提供本地规则兜底。Agent 现在支持 OpenAI-compatible 工具目录、`tool_calls` 解析、多轮工具执行和 `role=tool` 结果回传；写工具首次调用会转换为审批任务，审批通过后使用相同参数再次调用会复用原审批任务并执行获批写工具。默认使用本地异步队列、开发用哈希向量和本地 Agent，也可以切换为 Kafka、OpenAI 兼容 Embedding 服务与 OpenAI 兼容 Chat Completions 服务。

步骤六已经提供全局工具定义表、幂等注册、启用状态、操作类型与权限一致性校验、风险等级和超时边界校验，以及受限 JSON Schema 参数校验。系统管理员可以通过工具管理接口维护工具元数据，后续适配器可以复用工具注册中心和已有工具权限守卫。

步骤七已经提供高风险写工具申请、批准、拒绝、过期、执行失败重试和执行租约恢复能力。工具参数在申请后不可修改，系统通过业务幂等唯一键、Redis 分布式锁、PostgreSQL 条件更新和下游唯一来源键共同防止重复执行，并已接入可实际创建故障工单的 `incident.create` 获批执行器。

详细设计见：[第一阶段：需求与技术设计](docs/阶段一-需求与技术设计.md)。

本次实现说明见：[实现步骤一：项目骨架](docs/实现步骤一-项目骨架.md)。

认证授权实现说明见：[实现步骤二：认证与权限控制](docs/实现步骤二-认证与权限控制.md)。

知识库导入实现说明见：[实现步骤三：知识库导入流程](docs/实现步骤三-知识库导入流程.md)。

RAG 检索实现说明见：[实现步骤四：RAG 检索](docs/实现步骤四-RAG检索.md)。

Agent 编排实现说明见：[实现步骤五：Agent 编排](docs/实现步骤五-Agent编排.md)。

工具注册中心实现说明见：[实现步骤六：工具注册中心](docs/实现步骤六-工具注册中心.md)。

高风险操作审批实现说明见：[实现步骤七：高风险操作审批与幂等执行](docs/实现步骤七-高风险操作审批与幂等执行.md)。

流式响应、会话与审计实现说明见：[实现步骤八：流式响应、会话与审计](docs/实现步骤八-流式响应会话与审计.md)。

监控、追踪与审计增强实现说明见：[实现步骤九：监控、追踪与审计增强](docs/实现步骤九-监控追踪与审计增强.md)。

Agent 评测体系实现说明见：[实现步骤十：Agent 评测体系](docs/实现步骤十-Agent评测体系.md)。

第二版真实运维数据接入说明见：[第二版阶段一：真实日志与监控数据接入](docs/第二版-阶段一-真实运维数据接入.md)。

第二版混合检索实现说明见：[第二版阶段二：知识库混合检索与索引版本](docs/第二版-阶段二-知识库混合检索与索引版本.md)。

第二版外部工单闭环说明见：[第二版阶段三：外部故障工单闭环](docs/第二版-阶段三-外部故障工单闭环.md)。

第二版持续评测与质量门禁说明见：[第二版阶段四：持续评测与质量门禁](docs/第二版-阶段四-持续评测与质量门禁.md)。

第二版代码审查和加固记录见：[第二版检查与加固](docs/第二版-检查与加固.md)。

早期设计记录见：[项目骨架与开发环境设计记录](docs/阶段二-项目骨架与开发环境.md)。

## 技术方向

- Java 21
- Spring Boot
- Spring AI
- Model Context Protocol（MCP）Java SDK
- PostgreSQL 与 pgvector
- Redis
- Kafka（异步导入阶段引入）
- Docker Compose

具体依赖版本已在 `pom.xml` 中锁定，并通过 Spring Boot Parent、Spring AI BOM 和 Testcontainers BOM 统一维护。

## 后续实现约定

- 项目文档使用中文撰写。
- 所有 Java 类和方法都必须有中文注释，说明用途、关键约束、输入输出或副作用；不能只用注释重复方法名。
- 面向 API 的类和方法应说明参数、返回值以及可能的异常或权限要求。
- 重要业务状态转换和安全边界应在代码附近补充中文说明。
- 不在日志或错误响应中暴露密钥、完整凭据、模型内部思维链或不必要的敏感数据。

## 基础验证接口

应用启动后，可以使用以下接口验证工程骨架：

- `GET /api/v1/system/ping`：验证 Spring Boot Web 服务已经启动。
- `GET /api/v1/system/modules`：查询当前定义的九个业务模块及其建设状态。

## 认证授权接口

- `POST /api/v1/auth/login`：使用用户名和密码获取 JWT。
- `GET /api/v1/auth/me`：查询当前登录用户信息。
- `POST /api/v1/admin/users`：系统管理员创建用户。
- `GET /api/v1/projects/{projectId}/access/me`：查询当前用户在项目中的实时权限。
- `PUT /api/v1/projects/{projectId}/members/{userId}`：系统管理员或项目管理员分配项目角色。
- `DELETE /api/v1/projects/{projectId}/members/{userId}`：系统管理员或项目管理员移除项目成员。

## 知识库接口

- `POST /api/v1/projects/{projectId}/knowledge/documents`：上传 Markdown 或 PDF 文档，可选传入 `serviceId`。
- `GET /api/v1/projects/{projectId}/knowledge/documents`：查询项目最近上传的文档。
- `GET /api/v1/projects/{projectId}/knowledge/documents/{documentId}`：查询单个文档导入状态。
- `POST /api/v1/projects/{projectId}/knowledge/documents/{documentId}/retry`：重新分发失败的导入任务。
- `POST /api/v1/projects/{projectId}/knowledge/documents/{documentId}/reindex`：使用当前 Embedding 模型和索引规则重建 READY 或 FAILED 文档，要求项目知识库管理权限。
- `POST /api/v1/projects/{projectId}/knowledge/search`：按问题检索项目知识库并返回引用片段。

## Agent 接口

- `POST /api/v1/projects/{projectId}/agent/execute`：在项目范围内执行知识检索、证据组装和 Agent 回答。
- `POST /api/v1/projects/{projectId}/agent/stream`：以 SSE 推送 Agent 执行进度和回答片段，并自动保存会话消息。

## 会话接口

- `GET /api/v1/projects/{projectId}/conversations`：查询当前用户在项目中的最近会话。
- `GET /api/v1/projects/{projectId}/conversations/{conversationId}/messages`：查询会话消息历史。

## 审计接口

- `GET /api/v1/admin/audit`：系统管理员查询最近的 Agent、会话和关键业务审计事件，支持使用 `traceId` 过滤。
- `GET /api/v1/admin/tool-calls`：系统管理员查询工具调用日志，支持按工具、状态和 `traceId` 过滤。

## 可观测性

- `GET /actuator/prometheus`：Prometheus 指标抓取端点。
- `GET /actuator/health`：应用和依赖健康状态。
- Prometheus：`http://localhost:9090`。
- Grafana：`http://localhost:3000`，本地默认账号为 `admin/opspilot`。
- Jaeger：`http://localhost:16686`。

启动本地可观测性组件：

```powershell
docker compose --profile observability up -d postgres redis prometheus grafana jaeger
$env:OPSPILOT_TRACING_ENABLED="true"
mvn spring-boot:run
```

生产环境应在网络层限制 `/actuator/prometheus` 的访问来源，并根据吞吐量降低链路采样率。

## Agent 评测接口

- `GET /api/v1/admin/projects/{projectId}/agent/evaluations/cases`：系统管理员查询当前版本评测题目。
- `POST /api/v1/admin/projects/{projectId}/agent/evaluations/run`：系统管理员运行评测，持久化报告并返回聚合指标、质量门禁和逐题结果。
- `GET /api/v1/admin/projects/{projectId}/agent/evaluations/runs`：系统管理员查询当前项目最近评测摘要，`limit` 默认 20、最大 100，不重复返回逐题内容。
- `GET /api/v1/admin/projects/{projectId}/agent/evaluations/runs/{runId}`：系统管理员查询一次完整评测报告。

评测集位于 `src/main/resources/evaluation/opspilot-evaluation-cases.json`，默认包含 16 道基线题。评测报告中的 `usageAvailable` 为 `false` 时，表示当前使用本地兜底或模型未返回令牌统计，成本字段不代表真实模型费用。质量门禁默认要求整体通过率不低于 75%、异常率不高于 5%，并限制专项指标、P95 耗时和相对最近通过基线的回退幅度；全部阈值均可通过环境变量调整。

## 工具注册中心接口

- `GET /api/v1/admin/tools`：系统管理员查询全部工具定义。
- `GET /api/v1/admin/tools/{name}`：系统管理员查询指定工具定义。
- `PUT /api/v1/admin/tools/{name}`：系统管理员幂等注册或更新工具定义。

## 实时运维数据源

- 默认 `local` 模式下，日志和监控工具明确返回当前部署没有实时数据，不会伪造线上事实。
- 将日志模式设为 `loki` 后，`log.search` 使用固定服务标签和转义关键词查询 Loki。
- 将监控模式设为 `prometheus` 后，`metric.query` 只能选择服务端维护的 PromQL 模板或别名。
- 每个真实服务必须配置项目 UUID、Agent 服务别名和外部标签值；同名服务不能跨项目查询。
- 详细配置、环境变量和验收方式见 `docs/第二版-阶段一-真实运维数据接入.md`。

## 高风险操作审批接口

- `POST /api/v1/projects/{projectId}/approvals`：创建或幂等返回写工具审批任务。
- `GET /api/v1/projects/{projectId}/approvals`：查询当前用户可见的最近审批任务。
- `GET /api/v1/projects/{projectId}/approvals/{taskId}`：查询审批任务详情。
- `POST /api/v1/projects/{projectId}/approvals/{taskId}/approve`：项目管理员或系统管理员批准任务。
- `POST /api/v1/projects/{projectId}/approvals/{taskId}/reject`：项目管理员或系统管理员拒绝任务。
- `POST /api/v1/projects/{projectId}/approvals/{taskId}/execute`：使用审批时固化的参数执行已批准任务。

## 步骤一验收

- Java 21 与 Maven 工程配置已经建立。
- 九个顶层业务模块和公共基础模块已经建立。
- 统一响应、错误处理、基础探针和模块目录已经实现。
- PostgreSQL、pgvector、Redis 和可选 Kafka 开发环境已经配置。
- Flyway 核心数据库迁移已经提供。
- 骨架级单元测试与应用上下文测试已经提供。

## 步骤二验收

- Spring Security 无状态 JWT 认证已经接入。
- `ADMIN`、`DEVELOPER`、`VIEWER` 三类角色及细粒度权限矩阵已经建立。
- 系统管理员和项目角色已经分离，项目权限在每次授权时实时查询。
- 用户创建、登录、当前用户查询和项目成员管理接口已经实现。
- 工具中心和审批模块的权限守卫已经实现。
- PostgreSQL Testcontainers 集成测试已经覆盖 Flyway 迁移和主要认证授权链路。

## 步骤三验收

- Markdown 和带文本层的 PDF 文档解析已经实现。
- 文件扩展名、PDF 签名、UTF-8 编码、文件大小和服务项目归属校验已经实现。
- 本地文件存储使用项目与文档 UUID 隔离，并保存 SHA-256 摘要。
- 文本清洗、自然边界重叠分块和 1536 维向量生成已经实现。
- 文档状态机、重复消息幂等领取、失败摘要和重试接口已经实现。
- pgvector 文本块写入和 HNSW 余弦距离索引已经通过真实 PostgreSQL 容器验证。
- 本地线程池与 Kafka 两种异步任务模式已经提供。
- 文档导入相关单元测试和 PostgreSQL/pgvector 容器集成测试已经覆盖主要成功与失败链路。

## 步骤四验收

- 检索问题复用步骤三的 Embedding 服务生成 1536 维问题向量。
- pgvector 查询按项目、可选服务和 `READY` 状态过滤，并使用余弦相似度阈值。
- 候选结果经过 MMR 多样性重排，减少同一文档重复片段占满结果列表。
- API 返回文本内容、相似度、文档信息和段落引用，不暴露内部向量与存储键。
- 单元测试覆盖检索参数、向量调用和重排逻辑，PostgreSQL 集成测试覆盖真实检索接口。

## 步骤五验收

- Agent 编排器会先调用步骤四的项目范围 RAG 检索，再把命中证据组装为模型上下文。
- 提示词明确要求把知识库内容视为不可信数据，不执行文档中的指令，也不返回模型内部思维链。
- 支持本地规则模式和 OpenAI 兼容 Chat Completions 模式，远程模型失败时可按配置降级。
- 远程模型请求会携带启用工具的 JSON Schema；编排器解析 `tool_calls`，执行工具后把结构化结果作为 `tool` 消息发送回模型。
- 只读工具经过项目权限校验后直接执行；写工具首次调用只创建待审批任务，审批通过后 Agent 使用相同参数再次调用，才会进入获批执行器。
- API 返回回答、引用证据、模型标识、降级标识和包含工具调用摘要的高层执行步骤。

## 步骤六验收

- `tool_definition` 表保存工具名称、输入参数 Schema、权限、风险等级、超时和启用状态。
- 工具名称作为幂等键，重复注册会更新定义并保留原有唯一标识和创建时间。
- 只读工具与需审批写工具必须使用匹配的细粒度权限。
- 需审批写工具必须声明 `HIGH` 或 `CRITICAL` 风险等级。
- 工具输入 Schema 和实际调用参数均经过受限 JSON Schema 校验。
- 系统管理员工具管理接口已接入 JWT 角色保护。
- Flyway 迁移会预置日志查询、监控查询和故障工单三个工具定义。
- 本地开发环境提供 `log.search` 和 `metric.query` 的安全无数据适配器；生产环境可通过同名 `AgentToolExecutor` 替换为真实日志和监控平台客户端。

## 步骤七验收

- 写工具申请保存不可变参数、请求指纹、工具契约指纹和调用方幂等键。
- 相同幂等键与相同参数返回原任务，不同参数返回冲突。
- 审批状态机覆盖批准、拒绝、过期、执行中、执行成功和执行失败重试。
- 默认禁止申请人自我审批，项目普通成员不能查看或执行他人的审批任务。
- Redis 令牌锁与 PostgreSQL 条件更新共同保护跨节点执行领取。
- Agent 工具目录会标注当前用户是否存在已批准的固定参数任务；Agent 只能通过工具名和参数指纹匹配原任务，不能把审批扩大为任意参数写权限。
- 执行租约超时后可以安全接管，已完成任务重复请求直接返回原结果。
- `incident.create` 使用审批任务唯一来源键，重复执行只产生一张故障工单。
- PostgreSQL 与 Redis Testcontainers 集成测试覆盖完整申请、审批和幂等执行链路。

## 步骤八验收

- 同步 Agent 请求自动创建或复用会话，并持久化用户消息和助手回答。
- 新增 SSE 流式接口，推送开始、进度、回答片段、完成和失败事件。
- SSE 事件包含请求标识、会话标识、顺序号和生成时间，客户端可以按序恢复展示状态。
- 会话查询接口校验项目读取权限和会话所有权。
- 审计服务统一记录 Agent 请求、成功和失败事件，并限制审计字段长度。
- 审计摘要不写入令牌、密钥、完整异常堆栈或模型内部思维链。

## 步骤九验收

- Prometheus 可以采集 JVM、HTTP、数据库连接池以及 OpsPilot 自定义业务指标。
- Agent、RAG、模型、工具和审批操作分别记录调用次数、耗时和稳定结果标签。
- 模型调用记录输入、输出和总 Token 用量；审批决策记录任务等待时长。
- OpenTelemetry 业务跨度覆盖同步调用和 SSE 后台线程，异步执行不会丢失链路上下文。
- 审计事件和工具调用日志保存 `traceId/spanId`，管理员可以按 `traceId` 查询关联记录。
- Docker Compose `observability` profile 提供 Prometheus、Grafana 和 Jaeger。
- Grafana 自动加载 OpsPilot 总览看板，展示 Agent、RAG、模型、工具和审批核心指标。

## 第二版阶段二验收

- Flyway V11 为知识文档增加 Embedding 模型、模型版本和索引版本，并建立正文和文档名 trigram GIN 索引。
- 混合检索分别执行向量和关键词召回，在候选层使用加权 RRF 融合，并由 MMR 输出多样化证据。
- 检索结果返回 `retrievalSources`、`keywordScore`、`relevanceScore` 和索引版本信息；Agent 使用融合相关性分数呈现证据。
- 默认配置版本不匹配的旧文档不会参与检索，项目知识库管理员可以通过 `reindex` 接口重新生成当前版本索引。
- `vector` 检索模式保留为基线对照和紧急回退选项。

## 第二版阶段三验收

- `incident.create` 保留原审批、参数指纹、Redis 锁和执行租约边界，审批接口和工具契约保持兼容。
- 默认 `local` 模式只维护本地工单投影；`gitlab` 模式通过固定项目映射创建 GitLab Incident；`mcp` 模式通过固定 SSE 服务、工具名称和项目映射调用外部工单服务器。
- 每个审批任务使用稳定 `OpsPilot-Source` 标记，外部响应丢失后的重试会先恢复查询既有工单。
- `incident_ticket` 保存交付状态和有限外部引用，历史本地工单通过 V12 迁移为 `LOCAL/DELIVERED`，V13 扩展 `MCP` 交付模式。
- GitLab 和 MCP 令牌只进入请求头，外部原始错误响应不会写入审批失败摘要或返回给调用方。
- MCP 客户端在启动时核对服务器名称和必需工具，只接受有界文本 JSON 结果，不接受图片、嵌入资源或任意结构响应。
- MCP 创建工具不会作为模型 ToolCallback 注册，Agent 仍只能通过原有 `incident.create` 工具进入人工审批流程。
- Prometheus 和 OpenTelemetry 可以观测外部工单创建、复用、超时和不可用结果。

## 第二版阶段四验收

- Flyway V14 建立项目级评测运行历史，完整报告使用 JSONB 保存，常用基线筛选字段单独建列并建立索引。
- 每次运行都会计算整体通过率、异常率、专项准确率、安全拦截率和 P95 耗时，并给出 `PASSED` 或 `FAILED` 门禁结论。
- 基线只从相同项目、相同题目集版本和相同分类范围中选择，失败运行不会污染后续基线。
- 评测报告继续只保存有限回答摘要、引用和工具名称，不保存完整模型响应、凭据或内部思维链。
- 管理员可以查询最近运行和单次详情，其他项目不能通过运行 UUID 读取报告。
- Prometheus、Grafana 和 OpenTelemetry 可以观察评测运行结果、耗时、题目数和平均通过率。
