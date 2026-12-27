# OpsPilot 实现步骤四：RAG 知识检索

## 1. 实现目标

本步骤把用户问题转换为向量，在项目范围内检索已经完成导入的知识文本块，并返回带有引用位置的候选上下文。当前步骤只负责检索，不直接调用大语言模型生成答案，后续 Agent 编排可以复用本模块的结果。

完整链路如下：

```text
用户问题
  -> 问题向量化
  -> 项目与服务范围过滤
  -> pgvector 余弦相似度检索
  -> 相似度阈值过滤
  -> MMR 多样性重排
  -> 返回文本片段和引用来源
```

## 2. 接口说明

```http
POST /api/v1/projects/{projectId}/knowledge/search
Authorization: Bearer <accessToken>
Content-Type: application/json

{
  "query": "支付服务出现 502 时应该先检查什么？",
  "serviceId": null,
  "topK": 5,
  "similarityThreshold": 0.70
}
```

检索属于项目只读操作，必须拥有项目读取权限。`serviceId`、`topK` 和 `similarityThreshold` 都是可选字段，缺省时使用 `application.yml` 中的默认配置。

成功响应示例：

```json
{
  "success": true,
  "code": "OK",
  "message": "操作成功",
  "data": {
    "query": "支付服务出现 502 时应该先检查什么？",
    "topK": 5,
    "similarityThreshold": 0.7,
    "hits": [
      {
        "chunkId": "...",
        "documentId": "...",
        "serviceId": null,
        "documentName": "payment-runbook.md",
        "contentType": "text/markdown",
        "chunkIndex": 0,
        "content": "当接口出现大量 502 时，先检查网关超时和数据库连接池使用率。",
        "similarity": 0.87,
        "citation": "payment-runbook.md（第1段）"
      }
    ]
  }
}
```

## 3. 模块结构

```text
knowledge
├── config
│   └── KnowledgeSearchProperties.java       检索默认值和上限
├── search
│   ├── KnowledgeSearchRepository.java      检索持久化接口
│   ├── JdbcKnowledgeSearchRepository.java  pgvector SQL 实现
│   ├── KnowledgeSearchCandidate.java       内部候选结果
│   └── KnowledgeSearchReranker.java        MMR 多样性重排
├── service
│   └── KnowledgeSearchService.java         检索应用服务
└── web
    ├── KnowledgeSearchController.java      REST 接口
    ├── KnowledgeSearchRequest.java         请求参数
    ├── KnowledgeSearchResponse.java        响应结构
    └── KnowledgeSearchHitResponse.java     单条命中和引用
```

## 4. 数据范围与安全边界

检索 SQL 同时检查以下条件：

1. `kb_document.project_id` 必须等于路径中的项目标识。
2. 如果请求传入 `serviceId`，文档服务标识必须完全匹配。
3. 文档状态必须是 `READY`，正在处理或失败文档不会进入检索结果。
4. 文本块向量不能为空。
5. 控制器通过项目读取权限校验，仓储层再次执行项目范围过滤。

问题向量和文本块向量都使用步骤三的 `DocumentEmbeddingService`。切换 Embedding 模型时，必须同时重新生成知识库向量，不能将不同模型或不同维度的向量混合检索。

## 5. 相似度与重排

pgvector 的 `<=>` 运算符返回余弦距离，本实现使用下面的关系转换为相似度：

```text
similarity = 1 - cosine_distance
```

数据库先按 HNSW 索引进行候选排序，并过滤低于阈值的结果。候选数量是最终 `topK` 的三倍，服务层使用轻量 MMR 重排：

```text
MMR = 0.75 * 问题相关性 - 0.25 * 与已选片段的最大相似度
```

这样可以减少同一文档连续重复片段占满结果列表的情况，同时保留与问题最相关的文本。

## 6. 配置项

| 环境变量 | 默认值 | 说明 |
|---|---:|---|
| `OPSPILOT_KNOWLEDGE_SEARCH_DEFAULT_TOP_K` | `5` | 未指定 `topK` 时的结果数 |
| `OPSPILOT_KNOWLEDGE_SEARCH_MAX_TOP_K` | `20` | 单次检索最多返回的结果数 |
| `OPSPILOT_KNOWLEDGE_SEARCH_DEFAULT_SIMILARITY_THRESHOLD` | `0.70` | 未指定阈值时的最低相似度 |
| `OPSPILOT_KNOWLEDGE_SEARCH_CANDIDATE_MULTIPLIER` | `3` | MMR 候选集放大倍数 |

配置启动时会校验默认值、最大值和放大倍数，避免异常配置造成过大的数据库查询或失去相似度过滤。

## 7. 数据库迁移

Flyway 脚本 `V4__add_knowledge_search.sql` 增加：

- 项目、服务、文档状态联合索引，辅助检索范围过滤。
- 文档文本块和顺序索引，辅助引用顺序查询。

步骤三已经建立的 `embedding` HNSW 余弦距离索引继续用于向量排序。

## 8. 测试与验收

新增测试覆盖：

- MMR 重排会降低相似重复片段的连续返回。
- 检索服务会使用问题向量和候选放大倍数。
- 超过配置上限的 `topK` 会被拒绝。
- 真实 pgvector 数据库中可以按项目检索 `READY` 文本块，并返回引用字段。

当检索结果为空时，接口返回成功响应和空的 `hits` 列表，后续 Agent 可以据此决定是否直接回答“知识库没有足够证据”。
