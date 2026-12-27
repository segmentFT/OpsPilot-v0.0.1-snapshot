package com.example.opspilot.knowledge.search;

import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从用户问题中提取适合精确检索的有限关键词。
 *
 * <p>故障问题经常包含 {@code 502}、异常类名、配置键和服务名，这些信息对定位非常重要，
 * 但语义向量不一定能稳定保留。提取器保留英文技术词和数字错误码，并为连续中文生成
 * 二到四字短语。结果保持原始出现顺序、去重且有数量上限，避免查询过长或常见单字造成
 * 大范围扫描。</p>
 */
@Component
public class KnowledgeKeywordExtractor {

    private static final Pattern TECHNICAL_TOKEN = Pattern.compile(
            "[A-Za-z][A-Za-z0-9_.:/-]{1,63}|\\d{3,10}");
    private static final Pattern CHINESE_SEQUENCE = Pattern.compile("[\\p{IsHan}]{2,32}");
    private static final Set<String> STOP_TERMS = Set.of(
            "如何", "怎么", "什么", "哪些", "是否", "可以", "请问", "一下", "处理", "进行", "相关");

    /**
     * 提取有限且稳定的关键词列表。
     *
     * @param query 用户检索问题
     * @param maxTerms 最大关键词数量
     * @return 按原始出现顺序排列的不可变关键词列表
     */
    public List<String> extract(String query, int maxTerms) {
        if (query == null || query.isBlank() || maxTerms <= 0) {
            return List.of();
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        collectTechnicalTerms(normalized, terms, maxTerms);
        collectChineseTerms(normalized, terms, maxTerms);
        return terms.stream().limit(maxTerms).toList();
    }

    /**
     * 收集错误码、类名、服务名和配置键等边界清晰的技术词。
     */
    private void collectTechnicalTerms(String query, LinkedHashSet<String> terms, int maxTerms) {
        Matcher matcher = TECHNICAL_TOKEN.matcher(query);
        while (matcher.find() && terms.size() < maxTerms) {
            terms.add(matcher.group());
        }
    }

    /**
     * 为中文连续文本生成较长短语优先的 n-gram，兼顾“连接池”等固定词和较长故障短语。
     */
    private void collectChineseTerms(String query, LinkedHashSet<String> terms, int maxTerms) {
        Matcher matcher = CHINESE_SEQUENCE.matcher(query);
        while (matcher.find() && terms.size() < maxTerms) {
            String sequence = matcher.group();
            for (int length = Math.min(4, sequence.length()); length >= 2 && terms.size() < maxTerms; length--) {
                for (int start = 0; start + length <= sequence.length() && terms.size() < maxTerms; start++) {
                    String term = sequence.substring(start, start + length);
                    if (!STOP_TERMS.contains(term)) {
                        terms.add(term);
                    }
                }
            }
        }
    }
}
