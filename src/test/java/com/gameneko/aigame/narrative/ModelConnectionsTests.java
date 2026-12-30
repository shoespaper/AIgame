package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.application.ModelSettingsScope;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Binding;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Model;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Protocol;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Provider;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Settings;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.TokenField;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** 上游由本机 HTTP 桩替换，只验证配置、协议、路由和尝试次数。 */
class ModelConnectionsTests {
    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID chatId = UUID.randomUUID();
    private final UUID messagesId = UUID.randomUUID();
    private final Binding gm = new Binding(chatId, "same");
    private final Binding judge = new Binding(messagesId, "same");
    @TempDir Path temp;

    /** 创建隔离的双协议目录。
     * @param base 上游根地址
     */
    private Settings directory(String base) {
        Provider chat = new Provider(chatId, "同名", Protocol.OPENAI_CHAT, base,
                List.of(new Model("same", 4096, TokenField.max_completion_tokens, true),
                        new Model("second", 2048, TokenField.max_tokens, false)), "demo-chat", false, false);
        Provider messages = new Provider(messagesId, "同名", Protocol.ANTHROPIC, base,
                List.of(new Model("same", 2048, TokenField.max_tokens, false)), "demo-messages", false, false);
        return new Settings(true, List.of(chat, messages), gm, judge, null, false);
    }

    /** 验证脱敏、换地址、过期版本、无效引用与同服务多模型。 */
    @Test void credentialsAndReferences() throws Exception {
        NarrativeRuntimeSettingsService service = new NarrativeRuntimeSettingsService(mapper, temp.resolve("a.json").toString());
        Settings result = service.write(directory("https://example.org/v1"));
        assertFalse(mapper.writeValueAsString(result).contains("apiKey"));
        assertTrue(result.resolve(true).provider().keyConfigured());
        assertEquals("demo-messages", service.read().resolve(true).provider().apiKey());
        Provider changed = new Provider(chatId, "同名", Protocol.OPENAI_CHAT, "https://example.com/v1",
                result.resolve(false).provider().models(), "", false, true);
        assertThrows(GameRequestException.class, () -> service.prepare(changed, service.read()));
        assertThrows(GameRequestException.class, () -> service.write(new Settings(true, result.providers(),
                gm, new Binding(messagesId, "missing"), result.revision(), false)));
        service.write(new Settings(true, result.providers(), gm, new Binding(chatId, "second"), result.revision(), false));
        assertThrows(GameRequestException.class, () -> service.write(result));
        assertEquals("second", service.read().resolve(true).model().id());
        assertEquals("demo-chat", service.read().resolve(true).provider().apiKey());
    }

    /** 验证旧配置须确认替换，旧凭据不回传，虚拟线程沿用提交时绑定。 */
    @Test void backupAndAsyncScope() throws Exception {
        Path file = temp.resolve("old.json");
        String original = mapper.createObjectNode().put("apiKey", "demo-old").put("enabled", true).toString();
        Files.writeString(file, original);
        NarrativeRuntimeSettingsService service = new NarrativeRuntimeSettingsService(mapper, file.toString());
        assertTrue(service.read().requiresSetup());
        assertFalse(mapper.writeValueAsString(service.read().masked()).contains("demo-old"));
        Settings draft = directory("https://example.org/v1");
        assertThrows(GameRequestException.class, () -> service.write(draft));
        Settings saved = service.write(new Settings(true, draft.providers(), gm, judge, null, true));
        assertEquals(original, Files.readString(temp.resolve("old.json." + saved.revision() + ".bak")));
        AtomicReference<Binding> binding = new AtomicReference<>();
        Runnable captured;
        try (ModelSettingsScope ignored = new ModelSettingsScope(service.read())) {
            captured = ModelSettingsScope.capture(() -> binding.set(ModelSettingsScope.current().judgeBinding()));
        }
        service.write(new Settings(true, saved.providers(), gm, null, saved.revision(), false));
        Thread.startVirtualThread(captured).join();
        assertEquals(judge, binding.get());
        assertNull(ModelSettingsScope.current());
        assertNull(service.read().judgeBinding());
    }

