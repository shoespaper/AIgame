package com.gameneko.aigame.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.gameneko.aigame.application.ImageGenerationClient.Picture;
import com.gameneko.aigame.application.ImageModelSettings.Change;
import com.gameneko.aigame.application.ImageModelSettings.Config;
import com.gameneko.aigame.application.ImageModelSettings.Protocol;
import com.gameneko.aigame.application.SceneBackgroundService.Asset;
import com.gameneko.aigame.application.SceneBackgroundService.AssetRef;
import com.gameneko.aigame.application.SceneBackgroundService.Binding;
import com.gameneko.aigame.application.SceneBackgroundService.Generate;
import com.gameneko.aigame.application.SceneBackgroundService.Job;
import com.gameneko.aigame.application.SceneBackgroundService.Period;
import com.gameneko.aigame.application.SceneBackgroundService.Selection;
import com.gameneko.aigame.application.SceneBackgroundService.SkyMask;
import com.gameneko.aigame.application.SceneBackgroundService.SkyMode;
import com.gameneko.aigame.application.SceneBackgroundService.State;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.application.port.GameRepository.Narration;
import com.gameneko.aigame.application.port.GameRepository.TurnEntry;
import com.gameneko.aigame.application.port.GameRepository.TurnInput;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.infrastructure.ClasspathGameStateTypeResolver;
import com.gameneko.aigame.narrative.SceneDescription;
import com.gameneko.aigame.persistence.FileGameRepository;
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
            SceneDescription corridor = new SceneDescription("corridor", null, "潮湿的石砌通道。", false, false, true);
            service.observe(records.get("first"), corridor);
            assertFalse(service.view("first").skyVisible());
            assertEquals(Period.BASE, service.view("first").period());
            UUID original = service.view("first").placeId();
            assertTrue(service.knownScenes(records.get("first")).get(original).current());
            assertFalse(service.knownScenes(game("first", "world-one", "林间", 2)).get(original).current());
            service.observe(records.get("first"), new SceneDescription("room", null, "人物和物件", false, true, false));
            assertEquals("corridor", service.view("first").sceneType());
            assertEquals(Period.BASE, service.view("first").period());
            assertTrue(service.view("first").prompt().contains("潮湿的石砌通道。空景"));
            assertEquals("走廊", service.view("first").typeLabels().get("corridor"));
            assertEquals("走廊", service.view("second").typeLabels().get("corridor"));
            assertEquals("未分类", service.view("other").typeLabels().get("unknown"));
            UUID firstScene = service.view("first").sceneContextId();
            Generate request = new Generate(UUID.randomUUID(), firstScene, "宽幅地下城走廊背景", Period.BASE, false);
            assertFalse(service.view("first").imageModelConfigured());
            assertThrows(GameRequestException.class, () -> service.start("first", request));
            assertEquals(0, calls.get());
            assertTrue(settings.save(change).keyConfigured());
            assertFalse(mapper.writeValueAsString(settings.read().view()).contains("mock-key"));
            assertTrue(settings.save(new Change(change.protocol(), change.baseUrl(), change.model(), change.size(), "", false, null)).keyConfigured());
            assertTrue(service.view("first").imageModelConfigured());
            assertThrows(GameRequestException.class, () -> service.start("first",
                    new Generate(UUID.randomUUID(), firstScene, "地下走廊", Period.NIGHT, false)));
            assertEquals(0, calls.get());
            assertEquals(request.requestId(), service.start("first", request).id());
            assertEquals(request.requestId(), service.start("first", request).id());
            records.put("first", game("first", "world-one", "林间", 2));
            service.observe(records.get("first"), new SceneDescription("forest_path", null, "密林", false, false, false));
            assertNotEquals(firstScene, service.view("first").sceneContextId());
            release.countDown();
            awaitReady(service, "first", request.requestId(), Duration.ofSeconds(5));
            assertEquals(8, service.preview("first", request.requestId()).height());
            assertTrue(hasFile(directory.resolve("assets/jobs"), request.requestId() + ".png"));
            Binding binding = new Binding("corridor", "火把照亮的地宫通道", false, Period.BASE, null);
            Asset asset = service.save("first", request.requestId(), binding);
            assertTrue(hasFile(directory.resolve("assets/worlds"), asset.id() + ".png"));
            assertFalse(hasFile(directory.resolve("assets/jobs"), request.requestId() + ".png"));
            assertEquals(asset, service.save("first", request.requestId(), binding));
            assertNull(service.view("first").background());
            GameInstance<?> first = records.get("first");
            service.observe(first, new SceneDescription("new_kind", null, "奇异空间", true, false, true));
            UUID odd = service.view("first").placeId();
            assertEquals("unknown", service.view("first").sceneType());
            service.rebind("first", asset.id(), new Binding("unknown", "特殊空间", true, Period.BASE, null));
            assertFalse(service.view("first").defaults().containsKey("unknown"));
            assertNull(service.view("first").background());
            assertNotEquals(original, odd);
            service.observe(records.get("other"), new SceneDescription("unlisted", null, "异域", false, false, true));
            assertNull(service.view("other").background());
            records.put("first", game("first", "world-one", "旧城地下通道", 3));
            service.observe(records.get("first"), new SceneDescription("room", original, "无效改写", false, true, false));
            assertEquals(original, service.view("first").placeId());
            assertNotEquals(firstScene, service.view("first").sceneContextId());
            assertEquals("corridor", service.view("first").sceneType());
            assertEquals(Period.BASE, service.view("first").period());
            service.select("first", new Selection(service.view("first").sceneContextId(), "unknown", null));
            assertEquals(asset.id(), service.view("first").background().id());
            service.rebind("first", asset.id(), binding);
            SceneDescription renamed = new SceneDescription("corridor", null, "石壁上的火把", false, false, true);
            service.observe(records.get("second"), renamed);
            service.observe(records.get("other"), new SceneDescription("corridor", null, "地宫通道", true, false, true));
            assertEquals(asset.id(), service.view("second").background().id());
            records.put("second", game("second", "world-one", "北城地宫", 2, "夜晚"));
            assertEquals(Period.BASE, service.view("second").period());
            assertEquals(asset.id(), service.view("second").background().id());
            assertEquals("走廊", service.view("second").typeLabels().get("corridor"));
            assertEquals("走廊", service.view("other").typeLabels().get("corridor"));
            assertEquals(asset.id(), service.view("other").background().id());
            assertEquals(service.view("first").libraryId(), service.view("other").backgroundLibraryId());
            assertTrue(service.view("other").assets().isEmpty());
            UUID secondScene = service.view("second").sceneContextId();
            Generate matchingRequest = new Generate(UUID.randomUUID(), secondScene, "另一张地下城走廊背景", Period.BASE, false);
            GameRequestException matched = assertThrows(GameRequestException.class, () -> service.start("second", matchingRequest));
            assertEquals("当前场景已有可用背景。", matched.getMessage());
            assertEquals(1, calls.get());
            service.rebind("second", asset.id(), new Binding("dungeon", "火把照亮的地宫通道", true, Period.BASE, null));
            assertNull(service.view("second").background());
            assertEquals("走廊", service.view("second").typeLabels().get("corridor"));
            assertEquals(asset.id(), service.select("second", new Selection(secondScene, "dungeon", null)).background().id());
            assertFalse(settings.save(new Change(change.protocol(), change.baseUrl(), change.model(), change.size(), "", true, null)).keyConfigured());
            assertEquals(asset.id(), service.view("second").background().id());
        } finally {
            release.countDown();
            server.stop(0);
        }
    }

    /** 验证离开地点后提交回溯，后续地点的图片和生图任务仍在素材库中。 */
    @Test
    void rewindKeepsGeneratedImageAndRefreshesLocation() throws Exception {
        HttpServer server = server();
        String encoded = Base64.getEncoder().encodeToString(picture("png"));
        server.createContext("/v1/images/generations", exchange -> reply(exchange,
                "{\"data\":[{\"b64_json\":\"" + encoded + "\"}]}"));
        server.start();
        try {
            GameRepository repository = new FileGameRepository(mapper, directory.resolve("rewind-saves"),
                    new ClasspathGameStateTypeResolver());
            ImageModelSettings settings = new ImageModelSettings(mapper, directory.resolve("rewind-image-settings.json").toString());
            settings.save(new Change(Protocol.OPENAI, base(server) + "/v1", "mock-image", "auto", "mock-key", false, null));
            SceneBackgroundService service = new SceneBackgroundService(repository, settings, new ImageGenerationClient(mapper),
                    mapper, directory.resolve("rewind-assets").toString());
            String id = "rewind-scene";
            GameInstance<?> before = game(id, "test-world", "旧城门", 0);
            GameInstance<?> after = game(id, "test-world", "地下城走廊", 1);
            UUID turnId = UUID.randomUUID();
            repository.save(before);
            repository.saveTurn(before, after, new TurnEntry(new TurnInput(turnId, "我进入走廊。", true), 1,
                    new Narration("你走进去。", List.of("观察"), false), List.of(), List.of()));
            service.observe(after, new SceneDescription("corridor", null, "石墙", false, false, false));
            UUID sceneId = service.view(id).sceneContextId();
            Generate request = new Generate(UUID.randomUUID(), sceneId, "宽幅地下城走廊", Period.BASE, false);
            service.start(id, request);
            awaitReady(service, id, request.requestId(), Duration.ofSeconds(5));
            Asset asset = service.save(id, request.requestId(), new Binding("corridor", "走廊背景", true, Period.BASE, null));
            assertEquals(asset.id(), service.view(id).background().id());

            assertEquals("旧城门", new GameSaveService(repository).rewind(id, 1, turnId).instance().worldState().location());
            SceneBackgroundService.View view = service.view(id);
            assertNotEquals(sceneId, view.sceneContextId());
            assertFalse(view.prompt().contains("旧城门"));
            assertNull(view.background());
            assertTrue(view.assets().contains(asset));
            assertEquals(asset.id(), view.defaults().get("corridor"));
            assertEquals(State.SAVED, service.job(id, request.requestId()).state());
            assertEquals(asset.id(), service.select(id, new Selection(view.sceneContextId(), null,
                    new AssetRef(view.libraryId(), asset.id()))).background().id());
        } finally {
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
        service.start(gameId, new Generate(id, service.view(gameId).sceneContextId(), prompt, Period.BASE, false));
        awaitReady(service, gameId, id, Duration.ofMinutes(4));
        Asset asset = service.save(gameId, id, new Binding("town", "雨夜边镇", false, Period.BASE, null));
        Picture picture = service.libraryImage(service.view(gameId).libraryId(), asset.id());
        assertEquals(asset.id(), service.view(gameId).background().id());
        assertEquals("image/png", picture.mediaType());
        assertTrue(picture.width() > picture.height());
        System.out.printf("Saved scene asset: world=%s type=%s id=%s%n", worldId, asset.sceneType(), asset.id());
    }

    /** 验证透明请求仅覆盖单次格式，且不绕过方舟系列限制。 */
    @Test
    void scopesTransparentFormatToOneRequest() {
        ImageGenerationOptions jpeg = new ImageGenerationOptions("jpeg", "opaque", null, null, null,
                null, List.of(), "high", 82);
        Config original = new Config(Protocol.OPENAI, "https://example.test", "gpt-image-1.5", "auto", "mock", jpeg);
        Config override = original.withTransparentSky();
        assertEquals("png", override.advanced().outputFormat());
        assertEquals("transparent", override.advanced().background());
        assertEquals("high", override.advanced().quality());
        assertNull(override.advanced().outputCompression());
        assertEquals(jpeg, original.advanced());
        for (String model : List.of("doubao-seedream-4-0-260415", "doubao-seedream-5-0-flash-260915")) {
            Config ark = new Config(Protocol.VOLCENGINE_ARK, "https://example.test", model, "1K", "mock", null);
            assertThrows(GameRequestException.class, ark::withTransparentSky);
        }
    }

    /** 验证任务统计同时包含完全透明与半透明像素，保存后仍可复用透明区域。 */
    @Test
    void countsSkyPixelsAndPersistsAlphaBinding() throws Exception {
        BufferedImage image = new BufferedImage(3, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(1, 0, 0x80ffffff);
        image.setRGB(2, 0, 0xffffffff);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        String encoded = Base64.getEncoder().encodeToString(output.toByteArray());
        HttpServer server = server();
        server.createContext("/images/generations", exchange ->
                reply(exchange, "{\"data\":[{\"b64_json\":\"" + encoded + "\"}]}"));
        server.start();
        try {
            String id = "sky-alpha";
            GameInstance<?> game = game(id, "sky-world", "城门", 0);
            GameRepository repository = mock(GameRepository.class);
            when(repository.load(id)).thenAnswer(invocation -> Optional.of(game));
            ImageModelSettings settings = new ImageModelSettings(mapper, directory.resolve("alpha-settings.json").toString());
            settings.save(new Change(Protocol.VOLCENGINE_ARK, base(server), "doubao-seedream-5-5-261028",
                    "1K", "mock-key", false, null));
            SceneBackgroundService service = new SceneBackgroundService(repository, settings,
                    new ImageGenerationClient(mapper), mapper, directory.resolve("alpha-library").toString());
            service.observe(game, new SceneDescription("town", null, "城门上空", false, true, false));
            UUID request = UUID.randomUUID();
            service.start(id, new Generate(request, service.view(id).sceneContextId(), "城门", Period.BASE, true));
            awaitReady(service, id, request, Duration.ofSeconds(5));
            assertEquals(2, service.job(id, request).transparentPixels());
            SkyMask mask = new SkyMask(SkyMode.ALPHA, null, null);
            service.save(id, request, new Binding("town", "城门", true, Period.BASE, mask));
            assertEquals(mask, service.view(id).background().skyMask());
            assertTrue(service.view(id).skyVisible());
            assertEquals(2, service.job(id, request).transparentPixels());
            assertEquals("opaque", settings.read().advanced().background());
        } finally { server.stop(0); }
    }

    /** 验证点选遮罩入库、同地点时段匹配，以及时段切换不调用模型。 */
    @Test
    void preservesSkySelectionAndPrefersLocalTimeVariant() throws Exception {
        HttpServer server = server();
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<JsonNode> body = new AtomicReference<>();
        String encoded = Base64.getEncoder().encodeToString(picture("png"));
        server.createContext("/v1/images/generations", exchange -> {
            body.set(mapper.readTree(exchange.getRequestBody()));
            calls.incrementAndGet();
            reply(exchange, "{\"data\":[{\"b64_json\":\"" + encoded + "\"}]}");
        });
        server.start();
        try {
            String id = "sky-scene";
            GameRepository repository = mock(GameRepository.class);
            AtomicReference<GameInstance<?>> current = new AtomicReference<>(game(id, "sky-world", "城门", 0, "白天"));
            when(repository.load(id)).thenAnswer(invocation -> Optional.of(current.get()));
            ImageModelSettings settings = new ImageModelSettings(mapper, directory.resolve("sky-model.json").toString());
            settings.save(new Change(Protocol.OPENAI, base(server) + "/v1", "mock-image", "auto", "mock-key", false, null));
            String root = directory.resolve("sky-library").toString();
            SceneBackgroundService service = new SceneBackgroundService(repository, settings, new ImageGenerationClient(mapper), mapper, root);
            service.observe(current.get(), new SceneDescription("town", null, "可见屋顶上的天空", false, true, false));
            UUID scene = service.view(id).sceneContextId();
            Generate base = new Generate(UUID.randomUUID(), scene, "通用底图", Period.BASE, true);
            service.start(id, base);
            awaitReady(service, id, base.requestId(), Duration.ofSeconds(5));
            assertEquals("transparent", body.get().path("background").asText());
            assertEquals("png", body.get().path("output_format").asText());
            assertEquals(0, service.job(id, base.requestId()).transparentPixels());
            assertThrows(GameRequestException.class, () -> service.start(id,
                    new Generate(base.requestId(), scene, base.prompt(), Period.BASE, false)));
            assertThrows(GameRequestException.class, () -> service.save(id, base.requestId(),
                    new Binding("town", "城门", true, Period.BASE, new SkyMask(SkyMode.COLOR, 12, List.of(720 * 405)))));
            assertThrows(GameRequestException.class, () -> service.save(id, base.requestId(),
                    new Binding("town", "城门", true, Period.BASE, new SkyMask(SkyMode.ALPHA, null, null))));
            SkyMask mask = new SkyMask(SkyMode.COLOR, 12, List.of(0, 290000));
            Asset daytime = service.save(id, base.requestId(), new Binding("town", "城门", true, Period.BASE, mask));
            assertEquals(mask, service.view(id).background().skyMask());
            Generate night = new Generate(UUID.randomUUID(), scene, "城门夜景", Period.NIGHT, false);
            assertEquals(Period.NIGHT, service.start(id, night).period());
            awaitReady(service, id, night.requestId(), Duration.ofSeconds(5));
            assertEquals("opaque", body.get().path("background").asText());
            Asset nighttime = service.save(id, night.requestId(), new Binding("town", "城门夜景", true, Period.NIGHT, null));
            assertEquals(daytime.id(), service.view(id).background().id());
            current.set(game(id, "sky-world", "城门", 1, "夜晚"));
            SceneBackgroundService reopened = new SceneBackgroundService(repository, settings, new ImageGenerationClient(mapper), mapper, root);
            assertEquals(Period.NIGHT, reopened.view(id).period());
            assertEquals(nighttime.id(), reopened.view(id).background().id());
            // 本时段已有差分时，仍允许玩家主动切换到通用图，刷新后保持选择。
            assertEquals(daytime.id(), reopened.select(id, new Selection(scene, null,
                    new AssetRef(reopened.view(id).libraryId(), daytime.id()))).background().id());
            assertEquals(daytime.id(), service.view(id).background().id());
            current.set(game(id, "sky-world", "城门", 2, "黄昏"));
            assertEquals(daytime.id(), reopened.view(id).background().id());
            assertEquals(mask, reopened.view(id).background().skyMask());
            assertEquals(2, calls.get());
        } finally {
            server.stop(0);
        }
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
        return game(id, world, location, revision, "傍晚");
    }

    /** 创建带可控剧情时段的测试存档。
     * @param id 游戏标识
     * @param world 世界书标识
     * @param location 地点
     * @param revision 修订号
     * @param time 权威叙事时间
     */
    private static GameInstance<?> game(String id, String world, String location, long revision, String time) {
        return GameInstance.narrativeOnly(id, new WorldState(world, "1", revision, "设定", "", location, "区域",
                "", 1, time, Map.of(), "", List.of(), List.of(), Map.of(), List.of()));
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
