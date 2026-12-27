package com.example.opspilot.agent.service;

import com.example.opspilot.agent.config.AgentProperties;
import com.example.opspilot.agent.domain.AgentChatRequest;
import com.example.opspilot.agent.domain.AgentPrompt;
import com.example.opspilot.agent.domain.AgentToolSpec;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 默认 Agent 模型客户端测试。
 */
class DefaultAgentChatServiceTests {

    /**
     * 验证本地模式不需要外部网络即可生成带有安全提示的兜底回答。
     */
    @Test
    void localModeReturnsFallbackAnswerWithoutNetwork() {
        AgentProperties properties = new AgentProperties(
                true,
                "local",
                "",
                "",
                "test-model",
                0.2D,
                512,
                Duration.ofSeconds(5),
                true,
                1000,
                2000);
        DefaultAgentChatService service = new DefaultAgentChatService(properties);
        AgentPrompt prompt = new AgentPrompt(
                "服务出现异常",
                List.of(),
                "系统提示",
                "用户提示");

        AgentChatResult result = service.complete(prompt);

        assertThat(result.fallbackUsed()).isTrue();
        assertThat(result.model()).isEqualTo("local-fallback");
        assertThat(result.content()).contains("知识库没有返回足够证据");
    }

    /**
     * 验证远程 Chat Completions 请求会携带工具目录，并且可以解析没有文本内容的 tool_calls 响应。
     */
    @Test
    void parsesToolCallsAndBuildsToolDefinitions() throws Exception {
        AgentProperties properties = new AgentProperties(
                true,
                "openai-compatible",
                "http://localhost/v1",
                "test-key",
                "test-model",
                0.2D,
                512,
                Duration.ofSeconds(5),
                false,
                1000,
                2000);
        DefaultAgentChatService service = new DefaultAgentChatService(properties);
        AgentToolSpec tool = new AgentToolSpec(
                "log.search",
                "查询错误日志",
                JsonNodeFactory.instance.objectNode().put("type", "object"));
        AgentChatRequest request = AgentChatRequest.initial(
                new AgentPrompt("查询日志", List.of(), "system", "user"),
                List.of(tool));

        Method buildRequestBody = DefaultAgentChatService.class
                .getDeclaredMethod("buildRequestBody", AgentChatRequest.class, boolean.class);
        buildRequestBody.setAccessible(true);
        JsonNode requestBody = (JsonNode) buildRequestBody.invoke(service, request, false);
        assertThat(requestBody.toString())
                .contains("\"tools\"")
                .contains("log.search")
                .contains("\"tool_choice\":\"auto\"");

        JsonNode response = new ObjectMapper().readTree("""
                {
                  "model":"test-model",
                  "choices":[{
                    "message":{
                      "role":"assistant",
                      "content":null,
                      "tool_calls":[{
                        "id":"call-1",
                        "type":"function",
                        "function":{
                          "name":"log.search",
                          "arguments":"{\\"service\\":\\"payment\\",\\"keyword\\":\\"502\\"}"
                        }
                      }]
                    }
                  }],
                  "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}
                }
                """);
        Method parseResponse = DefaultAgentChatService.class
                .getDeclaredMethod("parseCompletionResponse", JsonNode.class);
        parseResponse.setAccessible(true);
        AgentChatResult result = (AgentChatResult) parseResponse.invoke(service, response);

        assertThat(result.toolCalls()).singleElement().satisfies(call -> {
            assertThat(call.id()).isEqualTo("call-1");
            assertThat(call.name()).isEqualTo("log.search");
            assertThat(call.arguments().path("service").asText()).isEqualTo("payment");
        });
    }
}
