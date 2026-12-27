package com.example.opspilot.knowledge.web;

import com.example.opspilot.auth.service.ProjectAuthorizationService;
import com.example.opspilot.common.web.ApiResponse;
import com.example.opspilot.knowledge.service.KnowledgeDocumentService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

/**
 * 提供知识文档上传、查询和失败重试接口。
 *
 * <p>读取接口允许项目访客访问，上传和重试要求知识库写权限。所有授权都基于数据库中的实时项目角色。</p>
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/knowledge/documents")
public class KnowledgeDocumentController {

    private final KnowledgeDocumentService documentService;
    private final ProjectAuthorizationService projectAuthorizationService;

    /**
     * 创建知识文档控制器。
     *
     * @param documentService 知识文档应用服务
     * @param projectAuthorizationService 项目实时授权服务
     */
    public KnowledgeDocumentController(
            KnowledgeDocumentService documentService,
            ProjectAuthorizationService projectAuthorizationService) {
        this.documentService = documentService;
        this.projectAuthorizationService = projectAuthorizationService;
    }

    /**
     * 上传 Markdown 或 PDF 文档并返回异步任务初始状态。
     *
     * @param projectId 项目唯一标识
     * @param serviceId 可选关联服务唯一标识
     * @param file 上传文件
     * @param authentication 当前认证信息
     * @return HTTP 202 和文档状态
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@projectAuthorization.canManageKnowledge(authentication, #projectId)")
    public ResponseEntity<ApiResponse<KnowledgeDocumentResponse>> upload(
            @PathVariable UUID projectId,
            @RequestParam(required = false) UUID serviceId,
            @RequestPart("file") MultipartFile file,
            Authentication authentication) {
        UUID currentUserId = projectAuthorizationService.currentUserId(authentication);
        KnowledgeDocumentResponse response = KnowledgeDocumentResponse.from(
                documentService.upload(projectId, serviceId, currentUserId, file));
        return ResponseEntity.accepted().body(ApiResponse.success(response));
    }

    /**
     * 查询项目最近上传的知识文档。
     *
     * @param projectId 项目唯一标识
     * @return 文档状态列表
     */
    @GetMapping
    @PreAuthorize("@projectAuthorization.canRead(authentication, #projectId)")
    public ApiResponse<List<KnowledgeDocumentResponse>> list(@PathVariable UUID projectId) {
        return ApiResponse.success(documentService.list(projectId).stream()
                .map(KnowledgeDocumentResponse::from)
                .toList());
    }

    /**
     * 查询项目内单个知识文档的最新处理状态。
     *
     * @param projectId 项目唯一标识
     * @param documentId 文档唯一标识
     * @return 文档状态
     */
    @GetMapping("/{documentId}")
    @PreAuthorize("@projectAuthorization.canRead(authentication, #projectId)")
    public ApiResponse<KnowledgeDocumentResponse> get(
            @PathVariable UUID projectId,
            @PathVariable UUID documentId) {
        return ApiResponse.success(KnowledgeDocumentResponse.from(documentService.get(projectId, documentId)));
    }

    /**
     * 将项目内失败的知识文档重新加入导入队列。
     *
     * @param projectId 项目唯一标识
     * @param documentId 文档唯一标识
     * @return HTTP 202 和重试后的文档状态
     */
    @PostMapping("/{documentId}/retry")
    @PreAuthorize("@projectAuthorization.canManageKnowledge(authentication, #projectId)")
    public ResponseEntity<ApiResponse<KnowledgeDocumentResponse>> retry(
            @PathVariable UUID projectId,
            @PathVariable UUID documentId) {
        KnowledgeDocumentResponse response = KnowledgeDocumentResponse.from(
                documentService.retry(projectId, documentId));
        return ResponseEntity.accepted().body(ApiResponse.success(response));
    }

    /**
     * 使用当前 Embedding 模型和索引规则重建项目内的知识文档索引。
     *
     * <p>接口沿用项目知识库管理权限。调用后文档异步回到 READY 前不会作为检索证据返回，
     * 因此升级向量空间时不会把旧版本和新版本内容混合。</p>
     *
     * @param projectId 项目唯一标识
     * @param documentId 项目内文档唯一标识
     * @return HTTP 202 和重新排队后的文档状态
     */
    @PostMapping("/{documentId}/reindex")
    @PreAuthorize("@projectAuthorization.canManageKnowledge(authentication, #projectId)")
    public ResponseEntity<ApiResponse<KnowledgeDocumentResponse>> reindex(
            @PathVariable UUID projectId,
            @PathVariable UUID documentId) {
        KnowledgeDocumentResponse response = KnowledgeDocumentResponse.from(
                documentService.reindex(projectId, documentId));
        return ResponseEntity.accepted().body(ApiResponse.success(response));
    }
}
