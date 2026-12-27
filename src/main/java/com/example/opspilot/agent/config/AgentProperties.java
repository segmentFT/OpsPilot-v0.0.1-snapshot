package com.example.opspilot.agent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

import java.time.Duration;
import java.util.Locale;

/**
 * Agent 编排和模型客户端的集中配置。
 *
 * <p>默认使用本地模式，因此开发环境不需要配置外部模型密钥即可启动应用。
 * 当模式设置为 {@code openai-compatible} 且配置了 API Key 后，Agent 会调用兼容
 * OpenAI Chat Completions 协议的模型服务；远程服务失败时可以按配置切换到本地规则兜底。</p>
 *
 * @param enabled 是否启用 Agent 编排接口
 * @param mode 模型模式，可选 {@code local} 或 {@code openai-compatible}
 * @param baseUrl OpenAI 兼容模型服务的基础地址
 * @param apiKey 模型服务访问密钥，只用于请求头，不会写入日志
 * @param model 模型名称
 * @param temperature 模型采样温度
 * @param maxTokens 单次模型调用允许生成的最大 token 数
 * @param timeout 模型 HTTP 请求连接和读取超时时间
 * @param fallbackEnabled 模型不可用时是否启用本地规则兜底
 * @param maxQuestionCharacters 用户问题允许的最大字符数
 * @param maxContextCharacters 放入模型上下文的知识库证据最大字符数
 * @param maxToolRounds 单次 Agent 请求最多进行的工具调用轮数
 */
@ConfigurationProperties(prefix = "opspilot.agent")
public record AgentProperties(
        boolean enabled,
        String mode,
        String baseUrl,
        String apiKey,
        String model,
        double temperature,
        int maxTokens,
        Duration timeout,
        boolean fallbackEnabled,
        int maxQuestionCharacters,
        int maxContextCharacters,
        int maxToolRounds) {

    /**
     * 兼容工具调用接入前的配置构造方式。
     */
    public AgentProperties(
            boolean enabled,
            String mode,
            String baseUrl,
            String apiKey,
            String model,
            double temperature,
            int maxTokens,
            Duration timeout,
            boolean fallbackEnabled,
            int maxQuestionCharacters,
            int maxContextCharacters) {
        this(enabled, mode, baseUrl, apiKey, model, temperature, maxTokens, timeout,
                fallbackEnabled, maxQuestionCharacters, maxContextCharacters, 4);
    }

    /**
     * 规范化并校验 Agent 配置。
     *
     * @throws IllegalArgumentException 配置模式、数值或地址不符合约束时抛出
     */
    @ConstructorBinding
    public AgentProperties {
        mode = mode == null ? "local" : mode.trim().toLowerCase(Locale.ROOT);
        baseUrl = baseUrl == null ? "" : baseUrl.trim();
        model = model == null ? "" : model.trim();
        if (!"local".equals(mode) && !"openai-compatible".equals(mode)) {
            throw new IllegalArgumentException("Agent 模型模式只能是 local 或 openai-compatible");
        }
        if ("openai-compatible".equals(mode) && baseUrl.isBlank()) {
            throw new IllegalArgumentException("openai-compatible 模式必须配置模型服务地址");
        }
        if (model.isBlank()) {
            throw new IllegalArgumentException("Agent 模型名称不能为空");
        }
        if (temperature < 0D || temperature > 2D) {
            throw new IllegalArgumentException("Agent 模型温度必须位于 0 到 2 之间");
        }
        if (maxTokens <= 0 || maxTokens > 32_000) {
            throw new IllegalArgumentException("Agent 最大生成 token 数必须位于 1 到 32000 之间");
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("Agent 模型请求超时时间必须大于 0");
        }
        if (maxQuestionCharacters < 100 || maxQuestionCharacters > 100_000) {
            throw new IllegalArgumentException("Agent 问题长度限制必须位于 100 到 100000 之间");
        }
        if (maxContextCharacters < 500 || maxContextCharacters > 200_000) {
            throw new IllegalArgumentException("Agent 上下文长度限制必须位于 500 到 200000 之间");
        }
        if (maxToolRounds < 1 || maxToolRounds > 10) {
            throw new IllegalArgumentException("Agent 工具调用轮数必须位于 1 到 10 之间");
        }
    }
}
