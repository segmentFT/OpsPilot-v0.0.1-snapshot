package com.example.opspilot.knowledge.search;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 知识库精确关键词提取器单元测试。
 */
class KnowledgeKeywordExtractorTests {

    /**
     * 验证错误码、英文技术词和中文故障短语能够同时保留。
     */
    @Test
    void shouldExtractTechnicalAndChineseTermsWithinLimit() {
        KnowledgeKeywordExtractor extractor = new KnowledgeKeywordExtractor();

        List<String> terms = extractor.extract(
                "payment-service 出现 502 和 SQLTransientConnectionException，连接池耗尽如何处理？",
                12);

        assertThat(terms)
                .contains("payment-service", "502", "sqltransientconnectionexception", "连接池耗")
                .doesNotContain("如何", "处理")
                .hasSizeLessThanOrEqualTo(12);
    }

    /**
     * 验证空问题和零上限不会产生无意义词项。
     */
    @Test
    void shouldReturnEmptyTermsForInvalidInput() {
        KnowledgeKeywordExtractor extractor = new KnowledgeKeywordExtractor();

        assertThat(extractor.extract(" ", 10)).isEmpty();
        assertThat(extractor.extract("502", 0)).isEmpty();
    }
}
