package com.example.opspilot.knowledge.domain;

/**
 * 知识库允许导入的文档格式。
 *
 * <p>格式由文件名和文件内容共同识别，不直接信任客户端提交的 Content-Type。</p>
 */
public enum DocumentFormat {
    /** UTF-8 编码的 Markdown 文本文档。 */
    MARKDOWN("text/markdown"),
    /** 以 PDF 文件签名开头的可解析文档。 */
    PDF("application/pdf");

    private final String contentType;

    /**
     * 创建文档格式定义。
     *
     * @param contentType 入库时使用的规范媒体类型
     */
    DocumentFormat(String contentType) {
        this.contentType = contentType;
    }

    /**
     * 获取该格式对应的规范媒体类型。
     *
     * @return 规范 Content-Type
     */
    public String contentType() {
        return contentType;
    }
}
