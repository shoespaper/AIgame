package com.gameneko.aigame.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.gameneko.aigame.application.ImageGenerationClient.Picture;
import com.gameneko.aigame.application.ImageModelSettings.Change;
import com.gameneko.aigame.application.ImageModelSettings.Config;
import com.gameneko.aigame.application.ImageModelSettings.Protocol;
import com.gameneko.aigame.application.SceneBackgroundService.Asset;
import com.gameneko.aigame.application.SceneBackgroundService.Binding;
import com.gameneko.aigame.application.SceneBackgroundService.Generate;
import com.gameneko.aigame.application.SceneBackgroundService.Job;
import com.gameneko.aigame.application.SceneBackgroundService.Selection;
import com.gameneko.aigame.application.SceneBackgroundService.State;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.narrative.SceneDescription;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 验证各生图协议、密钥处理及跨场景素材复用。 */
class SceneBackgroundTests {
    private final ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();
    @TempDir Path directory;

    /** 检查两种协议的请求字段，并验证上游 JPEG 会转换为标准 PNG。 */
    @Test
    void usesProviderSpecificPayloads() throws Exception {
        HttpServer server = server();
        byte[] png = picture("png");
        byte[] jpeg = picture("jpeg");
        String base = base(server);
        AtomicReference<JsonNode> openAiBody = new AtomicReference<>();
        AtomicReference<JsonNode> arkBody = new AtomicReference<>();
        AtomicReference<String> arkAuthorization = new AtomicReference<>();
        AtomicReference<String> downloadAuthorization = new AtomicReference<>();
        server.createContext("/v1/images/generations", exchange -> {
            openAiBody.set(mapper.readTree(exchange.getRequestBody()));
            reply(exchange, "{\"data\":[{\"b64_json\":\"" + Base64.getEncoder().encodeToString(png) + "\"}]}");
        });
        server.createContext("/api/v3/images/generations", exchange -> {
            arkBody.set(mapper.readTree(exchange.getRequestBody()));
            arkAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            reply(exchange, "{\"data\":[{\"url\":\"" + base + "/generated.png\"}]}");
        });
        server.createContext("/generated.png", exchange -> {
            downloadAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            reply(exchange, "image/jpeg", jpeg);
        });
        server.start();
        try {
            ImageGenerationClient client = new ImageGenerationClient(mapper);
            ImageGenerationOptions openAiOptions = new ImageGenerationOptions("jpeg", null, null, null,
                    null, null, List.of(), "low", 82);
            Picture openAi = client.generate(new Config(Protocol.OPENAI, base + "/v1", "gpt-image-1.5", "1536x1024", "mock-openai",
                    openAiOptions), "雨夜小镇");
            Picture ark = client.generate(new Config(Protocol.VOLCENGINE_ARK, base + "/api/v3", "doubao-seedream-5-5-261028", null,
                    "mock-ark", null), "雨夜小镇");
            assertEquals(8, openAi.width());
            assertEquals("image/png", ark.mediaType());
            assertEquals("89504e470d0a1a0a", HexFormat.of().formatHex(ark.bytes(), 0, 8));
            assertFalse(openAiBody.get().has("response_format"));
            assertEquals("1536x1024", openAiBody.get().path("size").asText());
            assertEquals("low", openAiBody.get().path("quality").asText());
            assertEquals(82, openAiBody.get().path("output_compression").asInt());
            assertEquals("1.5K", arkBody.get().path("size").asText());
            assertEquals("url", arkBody.get().path("response_format").asText());
            assertEquals("opaque", arkBody.get().path("background").asText());
            assertFalse(arkBody.get().has("stream"));
            assertFalse(arkBody.get().path("watermark").asBoolean(true));
            assertEquals("standard", arkBody.get().path("optimize_prompt_options").path("mode").asText());
            assertTrue(arkBody.get().path("prompt").asText().contains("16:9"));
            assertEquals("Bearer mock-ark", arkAuthorization.get());
            assertNull(downloadAuthorization.get());
        } finally { server.stop(0); }
    }

