package com.example.opspilot.knowledge.parser;

import com.example.opspilot.knowledge.domain.DocumentFormat;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * UTF-8 Markdown 文本提取器。
 *
 * <p>Markdown 标题、列表和代码围栏会被保留，它们能够为后续向量检索提供结构语义；
 * 无效 UTF-8 字节会直接导致导入失败，避免用替换字符污染知识库。</p>
 */
@Component
public class MarkdownTextExtractor implements DocumentTextExtractor {

    /**
     * 声明当前提取器处理 Markdown 文档。
     *
     * @return Markdown 格式
     */
    @Override
    public DocumentFormat supportedFormat() {
        return DocumentFormat.MARKDOWN;
    }

    /**
     * 使用严格 UTF-8 解码器读取 Markdown 内容并移除可选字节顺序标记。
     *
     * @param content Markdown 文件字节
     * @return 解码后的 Markdown 文本
     * @throws IOException 文件不是合法 UTF-8 文本时抛出
     */
    @Override
    public String extract(byte[] content) throws IOException {
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content))
                    .toString();
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException exception) {
            throw new IOException("Markdown 文件不是合法的 UTF-8 编码", exception);
        }
    }
}
