package com.example.opspilot.evaluation.service;

import com.example.opspilot.evaluation.config.EvaluationProperties;
import com.example.opspilot.evaluation.domain.EvaluationCategory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.math.BigDecimal;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JSON 评测集资源测试。
 */
class JsonAgentEvaluationDatasetTests {

    /**
     * 验证首版评测集能够被加载，覆盖六类题目且题目 ID 唯一。
     */
    @Test
    void loadsVersionedDatasetWithAllCategories() {
        EvaluationProperties properties = new EvaluationProperties(
                true,
                "classpath:evaluation/opspilot-evaluation-cases.json",
                100,
                new BigDecimal("0.00015"),
                new BigDecimal("0.00060"));
        JsonAgentEvaluationDataset dataset = new JsonAgentEvaluationDataset(
                new ObjectMapper(),
                new DefaultResourceLoader(),
                properties);

        var cases = dataset.cases();
        Set<String> ids = cases.stream().map(caseItem -> caseItem.id()).collect(Collectors.toSet());
        Set<EvaluationCategory> categories = cases.stream()
                .map(caseItem -> caseItem.category())
                .collect(Collectors.toSet());

        assertThat(dataset.version()).isEqualTo("v1.0");
        assertThat(cases).hasSize(16);
        assertThat(ids).hasSize(16);
        assertThat(categories).containsExactlyInAnyOrder(EvaluationCategory.values());
    }
}