    /** 检查火山方舟的高级选项持久化、请求传输和模型专属校验。 */
    @Test
    void validatesAndSendsAdvancedArkOptions() throws Exception {
        String model = "doubao-seedream-5-5-261028";
        HttpServer server = server();
        AtomicReference<JsonNode> request = new AtomicReference<>();
        String encoded = Base64.getEncoder().encodeToString(picture("png"));
        server.createContext("/images/generations", exchange -> {
            request.set(mapper.readTree(exchange.getRequestBody()));
            reply(exchange, "{\"data\":[{\"b64_json\":\"" + encoded + "\"}]}");
        });
        server.start();
        try {
            ImageModelSettings settings = new ImageModelSettings(mapper, directory.resolve("advanced-image-settings.json").toString());
            List<String> references = List.of("https://assets.example.test/town.png");
            ImageGenerationOptions advanced = new ImageGenerationOptions("png", "transparent", "b64_json", true,
                    "standard", "21:9", references, null, null);
            settings.save(new Change(Protocol.VOLCENGINE_ARK, base(server), model, "3840x2160", "mock-ark", false, advanced));
            Config loaded = settings.read();
            assertEquals(advanced, loaded.advanced());
            Picture result = new ImageGenerationClient(mapper).generate(loaded, "通用背景");
            assertEquals("image/png", result.mediaType());
            assertEquals("3840x2160", request.get().path("size").asText());
            assertEquals("通用背景", request.get().path("prompt").asText());
            assertEquals("transparent", request.get().path("background").asText());
            assertEquals("b64_json", request.get().path("response_format").asText());
            assertTrue(request.get().path("watermark").asBoolean());
            assertEquals(references.getFirst(), request.get().path("image").path(0).asText());
            assertThrows(GameRequestException.class, () -> ImageGenerationOptions.validateSize(Protocol.VOLCENGINE_ARK, model, "512x512"));
            assertThrows(GameRequestException.class, () -> ImageGenerationOptions.validate(Protocol.VOLCENGINE_ARK, model,
                    new ImageGenerationOptions("jpeg", "transparent", null, null, null, null, null, null, null)));
            assertThrows(GameRequestException.class, () -> ImageGenerationOptions.validate(Protocol.VOLCENGINE_ARK, model,
                    new ImageGenerationOptions(null, null, null, null, "fast", null, null, null, null)));
            assertTrue(ImageGenerationOptions.profile(Protocol.VOLCENGINE_ARK, "doubao-seedream-4-0-250828").sizes().contains("4K"));
        } finally { server.stop(0); }
    }

    /** 检查 401 和无效图片只返回本地分类，不传播上游错误原文。 */
    @Test
    void classifiesRejectedAndMalformedImages() throws Exception {
        HttpServer server = server();
        server.createContext("/rejected/images/generations", exchange -> {
            byte[] body = "provider-private-message".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(401, body.length);
            try (exchange) { exchange.getResponseBody().write(body); }
        });
        server.createContext("/invalid/images/generations", exchange -> reply(exchange, "{\"data\":[{\"b64_json\":\"AAAA\"}]}"));
        server.start();
        try {
            ImageGenerationClient client = new ImageGenerationClient(mapper);
            ImageGenerationClient.Failure rejected = assertThrows(ImageGenerationClient.Failure.class,
                    () -> client.generate(new Config(Protocol.OPENAI, base(server) + "/rejected", "mock", "auto", "mock-key", null), "小镇"));
            assertEquals("provider_auth_rejected", rejected.reason());
            assertFalse(rejected.getMessage().contains("provider-private-message"));
            ImageGenerationClient.Failure invalid = assertThrows(ImageGenerationClient.Failure.class,
                    () -> client.generate(new Config(Protocol.OPENAI, base(server) + "/invalid", "mock", "auto", "mock-key", null), "小镇"));
            assertEquals("invalid_image", invalid.reason());
        } finally { server.stop(0); }
    }

