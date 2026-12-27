package com.example.opspilot.knowledge.parser;

import com.example.opspilot.knowledge.domain.DocumentFormat;

import java.io.IOException;

/**
 * 将一种受支持文档格式转换为纯文本的适配器。
 */
public interface DocumentTextExtractor {

    /**
     * 返回当前提取器负责处理的文档格式。
     *
     * @return 唯一支持格式
     */
    DocumentFormat supportedFormat();

    /**
     * 从完整文件字节中提取可供清洗和切分的文本。
     *
     * @param content 文件内容
     * @return 提取后的原始文本
     * @throws IOException 文件编码无效、文档损坏或解析器读取失败时抛出
     */
    String extract(byte[] content) throws IOException;
}
