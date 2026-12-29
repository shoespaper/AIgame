package com.gameneko.aigame;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.application.GameInstanceService;
import com.gameneko.aigame.application.InitializeWorldRequest;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.application.port.NarrativeProvider;
import com.gameneko.aigame.application.port.ModelJsonProvider;
import com.gameneko.aigame.content.ContentCatalog;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.GameEngineRuntime;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.infrastructure.ClasspathGameEngineFactory;
import com.gameneko.aigame.narrative.NarrativePrompt;
import com.gameneko.aigame.narrative.NarrativeProviderException;
import com.gameneko.aigame.narrative.NarrativeResponse;
import com.gameneko.aigame.rulesets.ap.ApInventory;
import com.gameneko.aigame.rulesets.ap.ApGameEngineRuntime;
import java.nio.charset.StandardCharsets;
import com.gameneko.aigame.rulesets.ap.ApItem;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 使用 mock 模型和真实 HTTP 玩家入口验收三组直执行与七组自然语言，逐组保留证据。 */
@SpringBootTest(properties = {
        "aigame.logging.directory=./target/logs/test-${PID}",
        "aigame.logging.run-id=test-${PID}",
        "aigame.templates.enabled=false",
        "aigame.persistence.root=${java.io.tmpdir}/aigame-off01-${random.uuid}",
        "aigame.image.assets-directory=${java.io.tmpdir}/aigame-off01-images-${random.uuid}"
})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Off01PlayerEntryAcceptanceTests {
    @MockitoBean private ModelJsonProvider characterModel;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private GameRepository repository;
    @Autowired private GameInstanceService instances;
    @Autowired private ClasspathGameEngineFactory engines;
    @Autowired private ContentCatalog catalog;
    @MockitoBean private NarrativeProvider provider;
    private final List<ObjectNode> evidence = new ArrayList<>();
    private final Deque<NarrativeResponse> proposals = new ArrayDeque<>();
    private ArrayNode calls;
    private boolean descriptionFails;

    /** 创建三组按钮和七组自然语言测试，每组使用独立存档。 */
    @TestFactory
    Stream<DynamicTest> playerEntryGroups() {
        return IntStream.rangeClosed(1, 10).mapToObj(index -> DynamicTest.dynamicTest(
                index <= 3 ? "D" + index + " 直执行" : "N" + (index - 3) + " 自然语言", () -> runGroup(index)));
    }

    /** 执行一组入口验收，失败时也保存输入输出。
     * @param index 一至三为直执行，四至十为自然语言
     */
    private void runGroup(int index) throws Exception {
        when(characterModel.completeJsonOnce(any(), any(), any())).thenReturn(CharacterFixture.standard());
        ObjectNode row = mapper.createObjectNode();
        row.put("group", index <= 3 ? "D" + index : "N" + (index - 3));
        row.put("mode", index <= 3 ? "direct" : "natural_language_with_mock_model");
        row.put("modelCostCny", 0);
        calls = mapper.createArrayNode();
        row.set("modelCalls", calls);
        evidence.add(row);
        try {
            String name = index == 5 ? "疗伤药" : "山草药剂";
            String gameId = "off01-" + index + "-" + UUID.randomUUID();
            GameInstance<?> game = fixture(gameId, name);
            ApState state = (ApState) game.rulesetState();
            ApItem herb = find(state, name, 5);
            ApItem potion = find(state, "基础药水", 10);
            if (index == 3 || index == 8) {
                purchase(gameId, name, 5, 1, "herbalist");
                purchase(gameId, name, 20, 1, "duheng");
                state = state(gameId);
                assertEquals(3, find(state, name, 5).count());
                assertEquals(herb.id(), find(state, name, 5).id());
                assertEquals(2, state.inventory().stream().filter(item -> item.name().equals(name)).count());
            }
            if (index == 2) {
                GameEngineRuntime<?, ?> engine = engines.createForGame("ap", catalog.world("cinder_continent"), gameId);
                ApState battle = ((ApGameEngineRuntime) engine).resolve(state,
                        new ActionIntent("start_battle", "", List.of(text("monsterId", "basic_attack")))).nextState();
                game = repository.load(gameId).orElseThrow().withProgress(game.worldState(), battle);
                repository.save(game);
                state = battle;
            }
            configureProvider();
            calls.removeAll();
            ApState before = state(gameId);
            row.set("before", mapper.valueToTree(repository.load(gameId).orElseThrow()));
            long revision = repository.load(gameId).orElseThrow().revision();
            String input;
            String itemId = herb.id();
            boolean needsInput = index == 7 || index == 9;
            if (index == 3) itemId = find(before, name, 20).id();
            if (index == 6) itemId = potion.id();
            input = switch (index) {
                case 1 -> "点击山草药剂条目的立即使用一份";
                case 2 -> "战斗中点击山草药剂立即使用一份";
                case 3 -> "点击同名但恢复20的山草药剂";
                case 4 -> "我服一份向杜衡买的山草药剂，处理腰侧刚添的伤，继续持剑留意野兽。";
                case 5 -> "我用一份杜衡卖的疗伤药处理前臂伤口，站稳堤面继续防备它。";
                case 6 -> "我喝一瓶开局带的基础药水，山草药剂不要动。";
                case 7 -> "我喝点药。";
                case 8 -> "用一份恢复五点的山草药剂，恢复二十点的那份留着。";
                case 9 -> "用我已经没有的解毒剂，别动其他药。";
                default -> "使用一份山草药剂，然后继续前进。";
            };
            if (index > 3) {
                if (index == 9) proposals.add(response(new ActionIntent("use_item", "", List.of(text("itemId", "missing_antidote")))));
                if (needsInput) proposals.add(new NarrativeResponse("请先确定要使用哪一种药；当前没有发生消耗。", null,
                        List.of("查看背包", "选择具体药品", "暂不使用"), Map.of(), null, "needs_input"));
                else proposals.add(response(use(itemId)));
            }
            descriptionFails = index == 10;
            ObjectNode payload = mapper.createObjectNode().put("expectedRevision", revision).put("playerInput", input).put("locale", "zh-CN");
            if (index <= 3) payload.put("choiceId", "use_item:" + itemId);
            row.set("input", payload);
            String turn = UUID.randomUUID().toString();
            JsonNode terminal = stream(gameId, turn, payload, row);
            assertEquals("complete", terminal.path("type").asText());
            JsonNode result = terminal.path("result");
            ApState after = state(gameId);
            row.set("after", mapper.valueToTree(repository.load(gameId).orElseThrow()));
            if (needsInput) {
                assertTrue(result.path("needsInput").asBoolean());
                assertEquals(before, after);
                assertEquals(revision, repository.load(gameId).orElseThrow().revision());
                row.put("assertions", "澄清返回 needsInput；物品、HP、AP、战斗游标、修订均不变；未用替代品。");
                if (index == 9) assertEquals(2, calls.size());
                if (index == 7) {
                    proposals.add(response(use(herb.id())));
                    ObjectNode follow = mapper.createObjectNode();
                    ObjectNode answer = mapper.createObjectNode().put("expectedRevision", revision).put("playerInput", "就用一份山草药剂");
                    follow.set("input", answer);
                    row.set("continuation", follow);
                    JsonNode resolved = stream(gameId, UUID.randomUUID().toString(), answer, follow).path("result");
                    assertFalse(resolved.path("needsInput").asBoolean());
                    assertEquals(1, state(gameId).player().inventory().require(herb.id()).count());
                    assertEquals(3, state(gameId).player().inventory().require(potion.id()).count());
                    assertEquals(25, state(gameId).hpCurrent());
                    assertTrue(calls.get(1).path("history").toString().contains("我喝点药"));
                    follow.set("after", mapper.valueToTree(repository.load(gameId).orElseThrow()));
                    follow.put("assertions", "回答澄清后仍有前文，只结算一次正确药品。");
                }
            } else {
                ApItem selected = before.player().inventory().require(itemId);
                long remaining = after.inventory().stream().filter(item -> item.id().equals(selected.id())).mapToLong(ApItem::count).sum();
                assertEquals(selected.count() - 1, remaining);
                for (ApItem other : before.inventory()) if (!other.id().equals(itemId)) assertEquals(other, after.player().inventory().require(other.id()));
                if (index != 2) assertEquals(Math.min(before.hpMax(), before.hpCurrent() + selected.effects().hpRecovery()), after.hpCurrent());
                else {
                    assertEquals(before.battle().round() + 1, after.battle().round());
                    assertEquals(before.battle().combatant("player").currentAp() - 1, after.battle().combatant("player").currentAp());
                    assertEquals(after.hpCurrent(), after.battle().combatant("player").hp());
                    assertEquals(5, after.battle().log().stream().filter(event -> event.action().name().equals("ITEM")).findFirst().orElseThrow().healing());
                }
                assertEquals(revision + 1, repository.load(gameId).orElseThrow().revision());
                assertTrue(result.path("confirmedEvents").toString().contains(itemId));
                assertEquals(itemId, result.at("/confirmedEvents/0/details/itemId/value").asText());
                assertEquals(1, result.at("/confirmedEvents/0/details/count/value").asInt());
                assertEquals(remaining, result.at("/confirmedEvents/0/details/remainingCount/value").asLong());
                assertFalse(calls.get(0).path("snapshot").has("recentConfirmedEvents"));
                row.put("assertions", "仅指定物品 count 减一，其他物品不变；实际恢复与 effects 一致；只推进一次修订；战斗组额外验证 AP、轮转与玩家生命同步。");
                if (index == 10) assertTrue(result.path("receiptOnly").asBoolean());
                if (index == 1 || index == 10) {
                    JsonNode repeated = stream(gameId, turn, payload, row);
                    assertEquals(terminal, repeated);
                    assertEquals(after, state(gameId));
                    row.put("retryAssertion", "同 turnId 重连结果一致，没有重复扣药或保存。");
                }
            }
            assertFalse(mapper.valueToTree(after).has("resources"));
            assertFalse(mapper.valueToTree(after).has("hpCurrent"));
            row.put("conclusion", "PASS");
        } catch (Exception | AssertionError failure) {
            row.put("conclusion", "FAIL");
            row.put("failure", failure.toString());
            throw failure;
        }
    }

    /** 设置只返回确定性回复的模型桩，不连接外部服务。 */
    private void configureProvider() {
        reset(provider);
        proposals.clear();
        descriptionFails = false;
        when(provider.respond(any())).thenAnswer(invocation -> {
            NarrativePrompt prompt = invocation.getArgument(0);
            ObjectNode call = mapper.createObjectNode().put("playerInput", prompt.userInput()).put("confirmedOnly", prompt.confirmedOnly());
            call.set("snapshot", mapper.valueToTree(prompt.snapshot()));
            call.set("history", mapper.valueToTree(prompt.history()));
            calls.add(call);
            if (prompt.confirmedOnly() && descriptionFails) {
                call.put("error", "mock 描写失败；没有真实模型调用");
                throw new NarrativeProviderException("模拟描写失败", false);
            }
            NarrativeResponse reply = prompt.confirmedOnly() ? new NarrativeResponse("依据本轮确认事件完成描写。", null,
                    List.of("查看背包", "继续前进", "观察周围")) : proposals.removeFirst();
            call.set("mockOutput", mapper.valueToTree(reply));
            return reply;
        });
    }

    /** 创建无模板权威存档并通过真实交易入口买入药品。
     * @param gameId 独立存档 ID
     * @param medicine 药品名称
     */
    private GameInstance<?> fixture(String gameId, String medicine) throws Exception {
        configureProvider();
        GameInstance<?> game = instances.initializeWithDefaults(gameId, InitializeWorldRequest.defaults("cinder_continent"), "ap");
        ApState state = (ApState) game.rulesetState();
        ApInventory bag = ApInventory.supplies(50, 2, 3);
        for (ApItem item : state.inventory()) if (item.type().equals("weapon") || item.type().equals("armor")) bag = bag.add(item);
        state = state.withPlayer(state.player().withInventory(bag)).withVitality(20, state.spCurrent());
        GameEngineRuntime<?, ?> generic = engines.createForGame("ap", catalog.world("cinder_continent"), gameId);
        ApGameEngineRuntime engine = (ApGameEngineRuntime) generic;
        for (String npc : List.of("duheng", "herbalist")) state = engine.resolve(state, new ActionIntent("register_npc", "", List.of(
                text("npcId", npc), text("name", npc.equals("duheng") ? "杜衡" : "另一位药师"), text("npcType", "merchant")))).nextState();
        repository.save(game.withProgress(game.worldState(), state));
        purchase(gameId, medicine, 5, 2, "duheng");
        return repository.load(gameId).orElseThrow();
    }

    /** 用实际 HTTP 交易提案与确认建立来源事件，不创建 NPC 库存。
     * @param gameId 当前存档
     * @param name 商品名称
     * @param hp 单份恢复量
     * @param count 购买数量
     * @param npc 来源人物 ID
     */
    private void purchase(String gameId, String name, int hp, long count, String npc) throws Exception {
        configureProvider();
        ApItem copper = state(gameId).inventory().stream().filter(item -> item.type().equals("currency")).findFirst().orElseThrow();
        proposals.add(response(new ActionIntent("exchange_with_npc", "", List.of(text("npcId", npc),
                new ActionIntent.Argument("give", new InitializationValue.ListValue(mapper.valueToTree(List.of(Map.of("itemId", copper.id(), "count", count))))),
                new ActionIntent.Argument("receive", new InitializationValue.ListValue(mapper.valueToTree(List.of(Map.of("name", name, "type", "consumable", "count", count, "effects", Map.of("hpRecovery", hp))))))))));
        JsonNode proposed = sync(gameId, Map.of("expectedRevision", repository.load(gameId).orElseThrow().revision(), "playerInput", "向药师购买" + name));
        assertFalse(proposed.path("game").path("actionChoices").isEmpty());
        sync(gameId, Map.of("expectedRevision", repository.load(gameId).orElseThrow().revision(), "choiceId", proposed.path("game").path("actionChoices").get(0).path("id").asText()));
    }

    /** 调用同步玩家入口。
     * @param gameId 当前存档
     * @param payload 实际 HTTP 请求
     */
    private JsonNode sync(String gameId, Object payload) throws Exception {
        return mapper.readTree(mvc.perform(post("/api/games/" + gameId + "/narration").contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsString(payload))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** 调用前端实际使用的 SSE 入口并保留全部输出事件。
     * @param gameId 当前存档
     * @param turn 稳定回合 ID
     * @param payload 实际请求体
     * @param row 本组证据容器
     */
    private JsonNode stream(String gameId, String turn, JsonNode payload, ObjectNode row) throws Exception {
        MvcResult async = mvc.perform(post("/api/games/" + gameId + "/narration/turns/" + turn).contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsString(payload))).andExpect(request().asyncStarted()).andReturn();
        async.getAsyncResult(10000);
        String text = mvc.perform(asyncDispatch(async)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        ArrayNode events = mapper.createArrayNode();
        for (String line : text.split("\\R")) if (line.startsWith("data:")) events.add(mapper.readTree(line.substring(5)));
        row.set(row.has("output") ? "reconnectOutput" : "output", events);
        assertFalse(events.isEmpty(), text);
        return events.get(events.size() - 1);
    }

    /** 读取当前权威 AP 状态。
     * @param gameId 存档标识
     */
    private ApState state(String gameId) { return (ApState) repository.load(gameId).orElseThrow().rulesetState(); }

    /** 在测试事实中选择已知效果的物品。
     * @param state 当前状态
     * @param name 显示名称
     * @param hp 已知恢复效果
     */
    private ApItem find(ApState state, String name, int hp) { return state.inventory().stream().filter(item -> item.name().equals(name) && item.effects().hpRecovery() == hp).findFirst().orElseThrow(); }

    /** 创建本组模拟提案。
     * @param action 模型桩提交的结构化动作
     */
    private NarrativeResponse response(ActionIntent action) { return new NarrativeResponse(null, action, List.of()); }

    /** 创建精确使用意图。
     * @param itemId 当前物品 ID
     */
    private ActionIntent use(String itemId) { return new ActionIntent("use_item", "", List.of(text("itemId", itemId))); }

    /** 创建文本参数。
     * @param name 参数名称
     * @param value 参数文本
     */
    private ActionIntent.Argument text(String name, String value) { return new ActionIntent.Argument(name, new InitializationValue.Text(value)); }

    /** 将每组完整输入输出写入报告证据，失败也保留。 */
    @AfterAll
    void saveEvidence() throws Exception {
        Path directory = Path.of("target", "logs", "test-" + ProcessHandle.current().pid(), "off01");
        Files.createDirectories(directory);
        mapper.writerWithDefaultPrettyPrinter().writeValue(directory.resolve("player-entry-results.json").toFile(), evidence);
    }
}