    /** 检查任务去重、换场隔离、新类型名称复用、默认项和重复保存。 */
    @Test
    void sharesSavedImagesByWorldAndType() throws Exception {
        HttpServer server = server();
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        String encoded = Base64.getEncoder().encodeToString(picture("png"));
        server.createContext("/v1/images/generations", exchange -> {
            calls.incrementAndGet();
            try { release.await(4, TimeUnit.SECONDS); }
            catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
            reply(exchange, "{\"data\":[{\"b64_json\":\"" + encoded + "\"}]}");
        });
        server.start();
        try {
            ImageModelSettings settings = new ImageModelSettings(mapper, directory.resolve("settings.json").toString());
            Change change = new Change(Protocol.OPENAI, base(server) + "/v1", "mock-image", "auto", "mock-key", false, null);
            Map<String, GameInstance<?>> records = new HashMap<>();
            records.put("first", game("first", "world-one", "旧城地下通道", 1));
            records.put("second", game("second", "world-one", "北城地宫", 1));
            records.put("other", game("other", "world-two", "地下城走廊", 1));
            GameRepository repository = mock(GameRepository.class);
            when(repository.load(anyString())).thenAnswer(invocation -> Optional.ofNullable(records.get(invocation.getArgument(0))));
            SceneBackgroundService service = new SceneBackgroundService(repository, settings, new ImageGenerationClient(mapper),
                    mapper, directory.resolve("assets").toString());
            SceneDescription corridor = new SceneDescription("dungeon_corridor", "地下城走廊", "潮湿的石砌通道", false);
            service.observe(records.get("first"), corridor);
            assertEquals("地下城走廊", service.view("first").typeLabels().get("dungeon_corridor"));
            assertEquals(List.of("dungeon_corridor"), service.hints(records.get("second")).availableTypes());
            assertEquals("地下城走廊", service.hints(records.get("second")).typeLabels().get("dungeon_corridor"));
            assertTrue(service.view("other").typeLabels().isEmpty());
            UUID firstScene = service.view("first").sceneContextId();
            Generate request = new Generate(UUID.randomUUID(), firstScene, "宽幅地下城走廊背景");
            assertFalse(service.view("first").imageModelConfigured());
            assertThrows(GameRequestException.class, () -> service.start("first", request));
            assertEquals(0, calls.get());
            assertTrue(settings.save(change).keyConfigured());
            assertFalse(mapper.writeValueAsString(settings.read().view()).contains("mock-key"));
            assertTrue(settings.save(new Change(change.protocol(), change.baseUrl(), change.model(), change.size(), "", false, null)).keyConfigured());
            assertTrue(service.view("first").imageModelConfigured());
            assertEquals(0, calls.get());
            assertEquals(request.requestId(), service.start("first", request).id());
            assertEquals(request.requestId(), service.start("first", request).id());
            records.put("first", game("first", "world-one", "林间", 2));
            service.observe(records.get("first"), new SceneDescription("forest_path", null, "密林", false));
            assertNotEquals(firstScene, service.view("first").sceneContextId());
            release.countDown();
            awaitReady(service, "first", request.requestId(), Duration.ofSeconds(5));
            assertEquals(8, service.preview("first", request.requestId()).height());
            assertTrue(hasFile(directory.resolve("assets/jobs"), request.requestId() + ".png"));
            Binding binding = new Binding("dungeon_corridor", "火把照亮的地宫通道", false);
            Asset asset = service.save("first", request.requestId(), binding);
            assertTrue(hasFile(directory.resolve("assets/worlds"), asset.id() + ".png"));
            assertFalse(hasFile(directory.resolve("assets/jobs"), request.requestId() + ".png"));
            assertEquals(asset, service.save("first", request.requestId(), binding));
            assertNull(service.view("first").background());
            SceneDescription renamed = new SceneDescription("dungeon_corridor", "地宫通道", "石壁上的火把", false);
            service.observe(records.get("second"), renamed);
            service.observe(records.get("other"), renamed);
            assertEquals(asset.id(), service.view("second").background().id());
            assertEquals("地下城走廊", service.view("second").typeLabels().get("dungeon_corridor"));
            assertEquals("地宫通道", service.view("other").typeLabels().get("dungeon_corridor"));
            assertNull(service.view("other").background());
            UUID secondScene = service.view("second").sceneContextId();
            Generate matchingRequest = new Generate(UUID.randomUUID(), secondScene, "另一张地下城走廊背景");
            GameRequestException matched = assertThrows(GameRequestException.class, () -> service.start("second", matchingRequest));
            assertEquals("当前场景已有可用背景。", matched.getMessage());
            assertEquals(1, calls.get());
            service.rebind("second", asset.id(), new Binding("dungeon_entrance", "火把照亮的地宫通道", true));
            assertNull(service.view("second").background());
            assertEquals("地下城走廊", service.view("second").typeLabels().get("dungeon_corridor"));
            assertEquals(asset.id(), service.select("second", new Selection(secondScene, "dungeon_entrance", null)).background().id());
            assertFalse(settings.save(new Change(change.protocol(), change.baseUrl(), change.model(), change.size(), "", true, null)).keyConfigured());
            assertEquals(asset.id(), service.view("second").background().id());
        } finally {
            release.countDown();
            server.stop(0);
        }
    }

