package com.example.opspilot.knowledge.parser;

import com.example.opspilot.common.error.BusinessException;
import com.example.opspilot.common.error.ErrorCode;
import com.example.opspilot.knowledge.domain.DocumentFormat;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * 根据文件名和内容签名识别知识文档格式。
 *
 * <p>客户端提交的媒体类型可以被伪造，因此 PDF 必须同时具有 PDF 扩展名和文件签名，
 * Markdown 必须具有允许的扩展名且不能包含常见二进制零字节。</p>
 */
@Component
public class DocumentFormatDetector {

    private static final byte[] PDF_SIGNATURE = new byte[]{'%', 'P', 'D', 'F', '-'};

    /**
     * 识别上传文件的受支持格式。
     *
     * @param originalFilename 客户端提交的文件名
     * @param content 完整文件内容
     * @return 服务端确认的文档格式
     * @throws BusinessException 文件扩展名、签名或二进制特征不符合允许范围时抛出
     */
    public DocumentFormat detect(String originalFilename, byte[] content) {
        String filename = originalFilename == null
                ? ""
                : originalFilename.toLowerCase(Locale.ROOT);
        if (filename.endsWith(".pdf") && startsWith(content, PDF_SIGNATURE)) {
            return DocumentFormat.PDF;
        }
        if ((filename.endsWith(".md") || filename.endsWith(".markdown")) && !containsZeroByte(content)) {
            return DocumentFormat.MARKDOWN;
        }
        throw new BusinessException(ErrorCode.KNOWLEDGE_FORMAT_UNSUPPORTED);
    }

    /**
     * 判断字节数组是否以指定文件签名开头。
     *
     * @param content 文件字节数组
     * @param signature 目标文件签名
     * @return 文件头完整匹配时返回 {@code true}
     */
    private boolean startsWith(byte[] content, byte[] signature) {
        if (content.length < signature.length) {
            return false;
        }
        for (int index = 0; index < signature.length; index++) {
            if (content[index] != signature[index]) {
                return false;
            }
        }
        return true;
    }

    /**
     * 检查文本候选内容中是否包含二进制零字节。
     *
     * @param content 文件字节数组
     * @return 发现零字节时返回 {@code true}
     */
    private boolean containsZeroByte(byte[] content) {
        for (byte value : content) {
            if (value == 0) {
                return true;
            }
        }
        return false;
    }
}
