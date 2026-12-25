package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService;
import com.gameneko.aigame.application.port.ModelJsonProvider;
import com.gameneko.aigame.application.port.NarrativeProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.util.Locale;

/** 装配游玩叙事和世界构建共用的模型连接。 */
@Configuration(proxyBeanMethods = false)
public class NarrativeProviderConfiguration {
    /** 装配按运行时设置读取外部模型连接的提供器。
     * @param restClientBuilder 模型 HTTP 客户端构造器
     * @param objectMapper 模型 JSON 序列化与解析器
     * @param settings 模型运行时设置服务
     */
    @Bean
    RuntimeNarrativeProvider runtimeProvider(RestClient.Builder restClientBuilder, ObjectMapper objectMapper,
                                           NarrativeRuntimeSettingsService settings) {
        return new RuntimeNarrativeProvider(restClientBuilder, objectMapper, settings);
    }

    /** 导出游玩与角色初始化使用的叙事端口。
     * @param provider 共享的运行时模型提供器
     */
    @Bean
    NarrativeProvider runtimeNarrativePort(RuntimeNarrativeProvider provider) {
        return provider::respond;
    }

    /** 导出世界构建使用的独立 JSON 协议端口。
     * @param provider 共享的运行时模型提供器
     */
    @Bean
    ModelJsonProvider runtimeModelJsonPort(RuntimeNarrativeProvider provider) {
        return new ModelJsonProvider() {
            /** 请求 JSON 对象并沿用提供器的常规重试。
             * @param operation 模型业务阶段
             * @param instruction 输出协议
             * @param input 已编码消息
             */
            @Override
            public JsonNode completeJson(String operation, String instruction, String input) {
                return provider.completeJson(operation, instruction, input);
            }

            /** 只请求一次 JSON 对象。
             * @param operation 模型业务阶段
             * @param instruction 输出协议
             * @param input 已编码消息
             */
            @Override
            public JsonNode completeJsonOnce(String operation, String instruction, String input) {
                return provider.completeJsonOnce(operation, instruction, input);
            }
        };
    }

    static final String JSON_OBJECT_FORMAT = "json_object";

    /** 在 JSON 模式的系统消息中补齐兼容服务商要求的关键词。
     * @param instruction 原始系统提示词
     */
    static String jsonModeSystemMessage(String instruction) {
        return mentionsJson(instruction) ? instruction : instruction + "\n\n只返回一个 JSON 对象。";
    }

    /** 检查消息文本是否包含服务商识别的 JSON 关键词。
     * @param message 系统消息或用户消息，可为空
     */
    static boolean mentionsJson(String message) {
        return message != null && message.toLowerCase(Locale.ROOT).contains("json");
    }

    /** 期望模型输出的叙事 JSON 结构描述，供 json_object 模式下模型对齐字段。 */
    private static final String NARRATIVE_SCHEMA = """
            Respond with a single JSON object containing the following fields:
            1. "narration": %s
            2. "action": %s
            3. "options": an array of short strings, each a suggested next action for the player (each at most %d characters, including punctuation).
            4. "updates": %s%s
            Output length guidance and structural limits:
            - narration: for story scenes normally 300 to 600 Chinese characters, opening scenes may use up to 1000. Important dialogue or scene transitions may extend to 1000.
            - options: 1 to %d items with text. %s
            Start the reply immediately with `{"narration":` and end with `}`. Output only the JSON object, with no Markdown or leading whitespace.
            """;

    static final String SCHEMA_DESCRIPTION = NARRATIVE_SCHEMA.formatted(
            "complete text when action is null, JSON null for an engine action.",
            "null, or an object {\"type\": string, \"target\": string|null, \"arguments\": "
                    + "[{\"name\": string, \"value\": {\"type\": \"text\"|\"integer\"|\"decimal\"|\"flag\"|\"object\"|\"list\", \"value\": ...}}]} "
                    + "representing one engine call. Use the argument names and types defined by the selected action. "
                    + "Use null for pure narration.",
            NarrativeResponse.MAX_OPTION_LENGTH,
            "an object with at most " + NarrativeResponse.MAX_UPDATES + " fields, with typed values "
                    + "{\"type\": \"text\"|\"integer\"|\"decimal\"|\"flag\", \"value\": ...}. "
                    + "Declare confirmed values directly; use {} when there are no updates.",
            "\n5. \"disposition\": use \"needs_input\" for a question about facts, rules, prices or conditions, "
                    + "or when asking the player to clarify or decide. Otherwise use \"propose\".",
            NarrativeResponse.MAX_OPTIONS,
            "For an engine action use [] and omit scene. 咨询答复或澄清必须在顶层写出 "
                    + "\"disposition\":\"needs_input\"，action=null、updates={}、无 scene。漏写会推进回合。");

    static final String CONFIRMED_SCHEMA_DESCRIPTION = NARRATIVE_SCHEMA.formatted(
            "complete text describing the confirmed result.", "must be null.",
            NarrativeResponse.MAX_OPTION_LENGTH, "must be {}.", "", NarrativeResponse.MAX_OPTIONS, "Omit disposition.");

    /**
     * 构造要求模型返回 JSON 对象的响应格式，兼容 OpenAI 与 DeepSeek 等仅支持 json_object 模式的服务。
     * @param objectMapper 用于解析内置响应格式的映射器
     */
    static ObjectNode jsonObjectResponseFormat(ObjectMapper objectMapper) {
        return objectMapper.createObjectNode().put("type", JSON_OBJECT_FORMAT);
    }
}
