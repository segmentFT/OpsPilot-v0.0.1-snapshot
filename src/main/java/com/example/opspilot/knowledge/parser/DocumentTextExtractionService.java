package com.example.opspilot.knowledge.parser;

import com.example.opspilot.knowledge.domain.DocumentFormat;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 按文档格式路由到对应文本提取器的服务。
 */
@Service
public class DocumentTextExtractionService {

    private final Map<DocumentFormat, DocumentTextExtractor> extractors;

    /**
     * 建立格式到提取器的唯一映射。
     *
     * @param extractorList Spring 容器中发现的全部文本提取器
     * @throws IllegalStateException 同一格式注册多个提取器时抛出
     */
    public DocumentTextExtractionService(List<DocumentTextExtractor> extractorList) {
        EnumMap<DocumentFormat, DocumentTextExtractor> extractorMap = new EnumMap<>(DocumentFormat.class);
        for (DocumentTextExtractor extractor : extractorList) {
            DocumentTextExtractor previous = extractorMap.put(extractor.supportedFormat(), extractor);
            if (previous != null) {
                throw new IllegalStateException("同一文档格式不能注册多个文本提取器");
            }
        }
        this.extractors = Map.copyOf(extractorMap);
    }

    /**
     * 使用指定格式的提取器解析文件。
     *
     * @param format 已识别的文档格式
     * @param content 文件字节
     * @return 提取后的原始文本
     * @throws IOException 文档解析失败时抛出
     * @throws IllegalStateException 缺少对应格式提取器时抛出
     */
    public String extract(DocumentFormat format, byte[] content) throws IOException {
        DocumentTextExtractor extractor = extractors.get(format);
        if (extractor == null) {
            throw new IllegalStateException("没有为文档格式配置文本提取器：" + format);
        }
        return extractor.extract(content);
    }
}
