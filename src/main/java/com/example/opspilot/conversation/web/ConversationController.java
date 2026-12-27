package com.example.opspilot.conversation.web;

import com.example.opspilot.common.web.ApiResponse;
import com.example.opspilot.conversation.service.ConversationService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 项目范围内的会话历史查询接口。
 *
 * <p>服务层会再次校验项目读取权限和会话所有权，控制器不直接相信路径中的 UUID。</p>
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/conversations")
public class ConversationController {

    private final ConversationService conversationService;

    /**
     * 创建会话查询控制器。
     *
     * @param conversationService 会话应用服务
     */
    public ConversationController(ConversationService conversationService) {
        this.conversationService = conversationService;
    }

    /**
     * 查询当前用户在项目中的最近会话。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param limit 最大返回数量
     * @return 会话元数据列表
     */
    @GetMapping
    public ApiResponse<List<ConversationResponse>> list(
            Authentication authentication,
            @PathVariable UUID projectId,
            @RequestParam(required = false) Integer limit) {
        return ApiResponse.success(conversationService.list(authentication, projectId, limit).stream()
                .map(ConversationResponse::from)
                .toList());
    }

    /**
     * 查询一个会话的消息历史。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param conversationId 会话标识
     * @param limit 最大消息数量
     * @return 按时间正序排列的消息列表
     */
    @GetMapping("/{conversationId}/messages")
    public ApiResponse<List<ConversationMessageResponse>> messages(
            Authentication authentication,
            @PathVariable UUID projectId,
            @PathVariable UUID conversationId,
            @RequestParam(required = false) Integer limit) {
        return ApiResponse.success(conversationService.messages(
                        authentication, projectId, conversationId, limit).stream()
                .map(ConversationMessageResponse::from)
                .toList());
    }

    /**
     * 修改会话标题或归档状态。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param conversationId 会话标识
     * @param request 修改内容
     * @return 更新后的会话元数据
     */
    @PatchMapping("/{conversationId}")
    public ApiResponse<ConversationResponse> update(
            Authentication authentication,
            @PathVariable UUID projectId,
            @PathVariable UUID conversationId,
            @RequestBody ConversationUpdateRequest request) {
        return ApiResponse.success(ConversationResponse.from(conversationService.update(
                authentication,
                projectId,
                conversationId,
                request.title(),
                request.archived())));
    }

    /**
     * 软删除当前用户拥有的会话。
     *
     * @param authentication 当前认证信息
     * @param projectId 项目标识
     * @param conversationId 会话标识
     * @return 空数据响应
     */
    @DeleteMapping("/{conversationId}")
    public ApiResponse<Void> delete(
            Authentication authentication,
            @PathVariable UUID projectId,
            @PathVariable UUID conversationId) {
        conversationService.delete(authentication, projectId, conversationId);
        return ApiResponse.success(null);
    }
}
