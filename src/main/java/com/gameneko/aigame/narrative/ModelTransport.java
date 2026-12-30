package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Model;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Protocol;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

/** 单次文字模型通信，只负责上游报文转换，不重试、不解释游戏动作。
 * @param client 已固定地址和鉴权的客户端
 * @param mapper JSON 映射器
 * @param providerId 诊断用服务标识
 * @param protocol 传输协议
 * @param model 本次使用的模型配置
 */
record ModelTransport(RestClient client, ObjectMapper mapper, String providerId, Protocol protocol, Model model) {
    /** 归一化的上游响应。
     * @param status HTTP 状态
     * @param content 正文，保留截断内容
     * @param refusal 拒答原因
     * @param stop 原始停止原因
     * @param input 输入用量，缺失为 null
     * @param output 输出用量，缺失为 null
     */
    record Reply(int status, String content, String refusal, String stop, Integer input, Integer output) {}

    /** 仅向所选端点提交一次请求。
     * @param system 实际系统消息
     * @param user 用户消息
     * @param budget 本次输出预算
     */
    Reply send(String system, String user, int budget) {
        ObjectNode body = mapper.createObjectNode().put("model", model.id()).put(model.tokenField().name(), budget);
        boolean messages = protocol == Protocol.ANTHROPIC;
        Map<String, String> input = Map.of("role", "user", "content", user);
        if (messages) {
            body.put("system", system).set("messages", mapper.valueToTree(List.of(input)));
        } else {
            body.set("messages", mapper.valueToTree(List.of(Map.of("role", "system", "content", system), input)));
            if (model.jsonObject()) body.set("response_format", NarrativeProviderConfiguration.jsonObjectResponseFormat(mapper));
        }
        ResponseEntity<JsonNode> response = client.post().uri(messages ? "/messages" : "/chat/completions")
                .body(body).retrieve().toEntity(JsonNode.class);
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new RestClientResponseException("unexpected_http_status", response.getStatusCode().value(),
                    "", null, null, null);
        }
        JsonNode root = response.getBody();
        int status = response.getStatusCode().value();
        if (root == null) return new Reply(status, null, null, null, null, null);
        JsonNode usage = root.path("usage");
        if (messages) return anthropic(root, status, usage);
        JsonNode choices = root.path("choices");
        JsonNode choice = choices.isArray() && choices.size() == 1 ? choices.iterator().next() : mapper.getNodeFactory().nullNode();
        JsonNode message = choice.path("message");
        String stop = message.isObject() ? choice.path("finish_reason").textValue() : null;
        if (message.path("tool_calls").size() > 0 || message.hasNonNull("function_call")) stop = "tool_calls";
        return new Reply(status, message.path("content").textValue(), message.path("refusal").textValue(), stop,
                count(usage, "prompt_tokens"), count(usage, "completion_tokens"));
    }

    /** 只拼接文本块，排除推理并拒绝意外工具请求。
     * @param root Messages 原始响应
     * @param status HTTP 状态
     * @param usage 上游用量对象
     */
    private Reply anthropic(JsonNode root, int status, JsonNode usage) {
        String stop = root.path("stop_reason").textValue();
        StringBuilder text = new StringBuilder();
        JsonNode blocks = root.path("content");
        boolean unsupported = !blocks.isArray();
        for (JsonNode block : blocks) {
            switch (block.path("type").asText()) {
                case "text" -> {
                    if (block.path("text").isTextual()) text.append(block.path("text").textValue());
                    else unsupported = true;
                }
                case "thinking", "redacted_thinking" -> { }
                default -> unsupported = true;
            }
        }
        return new Reply(status, text.toString(), "refusal".equals(stop) ? "refusal" : null,
                unsupported && "end_turn".equals(stop) ? "unsupported_block" : stop,
                count(usage, "input_tokens"), count(usage, "output_tokens"));
    }

    /** 区分未报用量与实际零用量。
     * @param usage 使用量对象
     * @param field 对应协议的计数字段
     */
    private static Integer count(JsonNode usage, String field) {
        return usage.path(field).isIntegralNumber() ? usage.path(field).intValue() : null;
    }
}