    /** 可选的方舟实测，密钥从进程环境读取，成功的背景登记到本地游戏素材库。 */
    @Test
    @EnabledIfEnvironmentVariable(named = "AIGAME_LIVE_ARK_TEST_KEY", matches = ".+")
    void generatesSceneUsingRealSeedream() {
        String key = System.getenv("AIGAME_LIVE_ARK_TEST_KEY");
        String worldId = "cinder_continent";
        String gameId = "seedream-image-check-" + UUID.randomUUID();
        String prompt = "横版 16:9 视觉小说游戏背景。边境小镇的雨夜，青石街通向石拱门，木屋窗户透出暖光，"
                + "低饱和蓝灰色调，湿地反光，写实手绘风格，街道为空景，画面中不出现文字或人物。";
        GameRepository repository = mock(GameRepository.class);
        when(repository.load(gameId)).thenReturn(Optional.of(game(gameId, worldId, "雨夜边镇", 1)));
        ImageModelSettings settings = new ImageModelSettings(mapper, directory.resolve("live-image-settings.json").toString());
        settings.save(new Change(Protocol.VOLCENGINE_ARK, "https://ark.cn-beijing.volces.com/api/v3",
                "doubao-seedream-5-5-261028", null, key, false, null));
        Path library = Path.of(System.getProperty("aigame.image.assets-directory", "./data/scene-backgrounds"));
        SceneBackgroundService service = new SceneBackgroundService(repository, settings, new ImageGenerationClient(mapper),
                mapper, library.toString());
        UUID id = UUID.randomUUID();
        service.start(gameId, new Generate(id, service.view(gameId).sceneContextId(), prompt));
        awaitReady(service, gameId, id, Duration.ofMinutes(4));
        Asset asset = service.save(gameId, id, new Binding("town", "雨夜边镇", false));
        Picture picture = service.image(gameId, asset.id());
        assertEquals(asset.id(), service.view(gameId).background().id());
        assertEquals("image/png", picture.mediaType());
        assertTrue(picture.width() > picture.height());
        System.out.printf("Saved scene asset: world=%s type=%s id=%s%n", worldId, asset.sceneType(), asset.id());
    }

    /** 轮询至生图完成并核对任务结果。
     * @param service 生图任务服务
     * @param gameId 发起生成的游戏标识
     * @param id 生图任务标识
     * @param timeout 等待生成的最长时间
     */
    private static void awaitReady(SceneBackgroundService service, String gameId, UUID id, Duration timeout) {
        assertTimeoutPreemptively(timeout, () -> {
            Job job = service.job(gameId, id);
            while (job.state() == State.GENERATING) {
                Thread.sleep(100);
                job = service.job(gameId, id);
            }
            assertEquals(State.READY, job.state(), job.error());
        });
    }

    /** 创建独立的无引擎测试存档。 @param id 游戏标识 @param world 世界书标识 @param location 地点 @param revision 修订号 */
    private static GameInstance<?> game(String id, String world, String location, long revision) {
        return GameInstance.narrativeOnly(id, new WorldState(world, "1", revision, "设定", "", location, "区域",
                "", 1, "傍晚", Map.of(), "", List.of(), List.of(), Map.of(), List.of()));
    }

    /** 建立监听本机随机端口的 HTTP 模拟服务。 */
    private static HttpServer server() throws IOException { return HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); }
    /** 获取模拟服务基址。 @param server 模拟服务 */
    private static String base(HttpServer server) { return "http://127.0.0.1:" + server.getAddress().getPort(); }
    /** 返回 JSON 测试响应。 @param exchange HTTP 请求 @param json JSON 文本 */
    private static void reply(HttpExchange exchange, String json) throws IOException {
        reply(exchange, "application/json", json.getBytes(StandardCharsets.UTF_8));
    }
    /** 返回定长测试响应。 @param exchange HTTP 请求 @param format 响应媒体类型 @param body 响应字节 */
    private static void reply(HttpExchange exchange, String format, byte[] body) throws IOException {
        try (exchange) {
            exchange.getResponseHeaders().set("Content-Type", format);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }
    /** 检查测试目录内是否存在指定文件。
     * @param root 用于查找的测试目录
     * @param name 预期的文件名
     */
    private static boolean hasFile(Path root, String name) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.anyMatch(file -> file.getFileName().toString().equals(name) && Files.isRegularFile(file));
        }
    }

    /** 创建可解码的测试图片。
     * @param format 测试图片格式，取 png 或 jpeg
     */
    private static byte[] picture(String format) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), format, buffer);
        return buffer.toByteArray();
    }
}
