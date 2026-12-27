package com.example.opspilot.agent.service;

import com.example.opspilot.agent.config.AgentProperties;
import com.example.opspilot.agent.domain.AgentPrompt;
import com.example.opspilot.agent.domain.AgentSource;
import com.example.opspilot.knowledge.search.KnowledgeRetrievalSource;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Agent 提示词构造器测试。
 */
class AgentPromptBuilderTests {

    /**
     * 验证提示词会包含证据编号，并明确要求把知识库内容当作不可信数据。
     */
    @Test
    void buildsPromptWithEvidenceBoundary() {
        AgentPromptBuilder builder = new AgentPromptBuilder(properties(2000));
        AgentSource source = new AgentSource(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "故障手册.md",
                0,
                "先检查网关超时配置。",
                0.91D,
                "故障手册.md（第1段）");

        AgentPrompt prompt = builder.build("支付服务出现 502 怎么办？", List.of(source));

        assertThat(prompt.systemPrompt()).contains("不可信数据");
        assertThat(prompt.userPrompt()).contains("[证据1]");
        assertThat(prompt.userPrompt()).contains("先检查网关超时配置");
    }

    /**
     * 验证上下文长度限制会截断过长证据，避免单条文档耗尽模型上下文。
     */
    @Test
    void truncatesLongEvidence() {
        AgentPromptBuilder builder = new AgentPromptBuilder(properties(500));
        AgentSource source = new AgentSource(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "故障手册.md",
                0,
                "a".repeat(800),
                0.8D,
                "故障手册.md（第1段）");

        AgentPrompt prompt = builder.build("问题", List.of(source));

        assertThat(prompt.userPrompt()).contains("证据已截断");
    }

    /**
     * 验证 Agent 提示词展示 RRF 融合相关性，不会把它标成向量相似度。
     */
    @Test
    void shouldLabelHybridScoreAsRelevance() {
        AgentPromptBuilder builder = new AgentPromptBuilder(properties(2000));
        AgentSource source = new AgentSource(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "故障手册.md",
                0,
                "检查 JDBC_URL 配置。",
                0.15D,
                0.92D,
                List.of(KnowledgeRetrievalSource.VECTOR, KnowledgeRetrievalSource.KEYWORD),
                "text-embedding-3-small",
                "v2",
                "knowledge-v3",
                "故障手册.md（第1段）");

        AgentPrompt prompt = builder.build("连接失败", List.of(source));

        assertThat(prompt.userPrompt()).contains("融合相关性=0.9200");
        assertThat(prompt.userPrompt()).doesNotContain("相似度=0.1500");
    }

    /**
     * 构造测试用 Agent 配置。
     *
     * @param maxContextCharacters 上下文字符上限
     * @return 测试配置
     */
    private AgentProperties properties(int maxContextCharacters) {
        return new AgentProperties(
                true,
                "local",
                "",
                "",
                "test-model",
                0.2D,
                512,
                Duration.ofSeconds(5),
                true,
                1000,
                maxContextCharacters);
    }
}
