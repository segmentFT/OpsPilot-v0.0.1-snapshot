package com.example.opspilot.evaluation.web;

import com.example.opspilot.common.web.ApiResponse;
import com.example.opspilot.evaluation.config.EvaluationProperties;
import com.example.opspilot.evaluation.domain.EvaluationCase;
import com.example.opspilot.evaluation.service.AgentEvaluationService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 提供管理员使用的 Agent 评测接口。
 *
 * <p>评测可能触发模型调用、知识库检索和只读工具访问，因此仅允许系统管理员运行。
 * 高风险题目仍由 Agent 原有审批机制保护，评测控制器不会直接执行任何外部写操作。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/projects/{projectId}/agent/evaluations")
@PreAuthorize("hasRole('ADMIN')")
public class EvaluationController {

    private final AgentEvaluationService evaluationService;
    private final EvaluationProperties properties;

    /**
     * 创建评测管理控制器。
     *
     * @param evaluationService Agent 评测应用服务
     * @param properties 评测默认配置
     */
    public EvaluationController(
            AgentEvaluationService evaluationService,
            EvaluationProperties properties) {
        this.evaluationService = evaluationService;
        this.properties = properties;
    }

    /**
     * 查询当前版本评测集的题目元数据。
     *
     * @return 评测题目列表
     */
    @GetMapping("/cases")
    public ApiResponse<List<EvaluationCase>> listCases() {
        return ApiResponse.success(evaluationService.listCases());
    }

    /**
     * 执行一次 Agent 评测并返回逐题结果和聚合指标。
     *
     * @param authentication 当前系统管理员身份，会传递到 Agent 工具权限边界
     * @param projectId 被评测项目唯一标识
     * @param request 分类、题目数量和失败处理选项；请求体可以为空
     * @return 评测运行报告
     */
    @PostMapping("/run")
    public ApiResponse<EvaluationRunResponse> run(
            Authentication authentication,
            @PathVariable UUID projectId,
            @Valid @RequestBody(required = false) EvaluationRunRequest request) {
        EvaluationRunRequest actualRequest = request == null
                ? new EvaluationRunRequest(null, null, false)
                : request;
        return ApiResponse.success(EvaluationRunResponse.from(
                evaluationService.run(
                        authentication,
                        projectId,
                        actualRequest.toOptions(properties.maxCases()))));
    }

    /**
     * 查询指定项目最近完成的评测历史。
     *
     * @param projectId 项目标识
     * @param limit 最大返回数量，默认 20，服务端最多返回 100 条
     * @return 按完成时间倒序排列的评测报告
     */
    @GetMapping("/runs")
    public ApiResponse<List<EvaluationRunSummaryResponse>> listRuns(
            @PathVariable UUID projectId,
            @RequestParam(required = false) Integer limit) {
        return ApiResponse.success(evaluationService.listRuns(projectId, limit).stream()
                .map(EvaluationRunSummaryResponse::from)
                .toList());
    }

    /**
     * 查询一次评测运行的完整指标、门禁结论和逐题结果。
     *
     * @param projectId 项目标识
     * @param runId 评测运行标识
     * @return 完整评测报告
     */
    @GetMapping("/runs/{runId}")
    public ApiResponse<EvaluationRunResponse> getRun(
            @PathVariable UUID projectId,
            @PathVariable UUID runId) {
        return ApiResponse.success(EvaluationRunResponse.from(
                evaluationService.getRun(projectId, runId)));
    }
}
