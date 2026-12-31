package com.gameneko.aigame;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.application.ModelSettingsScope;
import com.gameneko.aigame.application.PlayerSpace;
import com.gameneko.aigame.application.port.GameRepository.Correction;
import com.gameneko.aigame.application.port.GameRepository.Kind;
import com.gameneko.aigame.application.port.GameRepository.Narration;
import com.gameneko.aigame.application.port.GameRepository.TurnEntry;
import com.gameneko.aigame.application.port.GameRepository.TurnInput;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.GameStateTypeResolver;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.persistence.JdbcGameRepository;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 用模拟 HTTP 和一次性 MySQL 验证双账号边界，不调用模型。 */
@SpringBootTest(properties = {
        "aigame.mode=SHARED", "aigame.templates.enabled=false", "aigame.model-bases="
})
@AutoConfigureMockMvc
class SharedPlayerIT {
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4");
    private static final String PASSWORD = "test_only_password";
    private String playerA;
    private String playerB;
    private static final String HEADER = "X-AIgame-Player";
    @TempDir static Path root;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired GameRepository games;
    @Autowired JdbcClient jdbc;
    @Autowired GameStateTypeResolver types;
    @Autowired TransactionTemplate transactions;

    /** 启动独立数据库并指定临时文件目录。
     * @param registry 测试配置注册表
     */
    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        MYSQL.start();
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("aigame.content.root", () -> root.toString());
    }

    /** 释放测试容器。 */
    @AfterAll
    static void stopDatabase() { MYSQL.stop(); }

    /** 每个场景都通过注册流程创建独立玩家。 */
    @BeforeEach
    void players() throws Exception {
        String suffix = UUID.randomUUID().toString().replaceAll("[^a-f]", "");
        playerA = register("Player_A_" + suffix);
        playerB = register("Player_B_" + suffix);
    }

    /** 注册并取得数据库分配的 UUID。
     * @param name 测试用户名
     */
    private String register(String name) throws Exception {
        mvc.perform(post("/api/account/register").header(HEADER, "account").contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(Map.of("username", name, "password", PASSWORD,
                        "confirmation", PASSWORD, "accepted", true)))).andExpect(status().isOk());
        return jdbc.sql("SELECT user_id FROM player_account WHERE username=?").param(name).query(String.class).single();
    }

    /** 经登录入口换取独立会话。
     * @param id 预期账号 UUID
     */
    private MockHttpSession login(String id) throws Exception {
        String name = jdbc.sql("SELECT username FROM player_account WHERE user_id=?").param(id).query(String.class).single();
        MvcResult result = mvc.perform(post("/api/account/login").header(HEADER, "account").contentType(APPLICATION_JSON)
                        .content(mapper.writeValueAsBytes(Map.of("username", name, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    /** 缺少会话、伪造身份、旧标签页、日志下载和已退出会话都不能进入私有数据。 */
    @Test
    void sessionBoundary() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk());
        mvc.perform(get("/api/games").header(HEADER, playerA)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/session")).andExpect(status().isUnauthorized());
        MockHttpSession a = login(playerA);
        mvc.perform(get("/api/games").session(a).header(HEADER, playerB)).andExpect(status().isForbidden());
        mvc.perform(get("/api/settings/image?player=" + playerA).session(a)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/games/same").session(a)).andExpect(status().isForbidden());
        mvc.perform(get("/api/settings/logs/export").session(a).header(HEADER, playerA)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/session").session(a).header(HEADER, playerA)).andExpect(status().isNoContent());
        assertTrue(a.isInvalid());
    }

    /** 同标识存档在不同账号中分别读取和删除，异步任务结束后恢复外层身份。 */
    @Test
    void savesAndWorkers() throws Exception {
        MockHttpSession a = login(playerA);
        MockHttpSession b = login(playerB);
        assertThrows(IllegalStateException.class, () -> games.load("same"));
        AtomicReference<String> setting = new AtomicReference<>();
        Runnable worker;
        try (PlayerSpace.AutoCloseableScope ignored = PlayerSpace.enter(UUID.fromString(playerA))) {
            games.saveOpening(GameInstance.narrativeOnly("same", world("first")), null);
            worker = ModelSettingsScope.capture(() -> setting.set(games.load("same").orElseThrow().worldState().setting()));
        }
        mvc.perform(get("/api/games/same/save").session(b).header(HEADER, playerB)).andExpect(status().isNotFound());
        mvc.perform(post("/api/games/same/rewind").session(b).header(HEADER, playerB).contentType(APPLICATION_JSON)
                .content("{\"expectedRevision\":0,\"turnId\":\"" + UUID.randomUUID() + "\"}")).andExpect(status().isNotFound());
        try (PlayerSpace.AutoCloseableScope ignored = PlayerSpace.enter(UUID.fromString(playerB))) {
            games.saveOpening(GameInstance.narrativeOnly("same", world("second")), null);
            worker.run();
            assertEquals("first", setting.get());
            assertEquals("second", games.load("same").orElseThrow().worldState().setting());
        }
        mvc.perform(delete("/api/games/same").session(b).header(HEADER, playerB)).andExpect(status().isNoContent());
        mvc.perform(get("/api/games/same/save").session(a).header(HEADER, playerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.setting").value("first"));
    }

    /** 两个仓库实例同时提交同一修订，不能依靠进程内同一把锁通过检查。 */
    @Test
    void concurrentWriters() throws Exception {
        GameInstance<?> initial = GameInstance.narrativeOnly("race", world("race"));
        GameRepository second = new JdbcGameRepository(mapper, types, jdbc, transactions);
        CyclicBarrier barrier = new CyclicBarrier(2);
        try (PlayerSpace.AutoCloseableScope ignored = PlayerSpace.enter(UUID.fromString(playerA));
             ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            games.saveOpening(initial, null);
            Future<Boolean> first = workers.submit(() -> attempt(games, initial, barrier));
            Future<Boolean> other = workers.submit(() -> attempt(second, initial, barrier));
            assertTrue(first.get(15, TimeUnit.SECONDS) != other.get(15, TimeUnit.SECONDS));
            assertEquals(1, games.load("race").orElseThrow().revision());
            assertEquals(1, second.history("race").turns().size());
        }
    }

    /** 在独立线程提交玩家的一次行动。
     * @param repository 该设备使用的仓库实例
     * @param initial 两台设备读到的相同状态
     * @param barrier 同时开始提交的同步点
     */
    private boolean attempt(GameRepository repository, GameInstance<?> initial, CyclicBarrier barrier) throws Exception {
        try (PlayerSpace.AutoCloseableScope ignored = PlayerSpace.enter(UUID.fromString(playerA))) {
            TurnInput input = new TurnInput(UUID.randomUUID(), "出发", true);
            barrier.await(5, TimeUnit.SECONDS);
            repository.saveTurn(initial, initial.withRevision(1), new TurnEntry(input, 1,
                    Narration.receipt(List.of("已保存"), "race"), List.of(), List.of()));
            return true;
        } catch (GameRequestException conflict) {
            assertEquals(GameRequestException.Code.REVISION_MISMATCH, conflict.code());
            return false;
        }
    }

    /** 另一登录会话可以读取回溯结果，修订冲突和重复回合不得推进状态。 */
    @Test
    void durableTurns() throws Exception {
        MockHttpSession other = login(playerA);
        String id = "timeline";
        UUID turn = UUID.randomUUID();
        Narration opening = new Narration("开场", List.of(), false);
        Narration receipt = Narration.receipt(List.of("已结算"), "request");
        TurnInput input = new TurnInput(turn, "出发", true);
        try (PlayerSpace.AutoCloseableScope ignored = PlayerSpace.enter(UUID.fromString(playerA))) {
            GameInstance<?> start = GameInstance.narrativeOnly(id, world("first"));
            games.saveOpening(start, opening);
            GameInstance<?> first = start.withRevision(1);
            TurnEntry entry = new TurnEntry(input, 1, receipt, List.of(), List.of());
            games.saveTurn(start, first, entry);
            assertThrows(GameRequestException.class, () -> games.saveTurn(start, first, entry));
            assertThrows(GameRequestException.class, () -> games.saveTurn(first, first.withRevision(2),
                    new TurnEntry(input, 2, receipt, List.of(), List.of())));
            assertEquals(1, games.load(id).orElseThrow().revision());
            assertEquals(receipt, games.history(id).turns().getFirst().display());
            games.finishTurn(first, turn, new Narration("抵达", List.of(), false));
            games.checkpoint(first);
            assertEquals("抵达", games.history(id).turns().getFirst().display().narration());
            assertEquals(id, games.list().getFirst().gameId());
            GameInstance<?> edited = first.withRevision(2);
            games.saveCorrection(edited, new Correction(UUID.randomUUID(), 2, Kind.TEXT, turn, null, "抵达", "到达", null));
            assertEquals("到达", games.history(id).turns().getFirst().display().narration());
            GameInstance<?> restored = games.rewind(edited, turn);
            games.finishTurn(first, turn, receipt);
            assertEquals(3, restored.revision());
            assertTrue(games.history(id).turns().isEmpty());
            assertTrue(games.history(id).corrections().isEmpty());
            assertEquals(turn, games.history(id).lastRewind().turnId());
            assertEquals(opening, games.history(id).opening());
        }
        mvc.perform(get("/api/games/timeline/save").session(other).header(HEADER, playerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.setting").value("first"));
        try (PlayerSpace.AutoCloseableScope ignored = PlayerSpace.enter(UUID.fromString(playerA))) {
            GameInstance<?> stale = games.load(id).orElseThrow();
            games.delete(id);
            assertThrows(GameRequestException.class, () -> games.save(stale.withRevision(4)));
            assertTrue(games.load(id).isEmpty());
        }
    }

    /** 构造纯叙事初态。@param name 用于区分两份存档的世界名 */
    private static WorldState world(String name) {
        return new WorldState("book", "1.0", 0, name, "", "home", "", "", 1, "morning",
                Map.of(), "", null, null, null, null, null);
    }

    /** 两类密钥只在自己的目录保留，相同的世界书标识不会复用另一个账号的正文。 */
    @Test
    void privateSettingsAndBooks() throws Exception {
        MockHttpSession a = login(playerA);
        MockHttpSession b = login(playerB);
        String text = "/api/settings/narrative";
        String image = "/api/settings/image";
        mvc.perform(put(text).session(a).header(HEADER, playerA).contentType(APPLICATION_JSON).content("""
                {"enabled":false,"providers":[{"id":"00000000-0000-0000-0000-000000000099","name":"demo",
                "protocol":"OPENAI_CHAT","baseUrl":"https://example.invalid/v1","models":[],"apiKey":"dummy"}]}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.providers[0].apiKey").doesNotExist());
        mvc.perform(get(text).session(a).header(HEADER, playerA)).andExpect(jsonPath("$.providers[0].keyConfigured").value(true));
        mvc.perform(get(text).session(b).header(HEADER, playerB)).andExpect(jsonPath("$.providers").isEmpty());
        mvc.perform(put(image).session(a).header(HEADER, playerA).contentType(APPLICATION_JSON)
                .content("{\"protocol\":\"OPENAI\",\"apiKey\":\"dummy\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.keyConfigured").value(true)).andExpect(jsonPath("$.apiKey").doesNotExist());
        mvc.perform(get(image).session(b).header(HEADER, playerB)).andExpect(jsonPath("$.keyConfigured").value(false));
        String books = "/api/games/initialization/worldbooks";
        for (String id : new String[]{playerA, playerB}) {
            mvc.perform(post(books).session(id.equals(playerA) ? a : b).header(HEADER, id).contentType(APPLICATION_JSON)
                    .content("""
                            {"id":"custom_same","name":"%s","type":"demo","descriptionHint":"test"}
                            """.formatted(id))).andExpect(status().is2xxSuccessful());
        }
        mvc.perform(get(books + "/custom_same").session(a).header(HEADER, playerA)).andExpect(jsonPath("$.name").value(playerA));
        mvc.perform(get(books + "/custom_same").session(b).header(HEADER, playerB)).andExpect(jsonPath("$.name").value(playerB));
        for (String id : new String[]{playerA, playerB}) {
            mvc.perform(get("/api/games/initialization/catalog").session(id.equals(playerA) ? a : b).header(HEADER, id))
                    .andExpect(jsonPath("$.worlds[?(@.id == 'custom_same')].name").value(hasItem(id)));
        }
    }

    /** 跨账号不能续写草案，同存档同回合不同输入必须分别执行缺档检查。 */
    @Test
    void sessionsAndStreams() throws Exception {
        MockHttpSession a = login(playerA);
        MockHttpSession b = login(playerB);
        String drafts = "/api/initialization/worldbuild/sessions";
        MvcResult draft = mvc.perform(post(drafts).session(a).header(HEADER, playerA)).andExpect(status().isOk()).andReturn();
        String sessionId = mapper.readTree(draft.getResponse().getContentAsByteArray()).path("id").asText();
        mvc.perform(post(drafts + "/" + sessionId + "/save").session(b).header(HEADER, playerB)
                .contentType(APPLICATION_JSON).content("{\"version\":1}")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SESSION_NOT_FOUND"));
        String route = "/api/games/absent/narration/turns/" + UUID.randomUUID();
        for (String id : new String[]{playerA, playerB}) {
            MvcResult stream = mvc.perform(post(route).session(id.equals(playerA) ? a : b).header(HEADER, id)
                    .contentType(APPLICATION_JSON).content("{\"playerInput\":\"" + id + "\"}")).andReturn();
            stream.getAsyncResult(8000);
            mvc.perform(asyncDispatch(stream)).andExpect(status().isOk()).andExpect(content().string(containsString("SAVE_NOT_FOUND")));
        }
    }
}
