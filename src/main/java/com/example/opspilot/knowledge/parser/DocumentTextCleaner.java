package com.example.opspilot.knowledge.parser;

import org.springframework.stereotype.Component;

/**
 * 对文档提取结果执行可重复的文本清洗。
 *
 * <p>清洗会统一换行、移除不可见控制字符、压缩行内空白和连续空行，同时保留段落边界供分块器使用。</p>
 */
@Component
public class DocumentTextCleaner {

    /**
     * 清洗文档文本并保留稳定段落结构。
     *
     * @param rawText 文档提取器返回的原始文本
     * @return 去除噪声后的文本；输入为空时返回空字符串
     */
    public String clean(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return "";
        }
        String normalized = rawText
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace('\u00A0', ' ')
                .replace("\u200B", "")
                .replace("\uFEFF", "");
        StringBuilder cleaned = new StringBuilder(normalized.length());
        int consecutiveBlankLines = 0;
        for (String line : normalized.split("\n", -1)) {
            String cleanLine = line
                    .replaceAll("[\\t\\x0B\\f]+", " ")
                    .replaceAll(" {2,}", " ")
                    .strip();
            if (cleanLine.isEmpty()) {
                consecutiveBlankLines++;
                if (consecutiveBlankLines <= 1 && !cleaned.isEmpty()) {
                    cleaned.append('\n');
                }
            } else {
                consecutiveBlankLines = 0;
                cleaned.append(cleanLine).append('\n');
            }
        }
        return cleaned.toString().strip();
    }
}