    /** 采集实际请求中的测试报文。
     * @param path 上游路径
     * @param bearer Chat 鉴权
     * @param key Messages 鉴权
     * @param body 请求内容
     */
    private record Sent(String path, String bearer, String key, JsonNode body) {}

    /** 用两个同名模型验证业务阶段、密钥隔离、截断和回合配置快照。 */
    @Test void routeAndSnapshot() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ConcurrentLinkedQueue<Sent> calls = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<String> replies = new ConcurrentLinkedQueue<>(List.of(
                """
                {"data":[{"id":"same"},{"id":"same"},{"id":"second"}]}
                """,
                """
                {"choices":[{"finish_reason":"stop","message":{"content":"{\\"ready\\":true}"}}]}
                """,
                """
                {"stop_reason":"end_turn","content":[{"type":"thinking","thinking":"ignored"},
                 {"type":"text","text":"{\\"ok\\":"},{"type":"text","text":"true}"}]}
                """,
                """
                {"stop_reason":"max_tokens","content":[{"type":"text","text":"{}"}]}
                """,
                """
                {"stop_reason":"refusal","content":[]}
                """,
                """
                {"choices":[{"finish_reason":"stop","message":{"content":"{}"}}]}
                """));
        server.createContext("/", exchange -> {
            try (exchange) {
                calls.add(new Sent(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization"),
                        exchange.getRequestHeaders().getFirst("x-api-key"), mapper.readTree(exchange.getRequestBody())));
                byte[] bytes = replies.remove().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            NarrativeRuntimeSettingsService service = new NarrativeRuntimeSettingsService(mapper, temp.resolve("b.json").toString());
            Settings page = service.write(directory(base));
            RuntimeNarrativeProvider runtime = new RuntimeNarrativeProvider(RestClient.builder(), mapper, service);
            Provider chat = page.resolve(false).provider();
            assertEquals(List.of("same", "second"), runtime.discover(chat));
            assertEquals("/v1/models", calls.remove().path());
            runtime.check(chat, "same");
            Sent probe = calls.remove();
            assertEquals("/v1/chat/completions", probe.path());
            assertEquals("Bearer demo-chat", probe.bearer());
            assertNull(probe.key());
            assertEquals(4096, probe.body().path("max_completion_tokens").intValue());
            assertEquals("json_object", probe.body().at("/response_format/type").textValue());
            try (ModelSettingsScope ignored = new ModelSettingsScope(service.read())) {
                service.write(new Settings(true, page.providers(), gm, null, page.revision(), false));
                assertTrue(runtime.completeJsonOnce(WorldDraftModel.JUDGE_STAGE, "JSON", "x").path("ok").asBoolean());
                Sent review = calls.remove();
                assertEquals("/v1/messages", review.path());
                assertEquals("demo-messages", review.key());
                assertNull(review.bearer());
                assertEquals("JSON", review.body().path("system").asText());
                assertFalse(review.body().has("response_format"));
                assertEquals(2048, review.body().path("max_tokens").intValue());
                for (String reason : List.of("output_truncated", "model_refusal")) {
                    NarrativeProviderException failure = assertThrows(NarrativeProviderException.class,
                            () -> runtime.completeJsonOnce(WorldDraftModel.JUDGE_STAGE, "JSON", "x"));
                    assertEquals(reason, failure.reasonCode());
                    assertEquals("/v1/messages", calls.remove().path());
                }
            }
            runtime.completeJsonOnce(WorldDraftModel.JUDGE_STAGE, "JSON", "x");
            assertEquals("/v1/chat/completions", calls.remove().path());
            assertTrue(calls.isEmpty());
            assertTrue(replies.isEmpty());
        } finally { server.stop(0); }
    }
}
