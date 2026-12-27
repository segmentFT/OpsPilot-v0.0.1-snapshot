package com.example.opspilot.knowledge.parser;

import com.example.opspilot.knowledge.domain.DocumentFormat;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 使用 Apache PDFBox 提取 PDF 可见文本的适配器。
 *
 * <p>当前实现面向包含文本层的 PDF。纯扫描图片需要在后续版本接入 OCR 后才能获得有效文本。</p>
 */
@Component
public class PdfTextExtractor implements DocumentTextExtractor {

    /**
     * 声明当前提取器处理 PDF 文档。
     *
     * @return PDF 格式
     */
    @Override
    public DocumentFormat supportedFormat() {
        return DocumentFormat.PDF;
    }

    /**
     * 加载 PDF 并按页面顺序提取文本。
     *
     * @param content PDF 文件字节
     * @return 页面文本拼接结果
     * @throws IOException PDF 损坏、加密或文本提取失败时抛出
     */
    @Override
    public String extract(byte[] content) throws IOException {
        try (PDDocument document = Loader.loadPDF(content)) {
            if (document.isEncrypted()) {
                throw new IOException("暂不支持加密 PDF 文档");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(document);
        }
    }
}
