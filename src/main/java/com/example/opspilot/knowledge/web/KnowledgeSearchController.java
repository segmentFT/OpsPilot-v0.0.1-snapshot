package com.example.opspilot.knowledge.web;

import com.example.opspilot.common.web.ApiResponse;
import com.example.opspilot.knowledge.service.KnowledgeSearchService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * 提供项目范围内的知识库语义检索接口。
 *
 * <p>检索属于项目只读操作，调用者必须拥有项目读取权限。控制器不直接访问数据库，
 * 由应用服务统一完成问题向量化、过滤和重排。</p>
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/knowledge")
public class KnowledgeSearchController {

    private final KnowledgeSearchService searchService;

    /**
     * 创建知识库检索控制器。
     *
     * @param searchService 知识库检索应用服务
     */
    public KnowledgeSearchController(KnowledgeSearchService searchService) {
        this.searchService = searchService;
    }

    /**
     * 检索项目知识库并返回可作为 Agent 上下文的文本片段。
     *
     * @param projectId 项目唯一标识
     * @param request 检索问题、可选服务和检索参数
     * @return 检索命中结果及其引用来源
     */
    @PostMapping("/search")
    @PreAuthorize("@projectAuthorization.canRead(authentication, #projectId)")
    public ApiResponse<KnowledgeSearchResponse> search(
            @PathVariable UUID projectId,
            @Valid @RequestBody KnowledgeSearchRequest request) {
        return ApiResponse.success(searchService.search(projectId, request));
    }
}
