package com.example.opspilot.knowledge.parser;

import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.knowledge.domain.DocumentFormat;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 文档格式识别和 PDF 文本提取单元测试。
 */
class DocumentExtractionTests {

    /**
     * 验证格式识别器接受 Markdown，并拒绝只伪造扩展名的 PDF。
     */
    @Test
    void shouldDetectContentInsteadOfTrustingFilenameOnly() {
        DocumentFormatDetector detector = new DocumentFormatDetector();

        assertThat(detector.detect("runbook.md", "# Runbook".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(DocumentFormat.MARKDOWN);
        assertThatThrownBy(() -> detector.detect(
                "fake.pdf",
                "not a pdf".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(BusinessException.class);
    }

    /**
     * 验证 PDFBox 能够从带文本层的 PDF 中提取页面文本。
     *
     * @throws Exception 测试 PDF 创建或解析失败时抛出
     */
    @Test
    void shouldExtractTextFromPdfContentLayer() throws Exception {
        byte[] pdf = createPdf("Payment service runbook");

        String extracted = new PdfTextExtractor().extract(pdf);

        assertThat(extracted).contains("Payment service runbook");
    }

    /**
     * 在内存中创建一页带文本层的测试 PDF。
     *
     * @param text 写入页面的文本
     * @return 完整 PDF 字节
     * @throws Exception PDFBox 写入失败时抛出
     */
    private byte[] createPdf(String text) throws Exception {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
                contentStream.beginText();
                contentStream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                contentStream.newLineAtOffset(50, 700);
                contentStream.showText(text);
                contentStream.endText();
            }
            document.save(output);
            return output.toByteArray();
        }
    }
}
