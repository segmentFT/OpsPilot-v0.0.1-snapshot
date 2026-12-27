package com.example.opspilot.knowledge.parser;

import com.example.opspilot.knowledge.config.KnowledgeProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 将清洗后的长文本切分为带重叠窗口的稳定文本块。
 *
 * <p>分块器优先在段落、换行、中文句末标点和空格处分割；找不到合适边界时才按最大字符数截断。
 * 重叠窗口能够降低关键信息恰好落在块边界时的语义损失。</p>
 */
@Component
public class DocumentTextChunker {

    private final int maxCharacters;
    private final int overlapCharacters;

    /**
     * 使用知识库配置创建文本分块器。
     *
     * @param properties 知识库配置
     */
    public DocumentTextChunker(KnowledgeProperties properties) {
        this.maxCharacters = properties.chunkMaxCharacters();
        this.overlapCharacters = properties.chunkOverlapCharacters();
    }

    /**
     * 按自然边界和重叠窗口切分文本。
     *
     * @param text 已完成清洗的非空文本
     * @return 按原文顺序排列且不包含空字符串的文本块
     */
    public List<String> chunk(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int requestedEnd = Math.min(start + maxCharacters, text.length());
            int end = requestedEnd == text.length()
                    ? requestedEnd
                    : findNaturalBoundary(text, start, requestedEnd);
            String chunk = text.substring(start, end).strip();
            if (!chunk.isEmpty()) {
                chunks.add(chunk);
            }
            if (end >= text.length()) {
                break;
            }
            int nextStart = Math.max(end - overlapCharacters, start + 1);
            while (nextStart < end && Character.isWhitespace(text.charAt(nextStart))) {
                nextStart++;
            }
            start = nextStart;
        }
        return List.copyOf(chunks);
    }

    /**
     * 在候选窗口后半段寻找最接近窗口末尾的自然分隔位置。
     *
     * @param text 完整清洗文本
     * @param start 当前文本块起点
     * @param requestedEnd 最大允许终点
     * @return 大于起点且不超过最大终点的实际分割位置
     */
    private int findNaturalBoundary(String text, int start, int requestedEnd) {
        int minimumBoundary = start + maxCharacters / 2;
        for (int index = requestedEnd - 1; index >= minimumBoundary; index--) {
            char current = text.charAt(index);
            if (current == '\n' || current == '。' || current == '！' || current == '？'
                    || current == '.' || current == '!' || current == '?' || Character.isWhitespace(current)) {
                return index + 1;
            }
        }
        return requestedEnd;
    }
}
