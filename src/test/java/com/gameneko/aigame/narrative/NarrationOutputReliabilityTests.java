package com.gameneko.aigame.narrative;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.application.port.NarrativeProvider;
import com.gameneko.aigame.engine.InitializationValue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.util.List;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 验证叙事模型的结构化输出约束、服务端校验与解析健壮性。 */
class NarrationOutputReliabilityTests {
    /** 验证统一预算模式遇到上游瞬时错误时也只发一次请求。 */
    @Test
    void singleAttemptDoesNotRetryTransportFailure() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://model.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://model.test/chat/completions"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        OpenAiCompatibleNarrativeProvider provider = new OpenAiCompatibleNarrativeProvider(builder.build(),
                new ObjectMapper(), "test-model");
        NarrativePrompt single = new NarrativePrompt("生成叙事", "观察四周", request().snapshot(), "zh-CN", List.of(), false, true);

        NarrativeProviderException failure = assertThrows(NarrativeProviderException.class, () -> provider.respond(single));
        assertTrue(failure.retryable());
        assertEquals(503, failure.upstreamStatus());
        server.verify();
    }

    /** 验证草案协议调用一次并保留空白输出的失败原因。 */
    @Test
    void singleJsonAttemptReportsBlankResponse() {
        ObjectMapper mapper = new ObjectMapper();
        RestClient.Builder builder = RestClient.builder().baseUrl("https://model.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://model.test/chat/completions")).andRespond(modelReply(mapper, "  \n"));
        OpenAiCompatibleNarrativeProvider provider = new OpenAiCompatibleNarrativeProvider(builder.build(), mapper, "test-model");

        NarrativeProviderException failure = assertThrows(NarrativeProviderException.class,
                () -> provider.completeJsonOnce("world_draft_generation", "返回草案 JSON", "{}"));
        assertEquals("empty_output", failure.reasonCode());
        assertTrue(failure.canRegenerate());
        server.verify();
    }

    /** 验证模板提案保留专用输出格式，允许空叙事和空选项。 */
    @Test
    void singleTemplateAttemptUsesTemplateProtocol() {
        ObjectMapper mapper = new ObjectMapper();
        RestClient.Builder builder = RestClient.builder().baseUrl("https://model.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://model.test/chat/completions")).andRespond(modelReply(mapper, """
                {"narration":"","action":null,"options":[],"updates":{"template":{"type":"text","value":"{}"}}}
                """));
        OpenAiCompatibleNarrativeProvider provider = new OpenAiCompatibleNarrativeProvider(builder.build(), mapper, "test-model");
        NarrativePrompt prompt = new NarrativePrompt("返回模板提案", "", request().snapshot(), "zh-CN", List.of(), false, true);

        assertEquals(new InitializationValue.Text("{}"), provider.respond(prompt).updates().get("template"));
        server.verify();
    }

    /** 验证响应格式为 json_object 模式，并附带字段结构描述。 */
    @Test
    void providerUsesJsonObjectResponseFormat() {
        var format = NarrativeProviderConfiguration.jsonObjectResponseFormat(new ObjectMapper());

        assertEquals("json_object", format.path("type").asText());
        assertFalse(NarrativeProviderConfiguration.SCHEMA_DESCRIPTION.isBlank());
        assertTrue(NarrativeProviderConfiguration.SCHEMA_DESCRIPTION.contains("narration"));
    }

    /** 验证提案可理解选项指代，结算后仅保留历史正文与已确认结果。 */
    @Test
    void onlyProposalReceivesPriorOptions() {
        ObjectMapper mapper = new ObjectMapper();
        RestClient.Builder builder = RestClient.builder().baseUrl("https://model.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String reply = """
                {"narration":"已登记。","action":null,"options":["查看名单"],"updates":{}}
                """;
        server.expect(requestTo("https://model.test/chat/completions"))
                .andExpect(jsonPath("$.messages[1].content").value(containsString("上轮建议")))
                .andRespond(modelReply(mapper, reply));
        server.expect(requestTo("https://model.test/chat/completions"))
                .andExpect(jsonPath("$.messages[1].content").value(allOf(
                        containsString("历史正文"), containsString("已确认结果"), not(containsString("上轮建议")))))
                .andRespond(modelReply(mapper, reply));
        OpenAiCompatibleNarrativeProvider provider = new OpenAiCompatibleNarrativeProvider(builder.build(), mapper, "test-model");
        List<NarrativeRequest.ConversationMessage> history = List.of(
                new NarrativeRequest.ConversationMessage("player", "询问", false, List.of(), List.of("已确认结果")),
                new NarrativeRequest.ConversationMessage("gm", "历史正文", false, List.of("上轮建议"), List.of()));
        for (boolean confirmed : List.of(false, true)) {
            provider.respond(new NarrativePrompt("主持", "第一项", request().snapshot(), "zh-CN",
                    history, false, true, confirmed));
        }
        server.verify();
    }

    /** 验证结算描写发送的完整系统消息只允许空动作和空更新。 */
    @Test
    void confirmedDescriptionSendsReadOnlySchema() {
        ObjectMapper mapper = new ObjectMapper();
        RestClient.Builder builder = RestClient.builder().baseUrl("https://model.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://model.test/chat/completions"))
                .andExpect(jsonPath("$.messages[0].content").value(allOf(
                        containsString("\"action\": must be null."),
                        containsString("\"updates\": must be {}."),
                        not(containsString("or an object")),
                        not(containsString("Declare confirmed values directly")))))
                .andRespond(modelReply(mapper, """
                        {"narration":"玛拉把登记簿推给你。","action":null,"options":["看看登记簿"],"updates":{}}
                        """));
        OpenAiCompatibleNarrativeProvider provider = new OpenAiCompatibleNarrativeProvider(builder.build(), mapper, "test-model");
        DefaultNarrationService service = new DefaultNarrationService(provider);

        assertEquals("玛拉把登记簿推给你。", service.describeConfirmedTurnOnce(request(), null).narration());
        server.verify();
    }

    /** 验证开场读取合法的可选场景，最终描写忽略无效场景字段。 */
    @Test
    void optionalSceneDoesNotInvalidateNarration() {
        ObjectMapper mapper = new ObjectMapper();
        RestClient.Builder builder = RestClient.builder().baseUrl("https://model.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://model.test/chat/completions")).andRespond(modelReply(mapper, """
                {"narration":"你走进镇子。","action":null,"options":["走向街口"],
                 "updates":{"scene":{"type":"cave","description":"岩洞"}},
                 "scene":{"type":"town","description":"石路","changed":false,"skyVisible":true}}
                """));
        server.expect(requestTo("https://model.test/chat/completions")).andRespond(modelReply(mapper, """
                {"narration":"商贩抬起头。","action":null,"options":["询问近况"],
                 "updates":{"scene":{"type":"Town","description":"市集","changed":"yes"}}}
                """));
        DefaultNarrationService service = new DefaultNarrationService(
                new OpenAiCompatibleNarrativeProvider(builder.build(), mapper, "test-model"));
        NarrativeResponse opening = service.proposeOpeningOnce(request(), List.of(), null);
        assertEquals(new SceneDescription("town", null, "石路", false, true, false), opening.scene());
        assertTrue(opening.updates().isEmpty());
        NarrativeResponse response = service.describeConfirmedTurnOnce(request(), null);
        assertEquals("商贩抬起头。", response.narration());
        assertEquals(null, response.scene());
        assertTrue(response.updates().isEmpty());
        server.verify();
    }

    /** 验证描述长度边界，未知分类不影响已结算回合的描写。
     * @param length 模型返回的环境描述长度
     */
    @ParameterizedTest
    @ValueSource(ints = {320, 321})
    void handlesSceneDescriptionBoundary(int length) {
        ObjectMapper mapper = new ObjectMapper();
        RestClient.Builder builder = RestClient.builder().baseUrl("https://model.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String label = "巷".repeat(length);
        server.expect(requestTo("https://model.test/chat/completions"))
                .andExpect(jsonPath("$.messages[0].content").value(allOf(
                        containsString("unknown未分类"), containsString("最多 320 字符"))))
                .andRespond(modelReply(mapper, """
                        {"narration":"你走下台阶。","action":null,"options":["继续前行"],"updates":{},
                         "scene":{"type":"invented","description":"%s"}}
                        """.formatted(label)));
        DefaultNarrationService service = new DefaultNarrationService(
                new OpenAiCompatibleNarrativeProvider(builder.build(), mapper, "test-model"));

        NarrativeResponse response = service.describeConfirmedTurnOnce(request(), null);
        assertEquals("你走下台阶。", response.narration());
        assertEquals(length == 320 ? new SceneDescription("unknown", null, label, false, false, false) : null,
                response.scene());
        server.verify();
    }

    /** 仅布尔真值可预选透明天空，其他值不影响场景和正文。 */
    @Test
    void skyVisibilityRequiresExplicitBoolean() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        for (String value : List.of("false", "null", "1", "\"true\"")) {
            SceneDescription scene = SceneDescription.parse(mapper.readTree("""
                    {"type":"cave","description":"岩壁","skyVisible":%s}
                    """.formatted(value)));
            assertEquals(new SceneDescription("cave", null, "岩壁", false, false, false), scene);
        }
    }

    /** 封闭空间不请求透明天空，看不到天空的露天场景仍可随昼夜变化。 */
    @Test
    void enclosedSceneUsesLocalLighting() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        assertEquals(new SceneDescription("mine", null, "灯下的岩壁", false, false, true),
                SceneDescription.parse(mapper.readTree("""
                        {"type":"mine","description":"灯下的岩壁","skyVisible":true,"enclosed":true}
                        """)));
        for (String value : List.of("false", "null", "1", "\"true\"")) {
            assertEquals(new SceneDescription("forest", null, "树荫", false, false, false),
                    SceneDescription.parse(mapper.readTree("""
                            {"type":"forest","description":"树荫","skyVisible":false,"enclosed":%s}
                            """.formatted(value))));
        }
    }

    /** 验证服务端对越界模型响应抛出异常，而不是静默降级。 */
    @Test
    void invalidProviderResponseIsRejected() {
        NarrativeProvider provider = prompt -> new NarrativeResponse("x".repeat(6001));
        var service = new DefaultNarrationService(provider);

        assertThrows(NarrativeProviderException.class, () -> service.proposeOnce(request(), List.of(), null));
    }

    /** 验证服务端保留合法纯叙事响应。 */
    @Test
    void validResponseIsPreserved() {
        NarrativeProvider provider = prompt -> new NarrativeResponse("夜色降临。", null, List.of("继续前进"));
        var response = new DefaultNarrationService(provider).proposeOnce(request(), List.of(), null);

        assertEquals("夜色降临。", response.narration());
        assertEquals(null, response.action());
        assertEquals(List.of("继续前进"), response.options());
    }

    /** 验证类型化初始化值能够按结构化输出协议反序列化。 */
    @Test
    void initializationValuesDeserializeFromTaggedJson() throws Exception {
        var value = new ObjectMapper().readValue("{\"type\":\"integer\",\"value\":12}", InitializationValue.class);

        assertEquals(new InitializationValue.IntegerNumber(12), value);
    }

    /** 验证解析器容忍未知字段与代码围栏，但拒绝重复 JSON 键。 */
    @Test
    void strictJsonReaderToleratesUnknownFieldsAndFencesButRejectsDuplicates() {
        var provider = new OpenAiCompatibleNarrativeProvider(org.springframework.web.client.RestClient.create(),
                new ObjectMapper(), "test-model");
        String valid = """
                {"narration":"可以","action":null,"options":["继续前进"],"updates":{}}
                """;

        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> provider.readStrict(
                valid.replace("\"narration\":\"可以\"", "\"narration\":\"可以\",\"surprise\":true")));
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> provider.readStrict("```json\n" + valid + "\n```"));
        assertThrows(Exception.class, () -> provider.readStrict(
                valid.replace("\"narration\":\"可以\"", "\"narration\":\"可以\",\"narration\":\"重复\"")));
    }

    /** 验证更新对象支持全部四种类型，并拒绝未声明的类型标签。 */
    @Test
    void updatesDeserializeWithFourFiniteValueTypes() throws Exception {
        var provider = new OpenAiCompatibleNarrativeProvider(org.springframework.web.client.RestClient.create(),
                new ObjectMapper(), "test-model");
        String json = """
                {"narration":"已确认","action":null,"options":[],"updates":{
                  "name":{"type":"text","value":"凯尔"},
                  "age":{"type":"integer","value":16},
                  "ratio":{"type":"decimal","value":1.5},
                  "enabled":{"type":"flag","value":true}
                }}
                """;
        var wire = provider.readStrict(json);
        assertEquals(new InitializationValue.Text("凯尔"), wire.updates().get("name"));
        assertEquals(new InitializationValue.IntegerNumber(16), wire.updates().get("age"));
        assertEquals(new InitializationValue.DecimalNumber(1.5), wire.updates().get("ratio"));
        assertEquals(new InitializationValue.Flag(true), wire.updates().get("enabled"));
        assertThrows(Exception.class, () -> provider.readStrict(json.replace("\"flag\"", "\"array\"")));
    }

    /** 验证第二次纠错收到原稿、上一版和最新错误，且纠错次数有上限。
     * @param finalReplyValid 第二次纠错是否保留原文并修复地点格式
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void correctsPlayReplyAtMostTwice(boolean finalReplyValid) {
        ObjectMapper mapper = new ObjectMapper();
        RestClient.Builder builder = RestClient.builder().baseUrl("https://model.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String url = "https://model.test/chat/completions";
        String original = """
                {"narration":"你走到柜台前。","action":null,"options":["询问登记"],"updates":{"location":"柜台前"}}
                """;
        String firstCorrection = original.replace("\"location\":\"柜台前\"",
                "\"location\":{\"type\":\"text\",\"name\":\"柜台前\"}");
        String fixed = firstCorrection.replace("\"name\"", "\"value\"");

        server.expect(requestTo(url)).andRespond(modelReply(mapper, original));
        server.expect(requestTo(url)).andExpect(request -> {
            JsonNode messages = mapper.readTree(((MockClientHttpRequest) request).getBodyAsString()).path("messages");
            assertTrue(messages.path(0).path("content").asText().contains("\"location\":{\"type\":\"text\",\"value\""));
            JsonNode input = mapper.readTree(messages.path(1).path("content").asText());
            assertEquals(original, input.path("originalReply").asText());
            assertTrue(input.path("previousCorrection").isNull());
            assertTrue(input.path("latestError").asText().contains("updates.location"));
        }).andRespond(modelReply(mapper, firstCorrection));
        server.expect(requestTo(url)).andExpect(request -> {
            JsonNode input = modelUserInput(mapper, request);
            assertEquals(original, input.path("originalReply").asText());
            assertEquals(firstCorrection, input.path("previousCorrection").asText());
            assertTrue(input.path("latestError").asText().contains("value"));
        }).andRespond(modelReply(mapper, finalReplyValid ? fixed : fixed.replace("你走到柜台前。", "你已完成登记。")));

        OpenAiCompatibleNarrativeProvider provider = new OpenAiCompatibleNarrativeProvider(builder.build(), mapper, "test-model");
        NarrativeRequest request = request();
        NarrativePrompt prompt = new NarrativePrompt("协议纠错测试", request.playerInput(), request.snapshot(), request.locale(), request.history(), true);
        if (finalReplyValid) {
            NarrativeResponse response = provider.respond(prompt);
            assertEquals("你走到柜台前。", response.narration());
            assertEquals(List.of("询问登记"), response.options());
            assertEquals(new InitializationValue.Text("柜台前"), response.updates().get("location"));
        } else {
            NarrativeProviderException failure = assertThrows(NarrativeProviderException.class,
                    () -> provider.respond(prompt));
            assertEquals("output_parse_failed", failure.reasonCode());
            assertTrue(failure.getMessage().contains("已纠错两次"));
        }
        server.verify();
    }

    /** 构造返回指定模型文本的正常上游响应。
     * @param mapper JSON 映射器
     * @param text 模型回复原文
     */
    private static ResponseCreator modelReply(ObjectMapper mapper, String text) {
        ObjectNode body = mapper.createObjectNode();
        ObjectNode choice = body.putArray("choices").addObject();
        choice.put("finish_reason", "stop");
        choice.putObject("message").put("content", text);
        return withSuccess(body.toString(), MediaType.APPLICATION_JSON);
    }

    /** 读取模型请求中序列化后的用户输入对象。
     * @param mapper JSON 映射器
     * @param request 待检查的模型请求
     */
    private static JsonNode modelUserInput(ObjectMapper mapper, ClientHttpRequest request) throws IOException {
        JsonNode messages = mapper.readTree(((MockClientHttpRequest) request).getBodyAsString()).path("messages");
        return mapper.readTree(messages.path(1).path("content").asText());
    }

    /** 验证输出上限缺失或越界时收敛到允许区间，避免旧配置文件读出 0。 */
    @Test
    void maxTokensSettingIsNormalized() {
        assertEquals(2048, new com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Settings(
                "k", true, "", "", null).maxTokens());
        assertEquals(2048, new com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Settings(
                "k", true, "", "", 10).maxTokens());
        assertEquals(4096, new com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Settings(
                "k", true, "", "", 4096).maxTokens());
        assertEquals(65536, new com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Settings(
                "k", true, "", "", 99999).maxTokens());
    }

    /** 验证输出截断时扩大 token 预算，且每轮分别记录发出的消息和收到的正文。
     * @throws Exception 测试请求或响应验证失败
     */
    @Test
    void truncatedOutputRetriesWithLargerTokenBudget() throws Exception {
        var builder = org.springframework.web.client.RestClient.builder().baseUrl("https://model.test");
        var server = org.springframework.test.web.client.MockRestServiceServer.bindTo(builder).build();
        String truncated = """
                {"choices":[{"message":{"content":"{\\"narration\\":\\"半句"},"finish_reason":"length"}],"usage":{"completion_tokens":256}}
                """;
        String completed = """
                {"choices":[{"message":{"content":"{ \\"narration\\":\\"夜色降临。\\",\\"action\\":null,\\"options\\":[\\"继续前进\\"],\\"updates\\":{} }"},"finish_reason":"stop"}],"usage":{"completion_tokens":120}}
                """;
        for (int expected : new int[]{256, 512}) {
            server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo("https://model.test/chat/completions"))
                    .andExpect(request -> assertEquals(expected, maxTokensOf(request)))
                    .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                            truncated, org.springframework.http.MediaType.APPLICATION_JSON));
        }
        server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo("https://model.test/chat/completions"))
                .andExpect(request -> assertEquals(1024, maxTokensOf(request)))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                        completed, org.springframework.http.MediaType.APPLICATION_JSON));

        var provider = new OpenAiCompatibleNarrativeProvider(builder.build(), new ObjectMapper(), "test-model", 256);
        Logger logger = (Logger) LoggerFactory.getLogger("com.gameneko.aigame.narrative.diagnostics");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        Logger content = (Logger) LoggerFactory.getLogger("com.gameneko.aigame.logging.content");
        content.addAppender(appender);
        logger.addAppender(appender);
        NarrativeResponse response;
        try {
            response = provider.respond(new NarrativePrompt("system", "input", snapshot(), "zh-CN"));
        } finally {
            logger.detachAppender(appender);
            content.detachAppender(appender);
            appender.stop();
        }

        assertEquals("夜色降临。", response.narration());
        List<ILoggingEvent> attempts = appender.list.stream()
                .filter(event -> List.of("narrative.retry", "narrative.completed").contains(event.getMessage()))
                .toList();
        assertEquals(3, attempts.size());
        for (ILoggingEvent summary : attempts) {
            assertFalse(summary.getKeyValuePairs().stream().anyMatch(pair ->
                    List.of("systemMessage", "userMessage", "modelResponse", "modelRefusal").contains(pair.key)));
        }
        List<ILoggingEvent> originals = attempts.stream().map(summary -> appender.list.stream()
                .filter(entry -> "model.content".equals(entry.getMessage()))
                .filter(entry -> logField(entry, "attemptId").equals(logField(summary, "attemptId")))
                .findFirst().orElseThrow()).toList();
        assertEquals(3, originals.stream().map(entry -> logField(entry, "attemptId")).distinct().count());
        assertEquals("{\"narration\":\"半句", logField(originals.get(0), "modelResponse"));
        assertEquals("{\"narration\":\"半句", logField(originals.get(1), "modelResponse"));
        assertEquals("{ \"narration\":\"夜色降临。\",\"action\":null,\"options\":[\"继续前进\"],\"updates\":{} }",
                logField(originals.get(2), "modelResponse"));
        for (ILoggingEvent attempt : originals) {
            assertEquals("system\n\n" + NarrativeProviderConfiguration.SCHEMA_DESCRIPTION, logField(attempt, "systemMessage"));
            assertEquals("input", new ObjectMapper().readTree((String) logField(attempt, "userMessage"))
                    .path("playerInput").asText());
        }
        server.verify();
    }

    /** 验证 JSON 模式发送的消息包含关键词，且上游诊断依据实际请求。 */
    @Test
    void upstreamErrorsLogOnlyClassifiedDiagnostics() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://model.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String url = "https://model.test/chat/completions";
        server.expect(requestTo(url))
                .andExpect(jsonPath("$.response_format.type").value("json_object"))
                .andExpect(jsonPath("$.messages[0].content").value("判定\n\n只返回一个 JSON 对象。"))
                .andExpect(jsonPath("$.messages[1].content").value("草案"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"error":{"message":"json_object requires messages: must contain the word 'json'. private-upstream-text",
                                  "code":"invalid_request_error","param":"response_format"}}
                        """));
        server.expect(requestTo(url))
                .andExpect(jsonPath("$.messages[0].content").value("识别\n\n只返回一个 JSON 对象。"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).body("private-proxy-text"));
        server.expect(requestTo(url))
                .andExpect(jsonPath("$.messages[0].content").value("输出 JSON"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body("""
                        {"error":{"message":"private-unknown-text","code":"private-code","param":"private-param"}}
                        """));

        OpenAiCompatibleNarrativeProvider provider = new OpenAiCompatibleNarrativeProvider(builder.build(),
                new ObjectMapper(), "test-model");
        Logger logger = (Logger) LoggerFactory.getLogger("com.gameneko.aigame.narrative.diagnostics");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        Logger content = (Logger) LoggerFactory.getLogger("com.gameneko.aigame.logging.content");
        content.addAppender(appender);
        logger.addAppender(appender);
        RequestAttributes previous = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        try {
            assertThrows(NarrativeProviderException.class,
                    () -> provider.completeJson("world_draft_judge", "判定", "草案"));
            assertThrows(NarrativeProviderException.class,
                    () -> provider.completeJson("world_draft_identify", "识别", "草案"));
            assertThrows(NarrativeProviderException.class,
                    () -> provider.completeJson("world_draft_generation", "输出 JSON", "世界描述"));
        } finally {
            RequestContextHolder.setRequestAttributes(previous);
            logger.detachAppender(appender);
            content.detachAppender(appender);
            appender.stop();
        }

        List<ILoggingEvent> attempts = appender.list.stream()
                .filter(event -> "narrative.completed".equals(event.getMessage())).toList();
        assertEquals(3, attempts.size());
        for (ILoggingEvent summary : attempts) {
            assertFalse(summary.getKeyValuePairs().stream().anyMatch(pair ->
                    List.of("systemMessage", "userMessage", "modelResponse", "modelRefusal").contains(pair.key)));
        }
        List<ILoggingEvent> originals = attempts.stream().map(summary -> appender.list.stream()
                .filter(entry -> "model.content".equals(entry.getMessage()))
                .filter(entry -> logField(entry, "attemptId").equals(logField(summary, "attemptId")))
                .findFirst().orElseThrow()).toList();
        assertEquals(3, originals.stream().map(entry -> logField(entry, "attemptId")).distinct().count());
        ILoggingEvent judge = attempts.getFirst();
        assertEquals("world_draft_judge", logField(judge, "operation"));
        assertEquals(1, logField(judge, "callIndex"));
        assertEquals(1, logField(judge, "attempt"));
        assertEquals("json_object", logField(judge, "responseFormat"));
        assertEquals(400, logField(judge, "upstreamStatus"));
        assertEquals("json_mode_prompt_missing_keyword", logField(judge, "upstreamDiagnosis"));
        assertEquals("upstream_error", logField(judge, "diagnosisSource"));
        assertEquals("response_format", logField(judge, "upstreamErrorParam"));
        assertEquals("判定\n\n只返回一个 JSON 对象。", logField(originals.getFirst(), "systemMessage"));
        assertEquals(2, logField(attempts.get(1), "callIndex"));
        assertEquals("unknown", logField(attempts.get(1), "diagnosisSource"));
        assertEquals(3, logField(attempts.get(2), "callIndex"));
        assertEquals("unclassified_upstream_error", logField(attempts.get(2), "upstreamDiagnosis"));
        assertFalse(appender.list.stream().anyMatch(event -> event.getKeyValuePairs().toString().contains("private-")));
        for (ILoggingEvent attempt : originals) {
            assertEquals(null, logField(attempt, "modelResponse"));
        }
        server.verify();
    }

    /** 验证缺少关键词的原始请求仍可按本地证据归类。 */
    @Test
    void diagnosesMissingKeywordWhenOnlyRequestProvidesEvidence() {
        HttpClientErrorException error = HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request",
                new HttpHeaders(), new byte[0], StandardCharsets.UTF_8);

        assertEquals("request_inspection", ModelHttpErrorDiagnostics.classify(new ObjectMapper(), error,
                "json_object", "判定草案", "世界描述").source());
    }

    /** 获取结构化日志中的指定字段。
     * @param event 单轮模型调用日志
     * @param key 待检查的字段名
     */
    private static Object logField(ILoggingEvent event, String key) {
        return event.getKeyValuePairs().stream().filter(pair -> key.equals(pair.key)).findFirst().orElseThrow().value;
    }

    /** 读取模拟请求体中的 max_tokens 字段。 */
    private static int maxTokensOf(org.springframework.http.client.ClientHttpRequest request) {
        String body = ((org.springframework.mock.http.client.MockClientHttpRequest) request).getBodyAsString();
        try {
            return new ObjectMapper().readTree(body).path("max_tokens").asInt();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** 构造最小可信快照。 */
    private static NarrativeSnapshot snapshot() {
        return new NarrativeSnapshot(new NarrativeSnapshot.WorldView(1, "dawn",
                "村庄", "北境", List.of(), List.of(), List.of()), List.of());
    }

    /** 构造最小服务端可信叙事请求。 */
    private static NarrativeRequest request() {
        return new NarrativeRequest("test-game", 0, "观察四周", "zh-CN", snapshot());
    }
}
