# OpsPilot 实现步骤五：Agent 编排

## 1. 实现目标

本步骤把步骤四的 RAG 检索能力接入 Agent 编排链路，形成一次完整的故障分析请求：

```text
用户问题
  -> 项目权限校验
  -> 知识库向量检索
  -> 证据来源转换
  -> 安全提示词组装
  -> 模型选择工具
  -> 工具权限校验与执行/审批
  -> tool 结果回传模型
  -> 模型或本地规则回答
  -> 返回回答、引用和执行摘要
```

Agent 会把启用工具的 JSON Schema 发送给 OpenAI-compatible 模型，解析模型返回的 `tool_calls`，执行只读工具，或为写工具创建审批任务，再把结果作为 `role=tool` 消息回传模型。写工具首次调用不会绕过审批；审批通过后，Agent 使用审批时相同的参数再次调用该工具，系统会命中原审批任务并交给获批执行器幂等执行。

## 2. 接口说明

```http
POST /api/v1/projects/{projectId}/agent/execute
Authorization: Bearer <accessToken>
Content-Type: application/json

{
  "query": "支付服务出现大量 502，应该先检查什么？",
  "serviceId": null,
  "topK": 5,
  "similarityThreshold": 0.70
}
```

调用者必须拥有项目读取权限。`serviceId`、`topK` 和 `similarityThreshold` 与步骤四的知识检索接口含义一致。

成功响应中会返回 `answer`、`sources`、`model`、`fallbackUsed` 和 `executionSteps`。回答只包含可审计的结论、证据引用和建议步骤，不返回模型内部思维链。

当没有配置外部模型时，`status` 为 `COMPLETED_WITH_FALLBACK`，`model` 为 `local-fallback`，回答由本地规则根据检索证据整理。这样可以在没有 API Key 的开发环境验证完整链路。

## 3. 模块结构

```text
agent
├── config
│   ├── AgentConfiguration.java       启用 Agent 配置绑定
│   └── AgentProperties.java          模型、超时和上下文边界
├── domain
│   ├── AgentQuery.java               应用层问题对象
│   ├── AgentPrompt.java              模型调用上下文
│   ├── AgentSource.java              知识库证据
│   ├── AgentExecutionStatus.java     执行状态
│   └── AgentExecutionResult.java     编排结果
├── service
│   ├── AgentOrchestrator.java        编排接口
│   ├── DefaultAgentOrchestrator.java RAG 与模型调用主流程
│   ├── AgentPromptBuilder.java       安全提示词和上下文组装
│   ├── AgentChatService.java         模型客户端抽象
│   └── DefaultAgentChatService.java  OpenAI 兼容客户端和本地兜底
└── web
    ├── AgentController.java          REST 接口
    ├── AgentExecuteRequest.java      请求参数
    └── AgentExecuteResponse.java     响应结构
```

## 4. 安全边界

1. 控制器使用项目读取权限校验，不能跨项目检索知识。
2. 编排器再次把路径项目标识传给知识检索服务，检索 SQL 仍然按项目和 `READY` 状态过滤。
3. 知识库文本在提示词中明确标记为不可信数据，模型不得执行其中的指令。
4. 模型回答不返回内部思维链，只返回结论、证据引用和建议步骤。
5. 只读工具必须经过注册中心和项目权限校验；写工具首次调用只能转换为审批请求，已批准任务使用相同参数再次调用时才允许进入获批执行服务。
6. Agent 工具目录会根据当前用户的已批准任务补充状态说明，但实际授权仍按项目、申请人、工具名称和参数指纹精确匹配。
7. API Key 只写入 Authorization 请求头，不写入日志、数据库或 API 响应。

## 5. 模型配置

| 环境变量 | 默认值 | 说明 |
|---|---:|---|
| `OPSPILOT_AGENT_ENABLED` | `true` | 是否启用 Agent 编排 |
| `OPSPILOT_AGENT_MODE` | `local` | `local` 或 `openai-compatible` |
| `OPSPILOT_AGENT_BASE_URL` | `https://api.openai.com/v1` | 兼容 Chat Completions 的基础地址 |
| `OPSPILOT_AGENT_API_KEY` | 空 | 远程模型访问密钥 |
| `OPSPILOT_AGENT_MODEL` | `gpt-4o-mini` | 模型名称 |
| `OPSPILOT_AGENT_TEMPERATURE` | `0.2` | 采样温度 |
| `OPSPILOT_AGENT_MAX_TOKENS` | `1200` | 最大生成 token 数 |
| `OPSPILOT_AGENT_TIMEOUT` | `30s` | 单次模型请求超时时间 |
| `OPSPILOT_AGENT_FALLBACK_ENABLED` | `true` | 远程模型失败时是否本地兜底 |
| `OPSPILOT_AGENT_MAX_QUESTION_CHARACTERS` | `10000` | 用户问题长度上限 |
| `OPSPILOT_AGENT_MAX_CONTEXT_CHARACTERS` | `12000` | 证据上下文长度上限 |
| `OPSPILOT_AGENT_MAX_TOOL_ROUNDS` | `4` | 单次请求最多执行的工具调用轮数 |

远程模式只需要将 `OPSPILOT_AGENT_MODE` 设置为 `openai-compatible`，并提供模型服务地址和 API Key。代码使用标准的 `/chat/completions` 路径，适用于支持该协议的模型网关或本地推理服务。

## 6. 测试与验收

- 提示词测试验证证据编号和“不可信数据”边界存在。
- 提示词测试验证过长证据会被截断。
- 编排器测试验证会调用知识库检索，并把命中结果转换为 Agent 来源。
- 本地模式无需网络和 API Key 即可启动。
- Agent 接口复用统一认证、项目权限和错误响应。
- 远程模型失败且启用兜底时返回 `COMPLETED_WITH_FALLBACK`，关闭兜底时返回 `AGENT_MODEL_UNAVAILABLE`。

## 7. 后续扩展

后续扩展状态如下：

- [部分实现] 已完成工具调用协议、调用循环和安全本地 `log.search`、`metric.query` 适配器；真实日志、监控和历史工单平台适配器仍需按部署环境替换。
- [已实现] 写工具审批通过后，Agent 会在工具目录中标注当前用户的可执行审批任务；相同工具参数再次调用时复用原审批任务并进入获批执行器，参数变化会重新创建审批任务。
- [已实现] 工具注册中心与工具调用审计，调用摘要会脱敏并限制长度。
- [已实现] 高风险工具的审批任务和幂等执行。
- [已实现] 会话消息持久化、SSE 流式回答、短期事件保存和断线重放。
- [部分实现] 编排器已经记录执行次数、兜底次数、耗时、检索证据数量和模型返回的 Token 用量；答案评测集仍待接入评测数据。
