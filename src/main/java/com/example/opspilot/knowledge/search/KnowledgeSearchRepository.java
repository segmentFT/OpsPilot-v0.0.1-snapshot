package com.example.opspilot.knowledge.search;

import com.example.opspilot.knowledge.domain.KnowledgeIndexMetadata;
import java.util.List;
import java.util.UUID;

/**
 * 知识库多通道检索持久化接口。
 *
 * <p>接口明确要求传入项目范围，避免上层调用者忘记隔离不同项目的知识数据。</p>
 */
public interface KnowledgeSearchRepository {

    /**
     * 在指定项目内按余弦相似度查询已经就绪的文本块。
     *
     * @param projectId 项目唯一标识
     * @param serviceId 可选服务唯一标识；为空时查询项目内全部服务文档
     * @param queryEmbedding 用户问题向量
     * @param candidateLimit 数据库返回的候选数量
     * @param similarityThreshold 最低余弦相似度
     * @param indexMetadata 当前允许参与检索的模型和索引版本
     * @return 按相似度倒序排列的候选结果
     */
    List<KnowledgeSearchCandidate> searchVector(
            UUID projectId,
            UUID serviceId,
            float[] queryEmbedding,
            int candidateLimit,
            double similarityThreshold,
            KnowledgeIndexMetadata indexMetadata);

    /**
     * 在指定项目内按有限关键词查询已经就绪的文本块。
     *
     * <p>关键词由服务端提取，不接受客户端直接提交 SQL、全文检索表达式或通配符。</p>
     *
     * @param projectId 项目唯一标识
     * @param serviceId 可选服务唯一标识
     * @param keywordTerms 已规范化、去重且限制数量的关键词
     * @param candidateLimit 数据库返回的候选数量
     * @param indexMetadata 当前允许参与检索的模型和索引版本
     * @return 按关键词覆盖率和长词权重倒序排列的候选结果
     */
    List<KnowledgeSearchCandidate> searchKeyword(
            UUID projectId,
            UUID serviceId,
            List<String> keywordTerms,
            int candidateLimit,
            KnowledgeIndexMetadata indexMetadata);
}
