package com.gameneko.aigame;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.api.NarrationStreamController;
import com.gameneko.aigame.application.NarrativeApplicationService;
import com.gameneko.aigame.application.GameInitializationFlow;
import com.gameneko.aigame.application.port.NarrativeProvider;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.application.port.GameRepository.Narration;
import com.gameneko.aigame.application.port.GameRepository.Correction;
import com.gameneko.aigame.application.port.GameRepository.Kind;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.GameSelection;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.narrative.NarrativePrompt;
import com.gameneko.aigame.narrative.NarrativeProviderException;
import com.gameneko.aigame.narrative.NarrativeResponse;
import com.gameneko.aigame.narrative.SceneDescription;
import com.gameneko.aigame.narrative.NarrativeSnapshot;
import com.gameneko.aigame.narrative.OpenAiCompatibleNarrativeProvider;
import com.gameneko.aigame.persistence.ConfirmedTemplateRegistry;
import com.gameneko.aigame.rulesets.ap.ApItem;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.AdditionalAnswers.returnsElementsOf;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 验证应用装配和游戏 API 的初始化、持久化与回合入口。 */
@SpringBootTest(properties = {
        "aigame.logging.directory=./target/logs/test-${PID}",
        "aigame.logging.run-id=test-${PID}",
        "aigame.templates.enabled=true",
        "aigame.persistence.root=${java.io.tmpdir}/aigame-tests",
        "aigame.templates.registry=${java.io.tmpdir}/aigame-templates-${random.uuid}/registry.json",
        "aigame.image.assets-directory=${java.io.tmpdir}/aigame-scenes-${random.uuid}"
})
@AutoConfigureMockMvc
class AIgameApplicationTests {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConfirmedTemplateRegistry templates;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private NarrativeApplicationService narrativeApplication;

    @MockitoSpyBean
    private GameRepository gameRepository;

    @Autowired
    private GameInitializationFlow initialization;

    @MockitoBean
    private NarrativeProvider narrativeProvider;

    /** 用确定性模型桩隔离 HTTP 集成测试，避免开发者本地 API 设置和外部模型影响回归。 */
    @BeforeEach
    void configureNarrativeProvider() {
        when(narrativeProvider.respond(any()))
                .thenReturn(new NarrativeResponse("确认后的行动已经发生。", null, List.of("继续前进", "就地休息", "查看背包")));
    }

    @Test
    void contextLoads() {
    }

    /** 验证同一内置世界书可用纯叙事和 AP 开局，并复用内置规则与素材。 */
    @Test
    void sameWorldbookOpensWithOrWithoutAp() throws Exception {
        mockMvc.perform(post("/api/games/template-story/initialize")
                        .contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"cinder_continent\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetId").doesNotExist());
        mockMvc.perform(post("/api/games/template-ap/initialize")
                        .contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"cinder_continent\",\"engineId\":\"ap\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetId").value("ap"));

        assertTrue(templates.world("template-story").at("/skill_types/0/engines").isMissingNode());
        assertTrue(templates.world("template-ap").at("/skill_types/0/engines/ap/template_id").isTextual());
        verifyNoInteractions(narrativeProvider);
    }

    @Test
    void healthEndpointReturnsUp() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void initializesWorldFromJsonRequest() throws Exception {
        mockMvc.perform(post("/api/worlds/initialize")
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {"worldId":"isekai_grey","name":"灰烬界",
                                 "location":"白栎镇","region":"forest","time":"黄昏"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.worldId").value("isekai_grey"))
                .andExpect(jsonPath("$.contentVersion").value("1.0"))
                .andExpect(jsonPath("$.day").value(1))
                .andExpect(jsonPath("$.time").value("黄昏"))
                .andExpect(jsonPath("$.weather").doesNotExist())
                .andExpect(jsonPath("$.season").doesNotExist())
                .andExpect(jsonPath("$.currentRegion").value("forest"))
                .andExpect(jsonPath("$.threatLevel").doesNotExist());
    }

    @Test
    void rejectsUnknownWorldFromJsonRequest() throws Exception {
        mockMvc.perform(post("/api/worlds/initialize")
                        .contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"missing\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Unsupported world: missing"));
    }

    @Test
    void rejectsMalformedJsonRequest() throws Exception {
        mockMvc.perform(post("/api/worlds/initialize")
                        .contentType(APPLICATION_JSON)
                        .content("{bad-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Request body must be valid JSON"));
    }

    @Test
    void savesAndLoadsWorldStateThroughApi() throws Exception {
        mockMvc.perform(post("/api/games/api-test/initialize")
                        .contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"isekai_grey\",\"engineId\":\"ap\",\"region\":\"forest\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/games/api-test/save")
                        .contentType(APPLICATION_JSON).content("{\"expectedRevision\":0}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/games/api-test/save"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.worldId").value("isekai_grey"))
                .andExpect(jsonPath("$.day").value(1));
    }

    @Test
    void saveEndpointDoesNotAcceptStatePatchFields() throws Exception {
        mockMvc.perform(post("/api/games/protected/initialize")
                        .contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"isekai_grey\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/games/protected/save")
                        .contentType(APPLICATION_JSON)
                        .content("{\"expectedRevision\":0,\"worldId\":\"forged\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/games/protected/save"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.worldId").value("isekai_grey"));
    }

    @Test
    void saveEndpointRejectsStaleRevision() throws Exception {
        mockMvc.perform(post("/api/games/stale/initialize")
                        .contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"isekai_grey\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/games/stale/save")
                        .contentType(APPLICATION_JSON)
                        .content("{\"expectedRevision\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVISION_MISMATCH"))
                .andExpect(jsonPath("$.error").value("Revision mismatch: expected 1, current 0"));
    }

    @Test
    void initializesAndPersistsCompleteGameInstance() throws Exception {
        mockMvc.perform(post("/api/games/instance-test/initialize")
                        .contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"isekai_grey\",\"engineId\":\"ap\",\"region\":\"forest\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gameId").value("instance-test"))
                .andExpect(jsonPath("$.rulesetId").value("ap"))
                .andExpect(jsonPath("$.rulesetVersion").value("baseline-1"))
                .andExpect(jsonPath("$.lifecycle").value("INITIALIZED"))
                .andExpect(jsonPath("$.world.worldId").value("isekai_grey"));

        mockMvc.perform(get("/api/games/instance-test/save"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.worldId").value("isekai_grey"));

        mockMvc.perform(get("/api/games/instance-test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gameId").value("instance-test"))
                .andExpect(jsonPath("$.rulesetState.player.characterName").exists())
                .andExpect(jsonPath("$.world.period").value("morning"))
                .andExpect(httpResult -> assertEquals(3, inventoryCount(mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory"), "food")));
    }

    @Test
    void actionEndpointPersistsUpdatedRulesetStateForResume() throws Exception {
        mockMvc.perform(post("/api/games/action-api-test/initialize")
                        .contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"isekai_grey\",\"engineId\":\"ap\",\"answers\":{\"characterName\":{\"type\":\"text\",\"value\":\"Traveler\"}}}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/games/action-api-test/actions")
                        .contentType(APPLICATION_JSON)
                        .content("{\"expectedRevision\":0,\"type\":\"advance_day\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.world.day").value(2))
                .andExpect(httpResult -> assertEquals(3, inventoryCount(mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory"), "food")));

        mockMvc.perform(get("/api/games/action-api-test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.rulesetState.player.characterName").value("Traveler"))
                .andExpect(httpResult -> assertEquals(3, inventoryCount(mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory"), "food")));
    }

    @Test
    void experienceActionEndpointPersistsLevelUp() throws Exception {
        mockMvc.perform(post("/api/games/xp-api-test/initialize")
                        .contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"isekai_grey\",\"engineId\":\"ap\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/games/xp-api-test/actions")
                        .contentType(APPLICATION_JSON)
                        .content("{\"expectedRevision\":0,\"type\":\"grant_experience\",\"arguments\":[{\"name\":\"amount\",\"type\":\"integer\",\"integer\":100}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.rulesetState.player.level").value(2))
                .andExpect(jsonPath("$.rulesetState.player.xp").value(0))
                .andExpect(jsonPath("$.rulesetState.player.xpToNext").value(200));
    }

    /** 已确认约定独立于历史长度，同时进入提案、正式描写和直执行描写。 */
    @Test
    void gmAgreementsReachBothPromptsAndDirectDescription() throws Exception {
        String id = "agreements-" + UUID.randomUUID();
        openApInTown(id).andExpect(status().isOk());
        GameInstance<?> game = gameRepository.load(id).orElseThrow();
        Correction rule = new Correction(UUID.randomUUID(), 1, Kind.RULE, null, null, "", "只写外在动作", null);
        ApState player = (ApState) game.rulesetState();
        ApItem weapon = new ApItem("试用短刀", "weapon", "1d4", 1);
        ApState prepared = player.withPlayer(player.player().withInventory(player.player().inventory().add(weapon)));
        gameRepository.saveCorrection(game.withProgress(game.worldState().withRevision(1), prepared), rule);
        narrativeApplication.narrate(id, 1, "我在原地听。", "zh-CN");
        String choice = mockMvc.perform(get("/api/games/{gameId}", id)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String action = "equip_item:" + weapon.id();
        assertTrue(mapper.readTree(choice).path("actionChoices").valueStream()
                .anyMatch(item -> action.equals(item.path("id").asText())));
        narrativeApplication.choose(id, 2, action, "zh-CN", List.of());
        ArgumentCaptor<NarrativePrompt> prompts = ArgumentCaptor.forClass(NarrativePrompt.class);
        verify(narrativeProvider, times(3)).respond(prompts.capture());
        for (NarrativePrompt prompt : prompts.getAllValues()) {
            assertEquals(List.of(rule.after()), prompt.snapshot().agreements());
            assertTrue(prompt.history().stream().noneMatch(message -> message.text().contains(rule.after())));
        }
    }

    /** 验证 AI 创作后按实例 ID 读取模板，结算伤害、治疗和防御。 */
    @Test
    void apNarrationLearnsAndCastsBoundAbilityInstances() throws Exception {
        String gameId = "ap-bound-abilities";
        openApInTown(gameId)
                .andExpect(jsonPath("$.rulesetState.player.hpMax").value(34))
                .andExpect(jsonPath("$.rulesetState.player.uniqueTalent.type").value("fog_listener"));

        performAction(gameId, 0, "create_skill", Map.of("abilityId", "custom_strike", "name", "雾刃", "template_id", "missing"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.error").value(containsString("未知 AP 能力模板")));
        performAction(gameId, 0, "create_skill", Map.of("abilityId", "custom_strike", "name", "雾刃", "template_id", "npc_guide"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.error").value(containsString("模板类别")));

        ActionIntent created = new ActionIntent("create_skill", "", List.of(
                new ActionIntent.Argument("abilityId", new InitializationValue.Text("custom_strike")),
                new ActionIntent.Argument("name", new InitializationValue.Text("雾刃")),
                new ActionIntent.Argument("template_id", new InitializationValue.Text("skill_single_target_strike"))));
        when(narrativeProvider.respond(any())).thenReturn(
                new NarrativeResponse("你试着领会这一式。", created, List.of("继续前进")),
                new NarrativeResponse("你已经学会雾刃。", null, List.of("继续前进")));
        mockMvc.perform(post("/api/games/{gameId}/narration", gameId).contentType(APPLICATION_JSON)
                        .content("{\"expectedRevision\":0,\"playerInput\":\"领会雾刃\",\"locale\":\"zh-CN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.narration").value("你已经学会雾刃。"))
                .andExpect(jsonPath("$.game.revision").value(1))
                .andExpect(jsonPath("$.game.rulesetState.player.skills[0].templateId").value("skill_single_target_strike"))
                .andExpect(jsonPath("$.confirmedEvents[0].target").value("custom_strike"));
        ArgumentCaptor<NarrativePrompt> prompts = ArgumentCaptor.forClass(NarrativePrompt.class);
        verify(narrativeProvider, times(2)).respond(prompts.capture());
        assertEquals("custom_strike", prompts.getValue().snapshot().confirmedEvents().getFirst().target());
        assertTrue(prompts.getValue().systemInstruction().contains("描写本轮已经发生的结果"));

        performAction(gameId, 1, "create_skill", Map.of("abilityId", "custom_guard", "name", "架盾", "template_id", "skill_guard"))
                .andExpect(status().isOk());
        performAction(gameId, 2, "create_skill", Map.of("abilityId", "custom_heal", "name", "回春", "template_id", "spell_self_heal"))
                .andExpect(status().isOk());
        assertRejected(gameId, 3, "start_battle", Map.of(), "缺少遭遇怪物素材标识");
        assertRejected(gameId, 3, "start_battle", Map.of("monsterId", "missing"), "找不到怪物素材");
        performAction(gameId, 3, "start_battle", Map.of("monsterId", "high")).andExpect(status().isOk())
                .andExpect(jsonPath("$.world.currentRegion").value("town"))
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[1].monsterType").value("high"))
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[1].hp").value(12))
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[1].power").value(4));

        assertRejected(gameId, 4, "use_skill", Map.of("abilityId", "skill_single_target_strike", "targetId", "enemy-1"), "未学习能力");
        assertRejected(gameId, 4, "cast_spell", Map.of("abilityId", "custom_strike", "targetId", "enemy-1"), "类别不符");
        assertRejected(gameId, 4, "use_skill", Map.of("abilityId", "custom_strike", "targetId", "player"), "无效的战斗目标");
        assertRejected(gameId, 4, "use_skill", Map.of("abilityId", "custom_strike", "targetId", "missing"), "无效的战斗目标");
        assertRejected(gameId, 4, "cast_spell", Map.of("abilityId", "custom_heal", "targetId", "enemy-1"), "只能以自身为目标");

        performAction(gameId, 4, "use_skill", Map.of("abilityId", "custom_strike", "targetId", "enemy-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[0].currentAp").value(6))
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[1].hp").value(7))
                .andExpect(jsonPath("$.confirmedEvents[0].amount").value(5))
                .andExpect(jsonPath("$.rulesetState.player.hpCurrent").value(33))
                .andExpect(jsonPath("$.rulesetState.systems.battle.log[1].action").value("ATTACK"))
                .andExpect(jsonPath("$.confirmedEvents[2].subject").value("enemy-1"))
                .andExpect(jsonPath("$.confirmedEvents[2].target").value("player"))
                .andExpect(jsonPath("$.confirmedEvents[2].amount").value(1));
        performAction(gameId, 5, "cast_spell", Map.of("abilityId", "custom_heal")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.player.hpCurrent").value(33))
                .andExpect(jsonPath("$.rulesetState.player.spCurrent").value(7))
                .andExpect(jsonPath("$.confirmedEvents[0].amount").value(1));
        performAction(gameId, 6, "use_skill", Map.of("abilityId", "custom_guard")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[0].guard").value(3));
        performAction(gameId, 7, "defend", Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[0].currentAp").value(0))
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[0].guard").value(2));
        mockMvc.perform(get("/api/games/{gameId}", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(8))
                .andExpect(jsonPath("$.rulesetState.systems.battle.log.length()").value(8))
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[1].hp").value(7));
    }

    /** 验证模板绑定的 NPC、道具、任务和事件按 AP 规则结算。 */
    @Test
    void apResolvesRegisteredNpcItemsQuestsAndSupplies() throws Exception {
        String gameId = "ap-material-effects";
        openApInTown(gameId);
        performAction(gameId, 0, "learn_ability", Map.of("abilityId", "skill_offense")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.player.skills[0].templateId").value("skill_single_target_strike"));
        performAction(gameId, 1, "register_npc", Map.of("npcId", "guide", "npcType", "merchant", "name", "向导"))
                .andExpect(status().isOk());
        performAction(gameId, 2, "talk_npc", Map.of("npcId", "guide")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.npcs[0].interactions[0].day").value(1))
                .andExpect(jsonPath("$.confirmedEvents[0].target").value("guide"));
        performAction(gameId, 3, "offer_quest", Map.of("questId", "caravan_job", "questTemplateId", "lost_caravan",
                        "questGiverNpcId", "guide", "questGoal", "查明商队的下落"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.questLog[0].reward.experience").value(10))
                .andExpect(jsonPath("$.rulesetState.systems.questLog[0].reward.completion[0].count").value(5));
        performAction(gameId, 4, "accept_quest", Map.of("questId", "caravan_job")).andExpect(status().isOk());
        assertRejected(gameId, 5, "complete_quest", Map.of("questId", "caravan_job", "npcId", "guide"), "GM 的叙事提案");
        NarrativeResponse declined = new NarrativeResponse("向导请你再问问幸存者。", null, List.of("去找幸存者"));
        NarrativeResponse accepted = new NarrativeResponse("向导核对了你的汇报。", new ActionIntent("complete_quest", "",
                List.of(new ActionIntent.Argument("questId", new InitializationValue.Text("caravan_job")),
                        new ActionIntent.Argument("npcId", new InitializationValue.Text("guide")))), List.of("听向导回应"));
        when(narrativeProvider.respond(any())).thenReturn(declined, declined, accepted)
                .thenThrow(NarrativeProviderException.invalidOutput("描写失败", null));
        mockMvc.perform(post("/api/games/{gameId}/narration", gameId).contentType(APPLICATION_JSON)
                        .content("{\"expectedRevision\":5,\"playerInput\":\"我只找到了车辙。\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.game.rulesetState.systems.questLog[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.game.rulesetState.player.xp").value(0))
                .andExpect(httpResult -> assertEquals(15, inventoryCount(mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/game/rulesetState/player/inventory"), "currency")));
        UUID turnId = UUID.randomUUID();
        Map<String, Object> handIn = Map.of("expectedRevision", 6, "playerInput", "我找到了幸存者，来向向导汇报。");
        List<JsonNode> handInEvents = stream(mockMvc, gameId, turnId, handIn);
        JsonNode receipt = handInEvents.getLast().path("result");
        assertTrue(receipt.path("receiptOnly").asBoolean());
        assertEquals("quest_completed", receipt.at("/confirmedEvents/0/type").asText());
        assertEquals("COMPLETED", receipt.at("/game/rulesetState/systems/questLog/0/status").asText());
        assertEquals(10, receipt.at("/game/rulesetState/player/xp").asInt());
        assertEquals(20, receipt.at("/game/rulesetState/player/inventory/0/count").asInt());
        assertEquals(receipt.path("confirmedEvents"),
                stream(mockMvc, gameId, turnId, handIn).getLast().at("/result/confirmedEvents"));
        mockMvc.perform(get("/api/games/{gameId}", gameId))
                .andExpect(jsonPath("$.revision").value(7))
                .andExpect(httpResult -> assertEquals(20, inventoryCount(mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory"), "currency")));
        performAction(gameId, 7, "supply_event", Map.of("eventId", "caravan_arrival")).andExpect(status().isOk())
                .andExpect(httpResult -> assertEquals(4, inventoryCount(mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory"), "food")))
                .andExpect(jsonPath("$.confirmedEvents[0].amount").value(1));
        performAction(gameId, 8, "acquire_item", Map.of("itemName", "山草药剂", "itemCategory", "herbal_draught", "itemTier", "common"))
                .andExpect(status().isOk())
                .andExpect(httpResult -> assertTrue(mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory").valueStream().anyMatch(item -> item.path("effects").path("hpRecovery").asInt() == 5)));
        performAction(gameId, 9, "start_battle", Map.of("monsterId", "low")).andExpect(status().isOk());
        for (int revision = 10; revision < 16; revision++) {
            performAction(gameId, revision, "narrative_battle_action", Map.of()).andExpect(status().isOk());
        }
        performAction(gameId, 16, "use_item", Map.of("itemId", ((ApState) gameRepository.load(gameId).orElseThrow().rulesetState()).inventory().stream().filter(item -> item.name().equals("山草药剂")).findFirst().orElseThrow().id())).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.player.hpCurrent").value(33))
                .andExpect(jsonPath("$.rulesetState.player.inventory.length()").value(5))
                .andExpect(jsonPath("$.confirmedEvents[0].amount").value(4));
    }

    /** 验证报价必须由玩家确认，描写失败和重连不会重复成交，回溯可恢复双方资产。 */
    @Test
    void mockedGmExchangesWithNpcInventory() throws Exception {
        String gameId = "ap-npc-exchange-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "register_npc", Map.of("npcId", "horn", "npcType", "merchant", "name", "霍恩"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.npcs[0].mood").doesNotExist());
        assertRejected(gameId, 1, "exchange_with_npc", Map.of("npcId", "horn", "giveCopper", "2"), "GM 的叙事提案");
        GameInstance<?> beforeOffer = gameRepository.load(gameId).orElseThrow();
        JsonNode proposal = proposeExchange(gameId, 1, List.of(
                new ActionIntent.Argument("give", new InitializationValue.ListValue(mapper.valueToTree(List.of(Map.of("itemId", ((ApState) beforeOffer.rulesetState()).inventory().getFirst().id(), "count", 2))))),
                new ActionIntent.Argument("receive", new InitializationValue.ListValue(mapper.valueToTree(List.of(Map.of("name", "山草药剂", "type", "consumable", "count", 1, "effects", Map.of("hpRecovery", 5))))))));
        String confirmId = proposal.at("/game/actionChoices/0/id").asText();
        String cancelId = proposal.at("/game/actionChoices/1/id").asText();
        assertEquals("npc_exchange_proposed", proposal.at("/confirmedEvents/0/type").asText());
        assertEquals("与霍恩交易", proposal.at("/game/actionChoices/0/confirmation/title").asText());
        assertEquals("「铜币」×2，背包 15→13", proposal.at("/game/actionChoices/0/confirmation/details/0/value").asText());
        assertTrue(proposal.at("/game/actionChoices/0/confirmation/details/1/value").asText().startsWith("「山草药剂」×1"));
        assertEquals(cancelId, proposal.at("/game/actionChoices/0/confirmation/cancelChoiceId").asText());
        assertEquals(15, proposal.at("/game/rulesetState/player/inventory/0/count").asInt());
        assertFalse(mapper.valueToTree(gameRepository.load(gameId).orElseThrow().rulesetState()).at("/systems/npcs/0").has("inventory"));
        mockMvc.perform(get("/api/games/{gameId}", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.actionChoices[0].id").value(confirmId));
        performAction(gameId, 2, "confirm_npc_exchange", Map.of()).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PENDING_CONFIRMATION"));
        performAction(gameId, 2, "rest", Map.of()).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PENDING_CONFIRMATION"));
        assertEquals("PENDING_CONFIRMATION", stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 2, "playerInput", "我继续前进")).getLast().path("code").asText());
        assertEquals("INVALID_REQUEST", stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 2, "choiceId", "unknown")).getLast().path("code").asText());
        assertEquals("REVISION_MISMATCH", stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 1, "choiceId", confirmId)).getLast().path("code").asText());
        verify(narrativeProvider, times(2)).respond(any());

        when(narrativeProvider.respond(any())).thenThrow(NarrativeProviderException.invalidOutput("成交后描写失败", null));
        UUID turnId = UUID.randomUUID();
        Map<String, Object> confirmation = Map.of("expectedRevision", 2, "choiceId", confirmId, "playerInput", "确认交易");
        List<JsonNode> events = stream(mockMvc, gameId, turnId, confirmation);
        assertEquals(List.of("started", "committed"), eventTypes(events.subList(0, 2)));
        JsonNode result = events.getLast().path("result");
        assertTrue(result.path("receiptOnly").asBoolean());
        assertEquals("npc_exchange", result.at("/confirmedEvents/0/type").asText());
        assertEquals(3, result.at("/game/revision").asInt());
        assertEquals(13, result.at("/game/rulesetState/player/inventory/0/count").asInt());
        assertFalse(mapper.valueToTree(gameRepository.load(gameId).orElseThrow().rulesetState()).at("/systems/npcs/0").has("inventory"));
        assertFalse(mapper.valueToTree(gameRepository.load(gameId).orElseThrow().rulesetState()).at("/systems/npcs/0").has("inventory"));
        assertTrue(result.at("/game/rulesetState/player/inventory").valueStream().anyMatch(item -> item.path("name").asText().equals("山草药剂")));
        assertFalse(result.at("/game/actionChoices").valueStream().anyMatch(c -> c.path("id").asText().startsWith("confirm_npc_exchange")));
        MockMvc fresh = MockMvcBuilders.standaloneSetup(new NarrationStreamController(narrativeApplication)).build();
        assertEquals(result.path("confirmedEvents"), stream(fresh, gameId, turnId, confirmation).getLast().at("/result/confirmedEvents"));
        assertEquals("INVALID_REQUEST", stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 3, "choiceId", confirmId)).getLast().path("code").asText());
        mockMvc.perform(get("/api/games/{gameId}", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(3))
                .andExpect(jsonPath("$.history.turns[1].confirmedEvents[0].details.stage.value").value("completed"))
                .andExpect(jsonPath("$.history.turns[1].confirmedEvents[0].details.give.value[0].beforeCount").value(15))
                .andExpect(jsonPath("$.history.turns[1].confirmedEvents[0].details.give.value[0].afterCount").value(13))
                .andExpect(httpResult -> assertEquals(13, inventoryCount(mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory"), "currency")));
        UUID offerTurn = gameRepository.history(gameId).turns().getFirst().input().id();
        requestRewind(gameId, offerTurn, 3).andExpect(status().isOk())
                .andExpect(jsonPath("$.game.actionChoices[?(@.id =~ /confirm_npc_exchange.*/)]").isEmpty())
                .andExpect(jsonPath("$.game.history.turns").isEmpty());
        assertEquals(beforeOffer.withRevision(4), gameRepository.load(gameId).orElseThrow());
    }

    /** 确认交换提交失败时保留原资产和固定方案，不开始成交描写。 */
    @Test
    void exchangePersistenceFailureDoesNotDeliverAssets() throws Exception {
        String gameId = "exchange-write-failure-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "register_npc", Map.of("npcId", "horn", "npcType", "merchant", "name", "霍恩"));
        ApState state = (ApState) gameRepository.load(gameId).orElseThrow().rulesetState();
        String potionId = state.inventory().stream().filter(item -> item.name().equals("基础药水")).findFirst().orElseThrow().id();
        JsonNode proposal = proposeExchange(gameId, 1, List.of(
                new ActionIntent.Argument("give", new InitializationValue.ListValue(mapper.valueToTree(List.of(Map.of("itemId", potionId, "count", 1))))),
                new ActionIntent.Argument("receive", new InitializationValue.ListValue(mapper.createArrayNode()))));
        GameInstance<?> before = gameRepository.load(gameId).orElseThrow();
        doThrow(new IllegalStateException("模拟磁盘写入失败")).when(gameRepository).saveTurn(any(), any(), any());
        List<JsonNode> events = stream(mockMvc, gameId, UUID.randomUUID(), Map.of("expectedRevision", 2,
                "choiceId", proposal.at("/game/actionChoices/0/id").asText()));
        assertEquals("failed", events.getLast().path("type").asText());
        assertFalse(eventTypes(events).contains("committed"));
        assertEquals(before, gameRepository.load(gameId).orElseThrow());
        verify(narrativeProvider, times(2)).respond(any());
    }

    /** 验证取消后恢复正常输入，单向收礼也由玩家确认。 */
    @Test
    void mockedGmTradeCanBeCancelledAndReceiveOnlyTradeStillRequiresConfirmation() throws Exception {
        String gameId = "ap-npc-cancel-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "register_npc", Map.of("npcId", "horn", "npcType", "merchant", "name", "霍恩"))
                .andExpect(status().isOk());
        List<ActionIntent.Argument> gift = List.of(new ActionIntent.Argument("give", new InitializationValue.ListValue(mapper.createArrayNode())), new ActionIntent.Argument("receive", new InitializationValue.ListValue(mapper.valueToTree(List.of(Map.of("name", "铜币", "type", "currency", "count", 2, "effects", Map.of()))))));
        JsonNode proposal = proposeExchange(gameId, 1, gift);
        assertEquals("无", proposal.at("/game/actionChoices/0/confirmation/details/0/value").asText());
        String cancel = proposal.at("/game/actionChoices/1/id").asText();
        JsonNode cancelled = stream(mockMvc, gameId, UUID.randomUUID(), Map.of("expectedRevision", 2, "choiceId", cancel))
                .getLast().path("result");
        assertEquals("npc_exchange_cancelled", cancelled.at("/confirmedEvents/0/type").asText());
        assertEquals(15, cancelled.at("/game/rulesetState/player/inventory/0/count").asInt());
        assertFalse(mapper.valueToTree(gameRepository.load(gameId).orElseThrow().rulesetState()).at("/systems/npcs/0").has("inventory"));
        assertFalse(cancelled.at("/game/actionChoices").valueStream().anyMatch(c -> c.path("id").asText().startsWith("confirm_npc_exchange")));

        JsonNode newProposal = proposeExchange(gameId, 3, gift);
        String confirm = newProposal.at("/game/actionChoices/0/id").asText();
        assertFalse(proposal.at("/game/actionChoices/0/id").asText().equals(confirm));
        JsonNode received = stream(mockMvc, gameId, UUID.randomUUID(), Map.of("expectedRevision", 4, "choiceId", confirm))
                .getLast().path("result");
        assertEquals("npc_exchange", received.at("/confirmedEvents/0/type").asText());
        assertEquals(17, received.at("/game/rulesetState/player/inventory/0/count").asInt());
        assertFalse(mapper.valueToTree(gameRepository.load(gameId).orElseThrow().rulesetState()).at("/systems/npcs/0").has("inventory"));
    }

    /** 用模型桩登记一份由霍恩接受的交换方案。
     * @param gameId 当前游戏存档标识
     * @param revision 准备登记方案时的存档修订号
     * @param assets 玩家交付和接收的参数
     */
    private JsonNode proposeExchange(String gameId, int revision, List<ActionIntent.Argument> assets) throws Exception {
        List<ActionIntent.Argument> arguments = new ArrayList<>(assets);
        arguments.add(new ActionIntent.Argument("npcId", new InitializationValue.Text("horn")));
        ActionIntent exchange = new ActionIntent("exchange_with_npc", "", arguments);
        when(narrativeProvider.respond(any())).thenReturn(
                new NarrativeResponse("霍恩同意这些条件。", exchange, List.of("查看交易条件")),
                new NarrativeResponse("霍恩在柜台旁等你。", null, List.of("看看周围")));
        List<JsonNode> events = stream(mockMvc, gameId, UUID.randomUUID(), Map.of("expectedRevision", revision, "playerInput", "和霍恩谈交易"));
        assertEquals(List.of("started", "committed", "complete"), eventTypes(events));
        return events.getLast().path("result");
    }

    /** 验证批量登记原子提交，存档恢复后也能通过服务端标识直接接取。 */
    @Test
    void questChoicesAreAvailableOnlyAfterConfirmedPublication() throws Exception {
        String gameId = "ap-quest-choices-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "register_npc", Map.of("npcId", "clerk", "npcType", "merchant", "name", "记录员"))
                .andExpect(status().isOk());
        assertRejected(gameId, 1, "offer_quests", Map.of(
                "questId1", "guard_job", "questTemplateId1", "lost_caravan", "questGiverNpcId1", "clerk", "questGoal1", "守卫南坡",
                "questId2", "broken_job", "questTemplateId2", "lost_caravan", "questGiverNpcId2", "unknown", "questGoal2", "巡视边界"), "委托人未登记");
        mockMvc.perform(get("/api/games/{gameId}", gameId))
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.rulesetState.systems.questLog").isEmpty())
                .andExpect(jsonPath("$.actionChoices[?(@.id =~ /accept_quest:.*/)]").isEmpty());

        List<ActionIntent.Argument> offers = Map.of(
                "questId1", "guard_job", "questTemplateId1", "lost_caravan", "questTitle1", "南坡护卫",
                "questGiverNpcId1", "clerk", "questGoal1", "守卫南坡",
                "questId2", "night_watch", "questTemplateId2", "lost_caravan", "questTitle2", "服役巡夜",
                "questGiverNpcId2", "clerk", "questGoal2", "在夜间巡逻")
                .entrySet().stream()
                .map(entry -> new ActionIntent.Argument(entry.getKey(), new InitializationValue.Text(entry.getValue())))
                .toList();
        NarrativeResponse proposal = new NarrativeResponse("记录员拿出两张委托。", new ActionIntent("offer_quests", "", offers),
                List.of("问问详情"));
        NarrativeResponse description = new NarrativeResponse("记录员把委托贴上墙。", null, List.of("问问详情"));
        when(narrativeProvider.respond(any())).thenReturn(proposal, description);
        mockMvc.perform(post("/api/games/{gameId}/narration", gameId).contentType(APPLICATION_JSON)
                        .content("{\"expectedRevision\":1,\"playerInput\":\"看看委托板\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.game.revision").value(2))
                .andExpect(jsonPath("$.game.actionChoices[1].id").value("accept_quest:night_watch"))
                .andExpect(jsonPath("$.confirmedEvents.length()").value(2));
        mockMvc.perform(get("/api/games/{gameId}", gameId))
                .andExpect(jsonPath("$.actionChoices[1].label").value("接取「服役巡夜」"));

        String choose = "{\"expectedRevision\":2,\"choiceId\":\"accept_quest:night_watch\",\"playerInput\":\"查看委托板\"}";
        mockMvc.perform(post("/api/games/{gameId}/narration", gameId).contentType(APPLICATION_JSON).content(choose))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.game.revision").value(3))
                .andExpect(jsonPath("$.game.rulesetState.systems.questLog[1].status").value("ACTIVE"))
                .andExpect(httpResult -> assertEquals(1, mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/game/actionChoices").valueStream().filter(choice -> choice.path("id").asText().startsWith("accept_quest:")).count()))
                .andExpect(jsonPath("$.confirmedEvents[0].type").value("quest_accepted"));
        mockMvc.perform(post("/api/games/{gameId}/narration", gameId).contentType(APPLICATION_JSON).content(choose))
                .andExpect(status().isConflict());
        ArgumentCaptor<NarrativePrompt> prompts = ArgumentCaptor.forClass(NarrativePrompt.class);
        verify(narrativeProvider, times(3)).respond(prompts.capture());
        assertEquals("接取「服役巡夜」", prompts.getAllValues().getLast().userInput());
    }

    /** 验证玩家一次接取未登记委托，描写重试与重连都沿用已提交的结果。 */
    @Test
    void streamedQuestOfferAndAcceptanceCommitsTogetherBeforeDescription() throws Exception {
        String gameId = "ap-quest-offer-accept-" + UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "register_npc", Map.of("npcId", "clerk", "npcType", "merchant", "name", "记录员"))
                .andExpect(status().isOk());
        Map<String, String> fields = Map.of("questId", "watch_job", "questTemplateId", "lost_caravan",
                "questGiverNpcId", "clerk", "questTitle", "哨站委托", "questGoal", "调查哨站");
        assertRejected(gameId, 1, "offer_and_accept_quest", fields, "须由 GM 的叙事提案发起");
        List<ActionIntent.Argument> arguments = fields.entrySet().stream()
                .map(entry -> new ActionIntent.Argument(entry.getKey(), new InitializationValue.Text(entry.getValue())))
                .toList();
        NarrativeResponse proposal = new NarrativeResponse("你请记录员办理接取。",
                new ActionIntent("offer_and_accept_quest", "", arguments), List.of("查看委托"));
        NarrativeResponse description = new NarrativeResponse("记录员把办好的委托单递给你。", null, List.of("打听路线"));
        when(narrativeProvider.respond(any())).thenReturn(proposal)
                .thenThrow(NarrativeProviderException.invalidOutput("描写失败", null))
                .thenReturn(description);

        Map<String, Object> input = Map.of("expectedRevision", 1, "playerInput", "接下哨站委托", "history",
                List.of(Map.of("role", "gm", "text", "记录员请你接下调查哨站的委托。")));
        List<JsonNode> events = stream(mockMvc, gameId, turnId, input);
        assertEquals(List.of("started", "committed", "attempt_failed", "complete"), eventTypes(events));
        JsonNode committed = events.get(1).path("result");
        assertEquals(2, committed.at("/game/revision").asInt());
        assertEquals(1, committed.at("/game/rulesetState/systems/questLog").size());
        assertEquals("ACTIVE", committed.at("/game/rulesetState/systems/questLog/0/status").asText());
        assertEquals("quest_offered", committed.at("/confirmedEvents/0/type").asText());
        assertEquals("quest_accepted", committed.at("/confirmedEvents/1/type").asText());
        assertEquals("watch_job", committed.at("/confirmedEvents/1/target").asText());
        assertEquals(description.narration(), events.getLast().at("/result/narration").asText());

        MockMvc reconnected = MockMvcBuilders.standaloneSetup(new NarrationStreamController(narrativeApplication)).build();
        assertEquals(List.of("started", "complete"), eventTypes(stream(reconnected, gameId, turnId, input)));
        mockMvc.perform(get("/api/games/{gameId}", gameId))
                .andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.rulesetState.systems.questLog[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.actionChoices[?(@.id =~ /accept_quest:.*/)]").isEmpty());

        ArgumentCaptor<NarrativePrompt> prompts = ArgumentCaptor.forClass(NarrativePrompt.class);
        verify(narrativeProvider, times(3)).respond(prompts.capture());
        List<NarrativePrompt> calls = prompts.getAllValues();
        assertTrue(calls.getFirst().systemInstruction().contains("offer_and_accept_quest"));
        assertEquals(List.of("quest_offered", "quest_accepted"),
                calls.get(1).snapshot().confirmedEvents().stream().map(NarrativeSnapshot.ConfirmedEvent::type).toList());
        assertEquals(calls.get(1).snapshot(), calls.get(2).snapshot());
    }

    /** 验证纯叙事世界在直接动作和模型提案两条路径都明确拒绝引擎动作。 */
    @Test
    void storyGameRejectsEngineActionsFromBothEntryPoints() throws Exception {
        String gameId = "story-rejects-engine-actions";
        mockMvc.perform(post("/api/games/{gameId}/initialize", gameId).contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"cinder_continent\"}"))
                .andExpect(status().isOk());
        performAction(gameId, 0, "rest", Map.of()).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ENGINE_REQUIRED"));
        performAction(gameId, 0, "exchange_with_npc", Map.of("npcId", "horn", "giveCopper", "2"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ENGINE_REQUIRED"));
        when(narrativeProvider.respond(any())).thenReturn(
                new NarrativeResponse("你想休息。", new ActionIntent("rest", "", List.of()), List.of("稍作停留")));
        mockMvc.perform(post("/api/games/{gameId}/narration", gameId).contentType(APPLICATION_JSON)
                        .content("{\"expectedRevision\":0,\"playerInput\":\"休息\",\"locale\":\"zh-CN\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ENGINE_REQUIRED"));
        mockMvc.perform(get("/api/games/{gameId}", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(0))
                .andExpect(jsonPath("$.actionChoices[?(@.id =~ /accept_quest:.*/)]").isEmpty());
    }

    /** 验证到期事件只保存事实，AP 按素材结算补给且只执行一次。 */
    @Test
    void apResolvesDeadlineFactsThroughRegisteredEventRules() throws Exception {
        String gameId = "ap-world-facts";
        openApInTown(gameId).andExpect(jsonPath("$.world.threatLevel").doesNotExist());
        performAction(gameId, 0, "register_npc", Map.of("npcId", "guide", "npcType", "merchant", "name", "向导"))
                .andExpect(status().isOk());
        scheduleDeadline(gameId, 1, "delivery", "caravan_arrival");
        performAction(gameId, 2, "advance_day", Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.world.day").value(2))
                .andExpect(jsonPath("$.world.worldEvents.length()").value(1))
                .andExpect(jsonPath("$.world.worldEvents[0].materialId").value("caravan_arrival"))
                .andExpect(jsonPath("$.world.worldEvents[0].effects").doesNotExist())
                .andExpect(httpResult -> assertEquals(4, inventoryCount(mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory"), "food")))
                .andExpect(jsonPath("$.rulesetState.systems.hungerLevel").value(2))
                .andExpect(jsonPath("$.rulesetState.systems.threatDays").doesNotExist())
                .andExpect(jsonPath("$.rulesetState.systems.threatStage").doesNotExist())
                .andExpect(jsonPath("$.rulesetState.threatInterval").doesNotExist())
                .andExpect(jsonPath("$.confirmedEvents[3].type").value("supply_event"));

        performAction(gameId, 3, "advance_day", Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.world.worldEvents.length()").value(1))
                .andExpect(httpResult -> assertEquals(4, inventoryCount(mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory"), "food")));
    }

    /** 用模型桩验证时间文字隔离、按难度漏餐与lv2零AP休息；不替代真实GM语义验收。 */
    @Test
    void apManualMealsAndHungerRestThroughNarration() throws Exception {
        String gameId = "ap-manual-meals-" + UUID.randomUUID();
        openApInTown(gameId)
                .andExpect(jsonPath("$.world.period").value("morning"))
                .andExpect(jsonPath("$.rulesetState.systems.hungerLevel").value(0))
                .andExpect(result -> assertEquals(3, inventoryCount(mapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory"), "food")));
        NarrativeResponse confirmed = new NarrativeResponse("行动已经结算。", null, List.of("查看状态"));
        when(narrativeProvider.respond(any()))
                .thenReturn(new NarrativeResponse("你望向林道。", null, List.of("查看状态"), Map.of("time", new InitializationValue.Text("深夜"))))
                .thenReturn(confirmed)
                .thenReturn(new NarrativeResponse("你继续赶路。", new ActionIntent("advance_time", "", List.of()), List.of("继续行动")))
                .thenReturn(confirmed);
        JsonNode unchanged = stream(mockMvc, gameId, UUID.randomUUID(), "看看天色").getLast().path("result");
        assertEquals("morning", unchanged.at("/game/world/period").asText());
        JsonNode afternoon = stream(mockMvc, gameId, UUID.randomUUID(), Map.of("expectedRevision", 1, "playerInput", "走到下午")).getLast().path("result");
        assertEquals("afternoon", afternoon.at("/game/world/period").asText());
        assertEquals(0, afternoon.at("/game/rulesetState/systems/hungerLevel").asInt());
        assertEquals(0, afternoon.path("confirmedEvents").size());
        performAction(gameId, 2, "advance_time", Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.hungerLevel").value(1));
        performAction(gameId, 3, "advance_time", Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.hungerLevel").value(2))
                .andExpect(result -> assertEquals(3, inventoryCount(mapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory"), "food")));
        assertRejected(gameId, 4, "consume_ration", Map.of(), "Unsupported AP intent");
        performAction(gameId, 4, "start_battle", Map.of("monsterId", "greyback_wolf")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[0].maxAp").value(4));
        assertRejected(gameId, 5, "advance_time", Map.of(), "战斗中");
        performAction(gameId, 5, "attack", Map.of("targetId", "enemy-1")).andExpect(status().isOk());
        performAction(gameId, 6, "defend", Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[0].currentAp").value(0))
                .andExpect(jsonPath("$.actionChoices[?(@.id == 'wait')]").isEmpty());
        JsonNode rested = stream(mockMvc, gameId, UUID.randomUUID(), Map.of("expectedRevision", 7, "choiceId", "battle_rest")).getLast().path("result");
        assertEquals(8, rested.at("/game/revision").asInt());
        assertEquals(3, rested.at("/game/rulesetState/systems/battle/combatants/0/currentAp").asInt());
        assertEquals("battle_rest", rested.at("/confirmedEvents/0/type").asText());
    }

    /** 验证开场只初始化未吃餐段，模型收到完整食品且重复确认不重复登记。 */
    @Test
    void apOpeningReceivesSettledMorningBeforeWritingNarration() {
        GameInitializationFlow.StartedSession session = initialization.start(new GameSelection("cinder_continent", "ap"));
        GameInitializationFlow.CheckedForm form = initialization.validate(session.id(),
                Map.of("characterName", "岚", "age", 20, "gender", "未指定"),
                Map.of("archetype", "swordsman", "difficulty", "adventure"));
        NarrativeApplicationService.NarratedTurn opening = initialization.confirm(session.id(), form.version());
        assertEquals("morning", opening.instance().worldState().period().id());
        assertEquals(3, ((ApState) opening.instance().rulesetState()).player().inventory().foodCount());
        assertTrue(opening.confirmedEvents().isEmpty());
        assertEquals(opening, initialization.confirm(session.id(), form.version()));
        ArgumentCaptor<NarrativePrompt> prompt = ArgumentCaptor.forClass(NarrativePrompt.class);
        verify(narrativeProvider, times(2)).respond(prompt.capture());
        assertEquals("上午", prompt.getValue().snapshot().world().time());
        assertTrue(prompt.getValue().snapshot().confirmedEvents().isEmpty());
    }

    /** 验证真实协议解析失败后纠正开场，且错误放置的场景不会参与世界更新。 */
    @Test
    void openingRetriesInvalidModelJsonBeforeSaving() throws Exception {
        String modelUrl = "https://model.test";
        RestClient.Builder builder = RestClient.builder().baseUrl(modelUrl);
        MockRestServiceServer upstream = MockRestServiceServer.bindTo(builder).build();
        upstream.expect(requestTo(modelUrl + "/chat/completions")).andRespond(withSuccess(openingModelReply("""
                {"narration":"你来到镇口。","action":null,"options":["进镇看看"],
                 "updates":{"location":"长灯镇","region":"北境","scene":{"type":"town","description":"雨中的石街"}}}
                """), APPLICATION_JSON));
        upstream.expect(requestTo(modelUrl + "/chat/completions")).andRespond(withSuccess(openingModelReply("""
                {"narration":"你来到镇口。","action":null,"options":["进镇看看"],
                 "updates":{"location":{"type":"text","value":"长灯镇"},"region":{"type":"text","value":"北境"},
                            "scene":{"type":"town","description":"雨中的石街"}}}
                """), APPLICATION_JSON));
        upstream.expect(requestTo(modelUrl + "/chat/completions")).andRespond(withSuccess(openingModelReply("""
                {"narration":"你来到长灯镇。","action":null,"options":["进镇看看"],"updates":{},
                 "scene":{"type":"town","name":"长灯镇","description":"雨中的石街"}}
                """), APPLICATION_JSON));
        OpenAiCompatibleNarrativeProvider wireProvider = new OpenAiCompatibleNarrativeProvider(builder.build(), mapper, "test-opening");
        when(narrativeProvider.respond(any())).thenAnswer(call -> wireProvider.respond(call.getArgument(0)));
        GameInitializationFlow.StartedSession session = initialization.start(new GameSelection("cinder_continent", null));
        GameInitializationFlow.CheckedForm form = initialization.validate(session.id(),
                Map.of("characterName", "岚", "age", 20, "gender", "未指定"), Map.of());

        MvcResult opened = mockMvc.perform(post("/api/initialization/sessions/{id}/finalize/stream", session.id())
                        .accept("text/event-stream").contentType(APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("version", form.version()))))
                .andExpect(request().asyncStarted()).andReturn();
        List<JsonNode> events = readSse(mockMvc, opened);
        assertTrue(events.stream().anyMatch(event -> event.at("/progress/failed").asBoolean()
                && event.at("/progress/attempt").asInt() == 1));
        JsonNode complete = events.getLast();
        assertEquals("complete", complete.path("type").asText());
        assertEquals("长灯镇", complete.at("/result/game/world/location").asText());
        assertEquals("北境", complete.at("/result/game/world/currentRegion").asText());
        String gameId = complete.at("/result/game/gameId").asText();
        mockMvc.perform(get("/api/games/{gameId}/scene-background", gameId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sceneType").value("town"));
        ArgumentCaptor<NarrativePrompt> prompts = ArgumentCaptor.forClass(NarrativePrompt.class);
        verify(narrativeProvider, times(3)).respond(prompts.capture());
        assertEquals(prompts.getAllValues().getFirst().snapshot(), prompts.getAllValues().get(1).snapshot());
        assertTrue(prompts.getAllValues().get(1).systemInstruction().contains("updates.location"));
        assertTrue(prompts.getAllValues().get(1).systemInstruction().contains("JSON 对象顶层"));
        verify(gameRepository).saveOpening(any(), any());
        upstream.verify();
    }

    /** 验证耗尽提案预算时无存档，同一会话可继续确认。 */
    @Test
    void exhaustedOpeningRetriesKeepThePreparedGame() throws Exception {
        when(narrativeProvider.respond(any())).thenThrow(NarrativeProviderException.invalidOutput("开场格式错误", null));
        GameInitializationFlow.StartedSession session = initialization.start(new GameSelection("cinder_continent", null));
        GameInitializationFlow.CheckedForm form = initialization.validate(session.id(),
                Map.of("characterName", "岚", "age", 20, "gender", "未指定"), Map.of());
        MvcResult opened = mockMvc.perform(post("/api/initialization/sessions/{id}/finalize/stream", session.id())
                        .accept("text/event-stream").contentType(APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("version", form.version()))))
                .andExpect(request().asyncStarted()).andReturn();
        List<JsonNode> events = readSse(mockMvc, opened);
        assertEquals("failed", events.getLast().path("type").asText());
        assertEquals("OPENING_ATTEMPTS_EXHAUSTED", events.getLast().path("code").asText());
        assertEquals((long) NarrativeApplicationService.MAX_MODEL_ATTEMPTS,
                events.stream().filter(event -> event.at("/progress/failed").asBoolean()).count());
        verify(gameRepository, never()).saveOpening(any(), any());

        doReturn(new NarrativeResponse("城门打开了。", null, List.of("走进城门"))).when(narrativeProvider).respond(any());
        NarrativeApplicationService.NarratedTurn openedGame = initialization.confirm(session.id(), form.version());
        assertEquals("城门打开了。", openedGame.narration());
        ArgumentCaptor<NarrativePrompt> prompts = ArgumentCaptor.forClass(NarrativePrompt.class);
        verify(narrativeProvider, times(NarrativeApplicationService.MAX_MODEL_ATTEMPTS + 2)).respond(prompts.capture());
        assertEquals(prompts.getAllValues().getFirst().snapshot(), prompts.getAllValues().get(NarrativeApplicationService.MAX_MODEL_ATTEMPTS).snapshot());
        verify(gameRepository).saveOpening(any(), any());
    }

    /** 构造模型接口返回的开场回复。
     * @param content 模型生成的原始回复文本
     */
    private String openingModelReply(String content) throws Exception {
        return mapper.writeValueAsString(Map.of("choices", List.of(Map.of(
                "finish_reason", "stop", "message", Map.of("content", content)))));
    }

    /** 验证开场描写失败后只重试描写，重复确认只读取同一次结算的结果。
     * @param exhaustDescription 是否让每次描写都违反协议并耗尽预算
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void apOpeningRetriesOnlyDescriptionAndSavesOnce(boolean exhaustDescription) throws Exception {
        GameInitializationFlow.StartedSession session = initialization.start(new GameSelection("cinder_continent", "ap"));
        GameInitializationFlow.CheckedForm form = initialization.validate(session.id(),
                Map.of("characterName", "岚", "age", 20, "gender", "未指定"),
                Map.of("archetype", "swordsman", "difficulty", "adventure"));
        ActionIntent register = new ActionIntent("register_npc", null, List.of(
                new ActionIntent.Argument("npcId", new InitializationValue.Text("mara")),
                new ActionIntent.Argument("npcType", new InitializationValue.Text("merchant")),
                new ActionIntent.Argument("name", new InitializationValue.Text("玛拉"))));
        NarrativeResponse proposal = new NarrativeResponse("柜台后有人抬头。", register, List.of("上前问候"));
        NarrativeResponse invalid = new NarrativeResponse("玛拉推过登记簿。",
                new ActionIntent("npc_registered", "mara", List.of()), List.of("查看登记簿"));
        NarrativeResponse story = new NarrativeResponse("玛拉推过登记簿，问你要不要看看北墙的告示。",
                null, List.of("查看告示"));
        when(narrativeProvider.respond(any())).thenThrow(NarrativeProviderException.invalidOutput("首次开场提案格式有误", null))
                .thenReturn(proposal, invalid, exhaustDescription ? invalid : story);

        MvcResult started = mockMvc.perform(post("/api/initialization/sessions/{id}/finalize/stream", session.id())
                        .accept("text/event-stream").contentType(APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("version", form.version()))))
                .andExpect(request().asyncStarted()).andReturn();
        JsonNode complete = readSse(mockMvc, started).getLast();
        assertEquals("complete", complete.path("type").asText());
        JsonNode response = complete.at("/result/opening");
        assertEquals(exhaustDescription, response.path("receiptOnly").asBoolean());
        String expectedNarration = exhaustDescription ? "玛拉已登场。" : story.narration();
        if (exhaustDescription) {
            assertFalse(response.path("narration").asText().contains("消耗 1 份口粮"));
            assertTrue(response.path("narration").asText().contains("玛拉已登场。"));
        } else assertEquals(expectedNarration, response.path("narration").asText());

        NarrativeApplicationService.NarratedTurn opening = initialization.confirm(session.id(), form.version());
        assertEquals(opening, initialization.confirm(session.id(), form.version()));
        assertEquals(opening.instance().gameId(), response.at("/game/gameId").asText());
        assertEquals(exhaustDescription, opening.receiptOnly());
        assertEquals(List.of("npc_registered"),
                opening.confirmedEvents().stream().map(event -> event.type()).toList());
        assertEquals(response.path("narration").asText(), opening.narration());
        assertEquals(1, opening.instance().revision());
        GameInstance<?> saved = gameRepository.load(opening.instance().gameId()).orElseThrow();
        assertEquals(opening.instance().revision(), saved.revision());
        ApState savedState = (ApState) saved.rulesetState();
        assertEquals(3, savedState.player().inventory().foodCount());
        assertEquals(List.of("mara"), savedState.systems().npcs().stream().map(npc -> npc.npcId()).toList());
        verify(gameRepository).saveOpening(any(), any());

        ArgumentCaptor<NarrativePrompt> prompts = ArgumentCaptor.forClass(NarrativePrompt.class);
        int attempts = exhaustDescription ? NarrativeApplicationService.MAX_MODEL_ATTEMPTS : 4;
        verify(narrativeProvider, times(attempts)).respond(prompts.capture());
        List<NarrativePrompt> calls = prompts.getAllValues();
        NarrativePrompt firstDescription = calls.get(2);
        assertFalse(calls.getFirst().confirmedOnly());
        assertFalse(calls.get(1).confirmedOnly());
        assertEquals(calls.getFirst().snapshot(), calls.get(1).snapshot());
        assertTrue(calls.subList(2, calls.size()).stream().allMatch(prompt ->
                prompt.confirmedOnly() && prompt.singleAttempt() && prompt.snapshot().equals(firstDescription.snapshot())));
        assertTrue(calls.get(3).systemInstruction().contains("返回 `action: null` 和 `updates: {}`"));
    }

    /** 验证中毒抽取和跳伤随动作保存，重连不会重新结算或抽取。 */
    @Test
    void apPoisonKeepsConfirmedDurationWhenDescriptionFails() throws Exception {
        String gameId = "ap-poison-replay-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "start_battle", Map.of("monsterId", "marsh_viper")).andExpect(status().isOk());
        when(narrativeProvider.respond(any())).thenThrow(NarrativeProviderException.invalidOutput("描写失败", null));
        UUID turnId = UUID.randomUUID();
        Map<String, Object> defense = Map.of("expectedRevision", 1, "choiceId", "defend");
        List<JsonNode> events = stream(mockMvc, gameId, turnId, defense);
        JsonNode result = events.getLast().path("result");
        assertTrue(result.path("receiptOnly").asBoolean());
        JsonNode player = result.at("/game/rulesetState/systems/battle/combatants/0");
        int remaining = player.at("/statuses/0/duration").asInt();
        assertTrue(remaining >= 2 && remaining <= 9);
        assertEquals(7, player.at("/statuses/0/amount").asInt());
        assertEquals(player.path("maxHp").asInt() - 3, player.path("hp").asInt());
        assertTrue(result.path("confirmedEvents").valueStream()
                .anyMatch(event -> "battle_poison_tick".equals(event.path("type").asText()) && event.path("amount").asInt() == 2));
        MockMvc fresh = MockMvcBuilders.standaloneSetup(new NarrationStreamController(narrativeApplication)).build();
        assertEquals(result, stream(fresh, gameId, turnId, defense).getLast().path("result"));
        verify(narrativeProvider, times(10)).respond(any());
    }

    /** 验证 GM 可按同级角色的近况发布不同委托，已登记委托和已知敌人保持一致。 */
    @Test
    void apGmSelectsChallengesFromCurrentConditionAndHonorsEstablishedDanger() throws Exception {
        String ready = prepareChallengeGame(false);
        String injured = prepareChallengeGame(true);
        String boardInput = "查看适合我现在接的委托";
        String encounterInput = "我知道有狼，还是沿标记去找那只灰背狼";
        NarrativeResponse confirmed = new NarrativeResponse("已确认这次行动的结果。", null, List.of("继续行动"));

        doAnswer(invocation -> {
            NarrativePrompt prompt = invocation.getArgument(0);
            if (prompt.systemInstruction().contains("描写本轮已经发生的结果")) return confirmed;
            JsonNode snapshot = mapper.valueToTree(prompt.snapshot());
            JsonNode engineState = snapshot.at("/engineProjection/state");
            JsonNode state = engineState.path("player");
            assertEquals(3, state.path("level").asInt());
            assertEquals("adventure", state.path("difficulty").asText());
            assertEquals("town", snapshot.at("/world/region").asText());
            assertFalse(state.path("inventory").isEmpty());
            assertTrue(state.path("skills").isArray());
            assertTrue(state.path("spells").isArray());
            assertTrue(state.path("statusEffects").isArray());
            assertTrue(state.path("spCurrent").isIntegralNumber());
            assertTrue(engineState.at("/systems/threatDays").isMissingNode());
            assertTrue(engineState.at("/systems/threatStage").isMissingNode());
            assertTrue(state.path("threatInterval").isMissingNode());
            assertEquals("watch", engineState.at("/systems/questLog/0/questId").asText());
            assertTrue(prompt.systemInstruction().contains("已登记的委托沿用原实例和条件"));
            assertTrue(prompt.systemInstruction().contains("保留已确认的敌人和危险"));
            if (boardInput.equals(prompt.userInput())) {
                boolean lowOnResources = state.path("inventory").valueStream().noneMatch(item -> item.path("type").asText().equals("food"));
                assertEquals(lowOnResources ? 7 : state.path("hpMax").asInt(), state.path("hpCurrent").asInt());
                String materialId = lowOnResources ? "town_message" : "lost_caravan";
                JsonNode materials = snapshot.at("/templateMaterials/quest_templates");
                assertTrue(materials.valueStream().anyMatch(node -> materialId.equals(node.path("id").asText())));
                return new NarrativeResponse("委托人介绍了一项新委托。", new ActionIntent("offer_quest", "", List.of(
                        new ActionIntent.Argument("questId", new InitializationValue.Text("new_job")),
                        new ActionIntent.Argument("questTemplateId", new InitializationValue.Text(materialId)),
                        new ActionIntent.Argument("questGiverNpcId", new InitializationValue.Text("clerk")),
                        new ActionIntent.Argument("questGoal", new InitializationValue.Text(
                                lowOnResources ? "到镇内谷仓带口信" : "沿城外商路查找商队")))),
                        List.of("查看委托"));
            }
            assertEquals(encounterInput, prompt.userInput());
            assertTrue(prompt.history().stream().anyMatch(entry -> entry.text().contains("灰背狼")));
            return new NarrativeResponse("你来到留下灰背狼足迹的林缘。", new ActionIntent("start_battle", "", List.of(
                    new ActionIntent.Argument("monsterId", new InitializationValue.Text("greyback_wolf")))),
                    List.of("观察灰背狼"));
        }).when(narrativeProvider).respond(any());

        JsonNode readyBoard = stream(mockMvc, ready, UUID.randomUUID(),
                Map.of("expectedRevision", 2, "playerInput", boardInput)).getLast().path("result");
        JsonNode injuredBoard = stream(mockMvc, injured, UUID.randomUUID(),
                Map.of("expectedRevision", 2, "playerInput", boardInput)).getLast().path("result");
        String quests = "/game/rulesetState/systems/questLog/";
        assertEquals("失踪的商队", readyBoard.at(quests + "1/title").asText());
        assertEquals("带口信到谷仓", injuredBoard.at(quests + "1/title").asText());
        // 两局各自生成物品实例，只排除随机 ID，保留其余条款的完整对照。
        JsonNode readyQuest = readyBoard.at(quests + "0").deepCopy();
        JsonNode injuredQuest = injuredBoard.at(quests + "0").deepCopy();
        for (JsonNode quest : List.of(readyQuest, injuredQuest)) {
            ObjectNode reward = (ObjectNode) quest.at("/reward/completion/0");
            assertFalse(reward.path("id").asText().isBlank());
            reward.remove("id");
        }
        assertEquals(readyQuest, injuredQuest);
        assertEquals(5, readyBoard.at(quests + "1/reward/completion/0/count").asInt());
        assertTrue(injuredBoard.at(quests + "1/reward/completion").isEmpty());
        assertTrue(injuredBoard.at("/game/actionChoices").valueStream()
                .anyMatch(choice -> "accept_quest:new_job".equals(choice.path("id").asText())));

        Map<String, Object> advance = Map.of("expectedRevision", 3, "playerInput", encounterInput, "history",
                List.of(Map.of("role", "gm", "text", "猎人指出林缘的脚印来自那只灰背狼。")));
        String enemy = "/result/game/rulesetState/systems/battle/combatants/1";
        JsonNode readyEnemy = stream(mockMvc, ready, UUID.randomUUID(), advance).getLast().at(enemy);
        JsonNode injuredEnemy = stream(mockMvc, injured, UUID.randomUUID(), advance).getLast().at(enemy);
        assertEquals("greyback_wolf", readyEnemy.path("monsterType").asText());
        assertEquals(48, readyEnemy.path("maxHp").asInt());
        assertEquals(8, readyEnemy.path("power").asInt());
        assertEquals(readyEnemy, injuredEnemy);
    }

    /** 验证同一怪物素材只按已选难度应用伤害和行动点等倍率。
     * @param difficulty 开局选定的 AP 难度
     * @param maxHp 预期敌方生命上限
     * @param power 预期敌方攻击力
     * @param maxAp 预期敌方行动点上限
     */
    @ParameterizedTest
    @CsvSource({"adventure, 48, 8, 7", "hard, 67, 10, 9"})
    void apEncounterScalesMonsterUsingSelectedDifficulty(String difficulty, int maxHp, int power, int maxAp) throws Exception {
        String gameId = "challenge-difficulty-" + UUID.randomUUID();
        String setup = """
                {"worldId":"cinder_continent","engineId":"ap","region":"town",
                 "answers":{"difficulty":{"type":"text","value":"%s"}}}
                """.formatted(difficulty);
        mockMvc.perform(post("/api/games/{gameId}/initialize", gameId).contentType(APPLICATION_JSON).content(setup))
                .andExpect(status().isOk());
        when(narrativeProvider.respond(any()))
                .thenReturn(new NarrativeResponse("灰背狼挡住了林道。", new ActionIntent("start_battle", "", List.of(
                        new ActionIntent.Argument("monsterId", new InitializationValue.Text("greyback_wolf")))),
                        List.of("观察灰背狼")))
                .thenReturn(new NarrativeResponse("灰背狼在林道上向你逼近。", null, List.of("观察灰背狼")));
        JsonNode enemy = stream(mockMvc, gameId, UUID.randomUUID(), "沿着灰背狼的足迹追过去")
                .getLast().at("/result/game/rulesetState/systems/battle/combatants/1");
        assertEquals("greyback_wolf", enemy.path("monsterType").asText());
        assertEquals(maxHp, enemy.path("maxHp").asInt());
        assertEquals(power, enemy.path("power").asInt());
        assertEquals(maxAp, enemy.path("maxAp").asInt());
    }

    /** 验证 GM 遭遇提案拒绝任意数值覆盖，结算后描写失败也只创建一次战斗。 */
    @Test
    void apGmEncounterRejectsOverridesAndRecoversConfirmedBattle() throws Exception {
        String gameId = "challenge-encounter-" + UUID.randomUUID();
        openApInTown(gameId);
        List<ActionIntent.Argument> selection = List.of(
                new ActionIntent.Argument("monsterId", new InitializationValue.Text("lone_greyback_wolf")));
        when(narrativeProvider.respond(any()))
                .thenReturn(new NarrativeResponse("你接近林缘。", new ActionIntent("start_battle", "", List.of(
                        selection.getFirst(), new ActionIntent.Argument("maxHp", new InitializationValue.IntegerNumber(1)))),
                        List.of("继续前进")))
                .thenReturn(new NarrativeResponse("你接近林缘。", new ActionIntent("start_battle", "", List.of(
                        new ActionIntent.Argument("monsterId", new InitializationValue.Text("unknown_wolf")))),
                        List.of("继续前进")))
                .thenReturn(new NarrativeResponse("一只独行灰背狼迎面扑来。", new ActionIntent("start_battle", "", selection),
                        List.of("尝试防御")))
                .thenThrow(NarrativeProviderException.invalidOutput("描写失败", null));
        UUID turnId = UUID.randomUUID();
        List<JsonNode> events = stream(mockMvc, gameId, turnId, "靠近那只有脚印的林缘");
        assertEquals(List.of("started", "attempt_failed", "attempt_failed", "committed"), eventTypes(events.subList(0, 4)));
        JsonNode result = events.getLast().path("result");
        assertTrue(result.path("receiptOnly").asBoolean());
        assertEquals(1, result.at("/game/revision").asInt());
        assertEquals("lone_greyback_wolf", result.at("/game/rulesetState/systems/battle/combatants/1/monsterType").asText());
        assertEquals(12, result.at("/game/rulesetState/systems/battle/combatants/1/maxHp").asInt());
        assertEquals(4, result.at("/game/rulesetState/systems/battle/combatants/1/power").asInt());
        assertEquals("battle_started", result.at("/confirmedEvents/0/type").asText());
        MockMvc fresh = MockMvcBuilders.standaloneSetup(new NarrationStreamController(narrativeApplication)).build();
        List<JsonNode> recovered = stream(fresh, gameId, turnId, "靠近那只有脚印的林缘");
        assertEquals(List.of("started", "complete"), eventTypes(recovered));
        assertEquals(result.path("confirmedEvents"), recovered.getLast().at("/result/confirmedEvents"));
        verify(narrativeProvider, times(10)).respond(any());
    }

    /** 准备同地点、同等级且已登记同一张委托的对照存档。
     * @param injured 是否降低角色生命、法力和口粮
     */
    private String prepareChallengeGame(boolean injured) throws Exception {
        String gameId = "challenge-board-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "register_npc", Map.of("npcId", "clerk", "npcType", "merchant", "name", "记录员"))
                .andExpect(status().isOk());
        performAction(gameId, 1, "offer_quest", Map.of("questId", "watch", "questTemplateId", "lost_caravan",
                        "questGiverNpcId", "clerk", "questTitle", "林缘巡查", "questGoal", "调查林缘的足迹"))
                .andExpect(status().isOk());
        GameInstance<?> saved = gameRepository.load(gameId).orElseThrow();
        ApState state = ((ApState) saved.rulesetState()).withProgression(3, 0, 300);
        if (injured) state = state.withVitality(7, 3).withInventory(state.inventory().stream().filter(item -> item.effects().supplyUnits() == 0).toList());
        gameRepository.save(saved.withProgress(saved.worldState(), state));
        return gameId;
    }

    /** 登记下一天到期的世界事件。
     * @param gameId 当前游戏标识
     * @param revision 玩家观察到的当前修订号
     * @param eventId 本次事件标识
     * @param materialId 到期事实关联的世界素材标识
     */
    private void scheduleDeadline(String gameId, int revision, String eventId, String materialId) throws Exception {
        List<Map<String, Object>> arguments = List.of(
                Map.of("name", "eventId", "type", "text", "text", eventId),
                Map.of("name", "materialId", "type", "text", "text", materialId),
                Map.of("name", "deadlineDays", "type", "integer", "integer", 1));
        String body = mapper.writeValueAsString(Map.of("expectedRevision", revision, "type", "schedule_timed_event",
                "arguments", arguments));
        mockMvc.perform(post("/api/games/{gameId}/actions", gameId).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    /** 使用内置素材在城镇开局，场景文本可独立于遭遇选择。
     * @param gameId 本用例的游戏标识
     */
    private ResultActions openApInTown(String gameId) throws Exception {
        return mockMvc.perform(post("/api/games/{gameId}/initialize", gameId).contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"cinder_continent\",\"engineId\":\"ap\",\"region\":\"town\"}"))
                .andExpect(status().isOk());
    }

    /** 提交一项结构化 AP 动作。
     * @param gameId 当前游戏标识
     * @param revision 提交动作所依据的修订号
     * @param type 动作类型
     * @param arguments 文本参数名和值
     */
    private ResultActions performAction(String gameId, int revision, String type, Map<String, String> arguments) throws Exception {
        List<Map<String, String>> values = arguments.entrySet().stream()
                .map(entry -> Map.of("name", entry.getKey(), "type", "text", "text", entry.getValue())).toList();
        String body = mapper.writeValueAsString(Map.of("expectedRevision", revision, "type", type, "arguments", values));
        return mockMvc.perform(post("/api/games/{gameId}/actions", gameId).contentType(APPLICATION_JSON).content(body));
    }

    /** 检查被拒动作返回稳定错误码和具体原因。
     * @param gameId 当前游戏标识
     * @param revision 应保持的修订号
     * @param type 动作类型
     * @param arguments 文本动作参数
     * @param reason 预期出现在错误文本中的原因
     */
    private void assertRejected(String gameId, int revision, String type, Map<String, String> arguments, String reason) throws Exception {
        performAction(gameId, revision, type, arguments).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ENGINE_ACTION_REJECTED"))
                .andExpect(jsonPath("$.error").value(containsString(reason)));
    }

    @Test
    void narrationEndpointReturnsNarrationWithoutEngineAction() throws Exception {
        mockMvc.perform(post("/api/games/narration-api-test/initialize")
                        .contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"isekai_grey\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/games/narration-api-test/narration")
                        .contentType(APPLICATION_JSON)
                        .content("{\"expectedRevision\":0,\"playerInput\":\"观察四周\",\"locale\":\"zh-CN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.narration").value("确认后的行动已经发生。"))
                .andExpect(jsonPath("$.options.length()").value(3))
                .andExpect(jsonPath("$.game.revision").value(1))
                .andExpect(jsonPath("$.confirmedEvents").isEmpty());
    }

    /** 验证回溯第三回合时恢复整个 AP 实例、截断历史并仅以保留的上下文重新发送。 */
    @Test
    void rewindRestoresApSnapshotAndDropsDiscardedNarrationAndReceipts() throws Exception {
        String gameId = "rewind-ap-" + UUID.randomUUID();
        openApInTown(gameId);
        GameInstance<?> initial = gameRepository.load(gameId).orElseThrow();
        gameRepository.saveOpening(initial, new Narration("你抵达城门。", List.of("进城"), false));
        performAction(gameId, 0, "register_npc", Map.of("npcId", "guide", "npcType", "merchant", "name", "向导"))
                .andExpect(status().isOk());
        performAction(gameId, 1, "offer_quest", Map.of("questId", "caravan_job", "questTemplateId", "lost_caravan",
                "questGiverNpcId", "guide", "questGoal", "查明商队的下落")).andExpect(status().isOk());
        UUID choice = UUID.randomUUID();
        assertEquals("complete", stream(mockMvc, gameId, choice,
                Map.of("expectedRevision", 2, "choiceId", "accept_quest:caravan_job")).getLast().path("type").asText());
        assertEquals("complete", stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 3, "playerInput", "我先检查商路。")).getLast().path("type").asText());
        GameInstance<?> before = gameRepository.load(gameId).orElseThrow();

        NarrativeResponse complete = new NarrativeResponse("你向向导交付了线索。", new ActionIntent("complete_quest", "", List.of(
                new ActionIntent.Argument("questId", new InitializationValue.Text("caravan_job")),
                new ActionIntent.Argument("npcId", new InitializationValue.Text("guide")))), List.of("去码头"),
                Map.of("location", new InitializationValue.Text("北岸码头"), "region", new InitializationValue.Text("渡口")));
        NarrativeResponse talk = new NarrativeResponse("你和向导攀谈。", new ActionIntent("talk_npc", "", List.of(
                new ActionIntent.Argument("npcId", new InitializationValue.Text("guide")))), List.of("等到下午"));
        NarrativeResponse time = new NarrativeResponse("天色转为下午。", new ActionIntent("advance_time", "", List.of()), List.of("继续"));
        NarrativeResponse description = new NarrativeResponse("已确认的未来叙事。", null, List.of("继续"));
        when(narrativeProvider.respond(any())).thenReturn(complete, description, talk, description, time, description);

        UUID target = UUID.randomUUID();
        String original = "我带着幸存者的消息回来交付委托。";
        Map<String, Object> targetRequest = Map.of("expectedRevision", 4, "playerInput", original);
        JsonNode completed = stream(mockMvc, gameId, target, targetRequest).getLast().path("result");
        assertEquals("COMPLETED", completed.at("/game/rulesetState/systems/questLog/0/status").asText());
        assertEquals("北岸码头", completed.at("/game/world/location").asText());
        assertEquals(20, completed.at("/game/rulesetState/player/inventory/0/count").asInt());
        assertEquals("complete", stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 5, "playerInput", "我再跟向导聊聊。")).getLast().path("type").asText());
        assertEquals("complete", stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 6, "playerInput", "我继续走到下午。")).getLast().path("type").asText());
        GameInstance<?> advanced = gameRepository.load(gameId).orElseThrow();
        ApState advancedState = (ApState) advanced.rulesetState();
        assertFalse(advancedState.systems().npcs().getFirst().interactions().isEmpty());
        assertEquals(3, advancedState.player().inventory().foodCount());

        requestRewind(gameId, target, 6).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVISION_MISMATCH"));
        requestRewind(gameId, choice, 7).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REWIND_UNAVAILABLE"));
        requestRewind(gameId, target, 7).andExpect(status().isOk())
                .andExpect(jsonPath("$.playerInput").value(original))
                .andExpect(jsonPath("$.game.revision").value(8))
                .andExpect(jsonPath("$.game.rulesetState.systems.questLog[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.game.history.turns.length()").value(2))
                .andExpect(jsonPath("$.game.history.turns[0].editable").value(false));
        assertEquals(before.withRevision(8), gameRepository.load(gameId).orElseThrow());
        requestRewind(gameId, target, 7).andExpect(status().isOk())
                .andExpect(jsonPath("$.game.revision").value(8));
        mockMvc.perform(get("/api/games/{gameId}", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.history.opening.narration").value("你抵达城门。"))
                .andExpect(jsonPath("$.history.turns.length()").value(2))
                .andExpect(jsonPath("$.history.turns[1].text").value("我先检查商路。"));

        MockMvc fresh = MockMvcBuilders.standaloneSetup(new NarrationStreamController(narrativeApplication)).build();
        assertEquals("REVISION_MISMATCH", stream(mockMvc, gameId, target, targetRequest).getLast().path("code").asText());
        assertEquals("REVISION_MISMATCH", stream(fresh, gameId, target, targetRequest).getLast().path("code").asText());
        doAnswer(invocation -> {
            NarrativePrompt prompt = invocation.getArgument(0);
            assertEquals("我想先跟向导商量。", prompt.userInput());
            assertEquals("你抵达城门。", prompt.history().getFirst().text());
            assertTrue(prompt.history().stream().anyMatch(message -> message.text().equals("我先检查商路。")));
            assertFalse(prompt.history().stream().anyMatch(message -> message.text().contains("未来") || message.text().equals(original)));
            return new NarrativeResponse("向导点了点头。", null, List.of("继续"));
        }).when(narrativeProvider).respond(any());
        UUID replacement = UUID.randomUUID();
        assertEquals("complete", stream(mockMvc, gameId, replacement, Map.of("expectedRevision", 8,
                "playerInput", "我想先跟向导商量。", "history", List.of(Map.of("role", "gm", "text", "被撤销的未来"))))
                .getLast().path("type").asText());
        mockMvc.perform(get("/api/games/{gameId}", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.history.turns.length()").value(3))
                .andExpect(jsonPath("$.history.turns[2].id").value(replacement.toString()));
    }

    /** 验证很早的回合仍能恢复到委托发布、NPC 登场以及到访新地点之前。 */
    @Test
    void rewindOldTurnRemovesLaterQuestNpcAndVisitedLocations() throws Exception {
        String gameId = "rewind-before-discovery-" + UUID.randomUUID();
        mockMvc.perform(post("/api/games/{gameId}/initialize", gameId).contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"cinder_continent\",\"engineId\":\"ap\",\"location\":\"石桥镇\",\"region\":\"town\"}"))
                .andExpect(status().isOk());
        assertEquals("complete", stream(mockMvc, gameId, UUID.randomUUID(), "我留在镇上查看路牌。").getLast().path("type").asText());
        GameInstance<?> before = gameRepository.load(gameId).orElseThrow();

        NarrativeResponse arrive = new NarrativeResponse("你到了北岸码头。", null, List.of("四处看看"),
                Map.of("location", new InitializationValue.Text("北岸码头"), "region", new InitializationValue.Text("渡口")));
        NarrativeResponse meet = new NarrativeResponse("伊娜向你走来。", new ActionIntent("register_npc", "", List.of(
                new ActionIntent.Argument("npcId", new InitializationValue.Text("ina")),
                new ActionIntent.Argument("npcType", new InitializationValue.Text("merchant")),
                new ActionIntent.Argument("name", new InitializationValue.Text("伊娜")))), List.of("打听委托"));
        NarrativeResponse accept = new NarrativeResponse("你接下了伊娜的委托。", new ActionIntent("offer_and_accept_quest", "", List.of(
                new ActionIntent.Argument("questId", new InitializationValue.Text("dock_caravan")),
                new ActionIntent.Argument("questTemplateId", new InitializationValue.Text("lost_caravan")),
                new ActionIntent.Argument("questGiverNpcId", new InitializationValue.Text("ina")),
                new ActionIntent.Argument("questGoal", new InitializationValue.Text("寻找失踪的商队")))), List.of("前往瞭望塔"));
        NarrativeResponse travel = new NarrativeResponse("你走到瞭望塔。", null, List.of("观察四周"),
                Map.of("location", new InitializationValue.Text("山坡瞭望塔"), "region", new InitializationValue.Text("北岭")));
        NarrativeResponse idle = new NarrativeResponse("你查看着周围。", null, List.of("继续观察"));
        when(narrativeProvider.respond(any())).thenReturn(arrive, idle, meet, idle, accept, idle, travel, idle);

        UUID target = UUID.randomUUID();
        String original = "我离开石桥镇，去北岸码头。";
        assertEquals("complete", stream(mockMvc, gameId, target,
                Map.of("expectedRevision", 1, "playerInput", original)).getLast().path("type").asText());
        assertEquals("complete", stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 2, "playerInput", "我向码头上的陌生人打招呼。")).getLast().path("type").asText());
        assertEquals("complete", stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 3, "playerInput", "我接下伊娜寻找商队的委托。")).getLast().path("type").asText());
        assertEquals("complete", stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 4, "playerInput", "我去山坡瞭望塔。")).getLast().path("type").asText());
        int latest = 39;
        for (int revision = 5; revision < latest; revision++) {
            assertEquals("complete", stream(mockMvc, gameId, UUID.randomUUID(),
                    Map.of("expectedRevision", revision, "playerInput", "我继续观察四周。")).getLast().path("type").asText());
        }
        mockMvc.perform(get("/api/games/{gameId}", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.history.turns.length()").value(latest))
                .andExpect(jsonPath("$.rulesetState.systems.questLog[0].questId").value("dock_caravan"))
                .andExpect(jsonPath("$.rulesetState.systems.questLog[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.rulesetState.systems.npcs[0].npcId").value("ina"))
                .andExpect(jsonPath("$.world.location").value("山坡瞭望塔"));
        assertEquals(List.of("石桥镇", "北岸码头", "山坡瞭望塔"),
                gameRepository.load(gameId).orElseThrow().worldState().visitedLocations());

        requestRewind(gameId, target, latest).andExpect(status().isOk())
                .andExpect(jsonPath("$.playerInput").value(original))
                .andExpect(jsonPath("$.game.revision").value(latest + 1));
        mockMvc.perform(get("/api/games/{gameId}", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.history.turns.length()").value(1))
                .andExpect(jsonPath("$.history.turns[0].text").value("我留在镇上查看路牌。"))
                .andExpect(jsonPath("$.rulesetState.systems.questLog").isEmpty())
                .andExpect(jsonPath("$.rulesetState.systems.npcs").isEmpty())
                .andExpect(jsonPath("$.world.location").value("石桥镇"))
                .andExpect(jsonPath("$.world.currentRegion").value("town"));
        GameInstance<?> restored = gameRepository.load(gameId).orElseThrow();
        assertEquals(List.of("石桥镇"), restored.worldState().visitedLocations());
        assertEquals(before.withRevision(latest + 1), restored);
    }

    /** 验证纯叙事的首轮也能回溯，保留开场和开场地点。 */
    @Test
    void rewindFirstStoryTurnKeepsOpening() throws Exception {
        String gameId = "rewind-story-" + UUID.randomUUID();
        mockMvc.perform(post("/api/games/{gameId}/initialize", gameId).contentType(APPLICATION_JSON)
                        .content("{\"worldId\":\"isekai_grey\",\"location\":\"城门\"}"))
                .andExpect(status().isOk());
        GameInstance<?> opening = gameRepository.load(gameId).orElseThrow();
        gameRepository.saveOpening(opening, new Narration("守卫打开城门。", List.of("进城"), false));
        when(narrativeProvider.respond(any())).thenReturn(new NarrativeResponse("你走进集市。", null, List.of("看看摊位"),
                Map.of("location", new InitializationValue.Text("集市"))));
        UUID first = UUID.randomUUID();
        assertEquals("complete", stream(mockMvc, gameId, first, "我去集市。 ").getLast().path("type").asText());
        requestRewind(gameId, first, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.playerInput").value("我去集市。 "))
                .andExpect(jsonPath("$.game.history.turns").isEmpty())
                .andExpect(jsonPath("$.game.history.opening.narration").value("守卫打开城门。"))
                .andExpect(jsonPath("$.game.world.location").value("城门"));
        assertEquals(opening.withRevision(2), gameRepository.load(gameId).orElseThrow());
    }

    /** 验证已结算但仍在描写的回合被回溯后，晚到的描写不会写回存档。 */
    @Test
    void lateDescriptionCannotRestoreDiscardedHistory() throws Exception {
        String gameId = "rewind-late-" + UUID.randomUUID();
        openApInTown(gameId);
        UUID first = UUID.randomUUID();
        assertEquals("complete", stream(mockMvc, gameId, first, "我看向林道。 ").getLast().path("type").asText());
        CountDownLatch describing = new CountDownLatch(1);
        CountDownLatch finishDescription = new CountDownLatch(1);
        doAnswer(invocation -> {
            NarrativePrompt prompt = invocation.getArgument(0);
            if (prompt.systemInstruction().contains("描写本轮已经发生的结果")) {
                describing.countDown();
                assertTrue(finishDescription.await(5, TimeUnit.SECONDS));
                return new NarrativeResponse("这段未来描写已作废。", null, List.of("继续"));
            }
            return new NarrativeResponse("行动推进到下午。", new ActionIntent("advance_time", "", List.of()), List.of("继续"));
        }).when(narrativeProvider).respond(any());

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<List<JsonNode>> late = executor.submit(() -> stream(mockMvc, gameId, UUID.randomUUID(),
                    Map.of("expectedRevision", 1, "playerInput", "我一直等到下午。")));
            try {
                assertTrue(describing.await(5, TimeUnit.SECONDS));
                requestRewind(gameId, first, 2).andExpect(status().isOk())
                        .andExpect(jsonPath("$.game.world.period").value("morning"));
            } finally {
                finishDescription.countDown();
            }
            assertEquals("REVISION_MISMATCH", late.get(6, TimeUnit.SECONDS).getLast().path("code").asText());
        }
        mockMvc.perform(get("/api/games/{gameId}", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(3))
                .andExpect(jsonPath("$.history.turns").isEmpty())
                .andExpect(httpResult -> assertEquals(3, inventoryCount(mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory"), "food")));
    }

    /** 发送一次确认回溯的 HTTP 请求。
     * @param gameId 游戏存档标识
     * @param target 要回溯的自由文本回合标识
     * @param revision 请求所见的当前存档修订号
     */
    private ResultActions requestRewind(String gameId, UUID target, long revision) throws Exception {
        return mockMvc.perform(post("/api/games/{gameId}/rewind", gameId).contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("turnId", target, "expectedRevision", revision))));
    }

    /** 验证无效的叙事和引擎动作各通知一次，并用原输入和快照重试。 */
    @Test
    void streamedNarrationRetriesWithCorrectionAndKeepsOriginalInput() throws Exception {
        String gameId = "retry-correction-" + UUID.randomUUID();
        openApInTown(gameId);
        NarrativeResponse badQuest = new NarrativeResponse("我接单。", new ActionIntent("accept_quest", "missing", List.of()),
                List.of("询问委托"));
        when(narrativeProvider.respond(any()))
                .thenThrow(NarrativeProviderException.invalidOutput("无效格式", null))
                .thenReturn(badQuest, new NarrativeResponse("记录员请你先向守备官咨询。", null, List.of("去问守备官")));
        List<JsonNode> events = stream(mockMvc, gameId, UUID.randomUUID(), "我接北墙巡夜。");
        assertEquals(List.of("started", "attempt_failed", "attempt_failed", "committed", "complete"), eventTypes(events));
        assertEquals(1, events.get(1).path("attempt").asInt());
        assertEquals(2, events.get(2).path("attempt").asInt());
        assertEquals(1, events.getLast().at("/result/game/revision").asInt());
        ArgumentCaptor<NarrativePrompt> prompts = ArgumentCaptor.forClass(NarrativePrompt.class);
        verify(narrativeProvider, times(4)).respond(prompts.capture());
        assertTrue(prompts.getAllValues().subList(0, 3).stream().allMatch(prompt -> prompt.singleAttempt()
                && prompt.userInput().equals("我接北墙巡夜。") && prompt.snapshot().equals(prompts.getAllValues().getFirst().snapshot())));
        assertTrue(prompts.getAllValues().get(1).systemInstruction().contains("上一次回复不符合协议"));
        assertTrue(prompts.getAllValues().get(2).systemInstruction().contains("引擎动作被拒绝"));
    }

    /** 验证模型传输和解析失败后仍提供最近一次引擎的具体纠错信息。 */
    @Test
    void preservesQuestCorrectionAcrossTransientFailures() throws Exception {
        String gameId = "retry-deadline-" + UUID.randomUUID();
        openApInTown(gameId);
        NarrativeResponse rejected = new NarrativeResponse("公告。", new ActionIntent("offer_quest", "", List.of(
                new ActionIntent.Argument("dueDay", new InitializationValue.IntegerNumber(2)))), List.of("询问期限"));
        when(narrativeProvider.respond(any())).thenReturn(rejected)
                .thenThrow(new NarrativeProviderException("连接中断", true))
                .thenThrow(NarrativeProviderException.invalidOutput("无效格式", null))
                .thenReturn(new NarrativeResponse("记录员请你稍候。", null, List.of("等候")));
        List<JsonNode> events = stream(mockMvc, gameId, UUID.randomUUID(), "看看公告。");
        assertEquals("complete", events.getLast().path("type").asText());
        ArgumentCaptor<NarrativePrompt> prompts = ArgumentCaptor.forClass(NarrativePrompt.class);
        verify(narrativeProvider, times(5)).respond(prompts.capture());
        for (NarrativePrompt prompt : prompts.getAllValues().subList(1, 4)) {
            assertTrue(prompt.systemInstruction().contains("委托不支持顶层参数 dueDay"));
            assertTrue(prompt.systemInstruction().contains("deadline"));
        }
    }

    /** 验证十次失败后不写入状态，重新连接也不会再次调用模型。 */
    @Test
    void streamedNarrationExhaustsExactlyTenAttemptsWithoutMutation() throws Exception {
        String gameId = "retry-exhausted-" + UUID.randomUUID();
        openApInTown(gameId);
        UUID turnId = UUID.randomUUID();
        when(narrativeProvider.respond(any())).thenThrow(NarrativeProviderException.invalidOutput("格式错误", null));
        List<JsonNode> events = stream(mockMvc, gameId, turnId, "看看委托板");
        assertEquals("started", events.getFirst().path("type").asText());
        assertFailedAttempts(events.subList(1, events.size() - 1), 1, 10);
        assertEquals("failed", events.getLast().path("type").asText());
        assertEquals("ATTEMPTS_EXHAUSTED", events.getLast().path("code").asText());
        assertEquals("10 次尝试均未成功，原文已恢复。", events.getLast().path("message").asText());
        mockMvc.perform(get("/api/games/{gameId}", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(0));
        assertEquals(List.of("started", "failed"), eventTypes(stream(mockMvc, gameId, turnId, "看看委托板")));
        verify(narrativeProvider, times(10)).respond(any());
    }

    /** 验证描写用完剩余预算后返回已结算回执，换一个流控制器也可以从存档恢复。 */
    @Test
    void streamedNarrationRecoversCommittedReceiptAfterDescriptionFails() throws Exception {
        String gameId = "retry-receipt-" + UUID.randomUUID();
        openApInTown(gameId);
        UUID turnId = UUID.randomUUID();
        when(narrativeProvider.respond(any()))
                .thenReturn(new NarrativeResponse("你一直走到下午。", new ActionIntent("advance_time", "", List.of()),
                        List.of("继续赶路"), Map.of(),
                        new SceneDescription("unconfirmed_dungeon", "尚未确认的地宫", "石砌地宫", false)))
                .thenThrow(NarrativeProviderException.invalidOutput("描写失败", null));
        List<JsonNode> first = stream(mockMvc, gameId, turnId, "继续走到下午");
        assertEquals(List.of("started", "committed"), eventTypes(first.subList(0, 2)));
        assertFailedAttempts(first.subList(2, first.size() - 1), 2, 10);
        assertEquals("complete", first.getLast().path("type").asText());
        assertEquals(1, first.get(1).at("/result/game/revision").asInt());
        assertTrue(first.getLast().at("/result/receiptOnly").asBoolean());
        assertEquals(first.get(1).path("result"), first.getLast().path("result"));
        MockMvc fresh = MockMvcBuilders.standaloneSetup(new NarrationStreamController(narrativeApplication)).build();
        List<JsonNode> reconnected = stream(fresh, gameId, turnId, "继续走到下午");
        assertEquals(List.of("started", "complete"), eventTypes(reconnected));
        assertEquals(first.getLast().at("/result/confirmedEvents"), reconnected.getLast().at("/result/confirmedEvents"));
        mockMvc.perform(get("/api/games/{gameId}", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.world.period").value("afternoon"))
                .andExpect(httpResult -> assertEquals(3, inventoryCount(mapper.readTree(httpResult.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/rulesetState/player/inventory"), "food")));
        mockMvc.perform(get("/api/games/{gameId}/scene-background", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.typeLabels.unconfirmed_dungeon").doesNotExist());
        String exported = mockMvc.perform(get("/api/settings/logs/export").param("gameId", gameId)
                        .param("turnId", turnId.toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(1, exported.lines().filter(line -> line.contains("game.save.completed")).count());
        assertEquals(1, exported.lines().filter(line -> line.contains("turn.finished")).count());
        assertTrue(exported.contains("turn.recovered"));
        assertTrue(exported.contains("receipt_only"));
        assertTrue(exported.contains("committed"));
        assertTrue(exported.contains("http.request.completed"));
        assertFalse(exported.contains("继续走到下午"));
        verify(narrativeProvider, times(10)).respond(any());
    }

    /** 验证叙事占用行动机会，直接攻击发奖只一次，回溯可恢复战前行动状态。
     * @param playerInput 玩家选择的战斗叙事行动
     * @param description GM 根据该行动描写的结果
     */
    @ParameterizedTest
    @CsvSource({
            "观察灰背狼的动作, 你注意到它扑击前会压低肩膀。",
            "朝灰背狼喊话, 狼没有回应，只从喉咙里发出低吼。"
    })
    void mockedBattleNarrativeActionAdvancesAndWinningChoicePaysOnce(String playerInput, String description) throws Exception {
        String gameId = "battle-narrative-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "start_battle", Map.of("monsterId", "high")).andExpect(status().isOk())
                .andExpect(jsonPath("$.actionChoices[0].id").value("attack:enemy-1"))
                .andExpect(jsonPath("$.actionChoices[1].id").value("defend"));
        GameInstance<?> beforeAction = gameRepository.load(gameId).orElseThrow();
        when(narrativeProvider.respond(any()))
                .thenReturn(new NarrativeResponse(description, null, List.of("判断局势")))
                .thenReturn(new NarrativeResponse(description, new ActionIntent("narrative_battle_action", "", List.of()), List.of("判断局势")))
                .thenReturn(new NarrativeResponse(description, null, List.of("判断局势")))
                .thenThrow(NarrativeProviderException.invalidOutput("描写失败", null));
        UUID narrativeTurn = UUID.randomUUID();
        List<JsonNode> narrated = stream(mockMvc, gameId, narrativeTurn,
                Map.of("expectedRevision", 1, "playerInput", playerInput));
        assertEquals(List.of("started", "attempt_failed", "committed", "complete"), eventTypes(narrated));
        JsonNode result = narrated.getLast().path("result");
        assertEquals(description, result.path("narration").asText());
        assertEquals(2, result.at("/game/revision").asInt());
        assertEquals(12, result.at("/game/rulesetState/systems/battle/combatants/1/hp").asInt());
        assertEquals(2, result.at("/game/rulesetState/systems/battle/round").asInt());
        assertEquals("NARRATIVE", result.at("/game/rulesetState/systems/battle/log/0/action").asText());
        assertEquals("ATTACK", result.at("/game/rulesetState/systems/battle/log/1/action").asText());
        assertEquals(33, result.at("/game/rulesetState/player/hpCurrent").asInt());
        int copper = result.at("/game/rulesetState/player/inventory/0/count").asInt();
        performAction(gameId, 1, "narrative_battle_action", Map.of()).andExpect(status().isConflict());

        UUID turnId = UUID.randomUUID();
        Map<String, Object> attack = Map.of("expectedRevision", 2, "choiceId", "attack:enemy-1");
        List<JsonNode> winning = stream(mockMvc, gameId, turnId, attack);
        JsonNode receipt = winning.getLast().path("result");
        assertTrue(receipt.path("receiptOnly").asBoolean());
        assertEquals(3, receipt.at("/game/revision").asInt());
        assertEquals("VICTORY", receipt.at("/game/rulesetState/systems/battle/result").asText());
        assertEquals(3, receipt.at("/game/rulesetState/systems/battle/log").size());
        assertEquals(10, receipt.at("/game/rulesetState/player/xp").asInt());
        assertEquals(copper + 1, receipt.at("/game/rulesetState/player/inventory/0/count").asInt());
        assertFalse(receipt.at("/game/actionChoices").valueStream().anyMatch(c -> c.path("id").asText().startsWith("attack:")));
        assertEquals(receipt, stream(mockMvc, gameId, turnId, attack).getLast().path("result"));
        verify(narrativeProvider, times(13)).respond(any());
        performAction(gameId, 3, "start_battle", Map.of("monsterId", "high")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.player.xp").value(10));
        requestRewind(gameId, narrativeTurn, 4).andExpect(status().isOk())
                .andExpect(jsonPath("$.playerInput").value(playerInput))
                .andExpect(jsonPath("$.game.actionChoices[0].id").value("attack:enemy-1"));
        assertEquals(beforeAction.withRevision(5), gameRepository.load(gameId).orElseThrow());
    }

    /** 验证战术观察、一次暴击、延迟扑击、双方休息和已提交回合的恢复。 */
    @Test
    void mockedWolfBattleUsesPersistentApAndConfirmedTactics() throws Exception {
        String gameId = "greyback-tactics-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "start_battle", Map.of("monsterId", "greyback_wolf")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants.length()").value(2))
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[1].hp").value(48))
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[1].currentAp").value(7));
        assertRejected(gameId, 1, "battle_rest", Map.of(), "行动点已满");
        assertRejected(gameId, 1, "inspect_enemy", Map.of("targetId", "player"), "无效的战斗目标");

        NarrativeResponse inspected = new NarrativeResponse("灰背狼腹侧露出了破绽。", null, List.of("利用破绽攻击"));
        when(narrativeProvider.respond(any()))
                .thenReturn(new NarrativeResponse("你观察灰背狼的弱点。", new ActionIntent("inspect_enemy", "enemy-1", List.of()),
                                List.of("查看它的下一步")),
                        inspected)
                .thenThrow(NarrativeProviderException.invalidOutput("描写失败", null));
        JsonNode observed = stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 1, "playerInput", "观察灰背狼的弱点")).getLast().path("result");
        JsonNode battle = observed.at("/game/rulesetState/systems/battle");
        assertEquals(6, battle.at("/combatants/0/currentAp").asInt());
        assertEquals(48, battle.at("/combatants/1/hp").asInt());
        assertEquals(5, battle.at("/combatants/1/currentAp").asInt());
        assertEquals("READY", battle.at("/tactics/weakness").asText());
        assertEquals("battle_inspected", observed.at("/confirmedEvents/0/type").asText());
        assertTrue(observed.at("/confirmedEvents/0/outcome").asText().contains("腹侧"));

        UUID hitTurn = UUID.randomUUID();
        Map<String, Object> hit = Map.of("expectedRevision", 2, "choiceId", "attack:enemy-1");
        JsonNode receipt = stream(mockMvc, gameId, hitTurn, hit).getLast().path("result");
        battle = receipt.at("/game/rulesetState/systems/battle");
        assertTrue(receipt.path("receiptOnly").asBoolean());
        assertEquals(4, battle.at("/combatants/0/currentAp").asInt());
        assertEquals(31, battle.at("/combatants/0/hp").asInt());
        assertEquals(24, battle.at("/combatants/1/hp").asInt());
        assertEquals(3, battle.at("/combatants/1/currentAp").asInt());
        assertEquals("SPENT", battle.at("/tactics/weakness").asText());
        assertEquals(3, battle.at("/tactics/pendingCharge/releaseRound").asInt());
        assertEquals("battle_critical", receipt.at("/confirmedEvents/0/type").asText());
        assertEquals("battle_charge", receipt.at("/confirmedEvents/2/type").asText());
        assertTrue(receipt.path("narration").asText().contains("后腿发力"));
        MockMvc fresh = MockMvcBuilders.standaloneSetup(new NarrationStreamController(narrativeApplication)).build();
        JsonNode recovered = stream(fresh, gameId, hitTurn, hit).getLast().path("result");
        assertEquals(receipt, recovered);
        verify(narrativeProvider, times(12)).respond(any());

        performAction(gameId, 3, "defend", Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.player.hpCurrent").value(29))
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[0].currentAp").value(2))
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[1].currentAp").value(0))
                .andExpect(jsonPath("$.rulesetState.systems.battle.tactics.pendingCharge").doesNotExist())
                .andExpect(jsonPath("$.confirmedEvents[2].type").value("battle_charge_released"))
                .andExpect(jsonPath("$.confirmedEvents[2].description", containsString("从 5 翻倍至 10")));
        performAction(gameId, 4, "attack", Map.of("targetId", "enemy-1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[1].hp").value(8))
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[1].currentAp").value(3))
                .andExpect(jsonPath("$.confirmedEvents[2].type").value("battle_rest"))
                .andExpect(jsonPath("$.actionChoices.length()").value(2))
                .andExpect(jsonPath("$.actionChoices[0].id").value("battle_rest"));
        assertRejected(gameId, 5, "defend", Map.of(), "行动点不足");
        assertRejected(gameId, 5, "narrative_battle_action", Map.of(), "行动点不足");

        doReturn(new NarrativeResponse("你休息了一回合，灰背狼趁机扑咬。", null, List.of("反击")))
                .when(narrativeProvider).respond(any());
        JsonNode rested = stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 5, "choiceId", "battle_rest")).getLast().path("result");
        assertEquals(3, rested.at("/game/rulesetState/systems/battle/combatants/0/currentAp").asInt());
        assertEquals(26, rested.at("/game/rulesetState/player/hpCurrent").asInt());
        assertEquals(3, rested.at("/confirmedEvents/0/amount").asInt());
        performAction(gameId, 6, "attack", Map.of("targetId", "enemy-1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(7))
                .andExpect(jsonPath("$.rulesetState.systems.battle.result").value("VICTORY"))
                .andExpect(jsonPath("$.rulesetState.player.xp").value(10));
    }

    /** 验证休息按上限实发 AP、保留弱点资格，且再次观察不能重复获得暴击。 */
    @Test
    void restingKeepsWeaknessButRepeatedInspectionDoesNotRearmIt() throws Exception {
        String gameId = "wolf-weakness-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "start_battle", Map.of("monsterId", "greyback_wolf"))
                .andExpect(status().isOk());
        performAction(gameId, 1, "inspect_enemy", Map.of("targetId", "enemy-1"))
                .andExpect(status().isOk());
        performAction(gameId, 2, "battle_rest", Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmedEvents[0].amount").value(2))
                .andExpect(jsonPath("$.rulesetState.systems.battle.combatants[0].currentAp").value(8))
                .andExpect(jsonPath("$.rulesetState.systems.battle.tactics.weakness").value("READY"));
        performAction(gameId, 3, "attack", Map.of("targetId", "enemy-1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmedEvents[0].type").value("battle_critical"))
                .andExpect(jsonPath("$.confirmedEvents[2].type").value("battle_action"))
                .andExpect(jsonPath("$.rulesetState.systems.battle.tactics.pendingCharge").doesNotExist());
        performAction(gameId, 4, "inspect_enemy", Map.of("targetId", "enemy-1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.battle.tactics.weakness").value("SPENT"));
        performAction(gameId, 5, "attack", Map.of("targetId", "enemy-1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmedEvents[0].type").value("battle_action"))
                .andExpect(jsonPath("$.confirmedEvents[0].amount").value(16));
    }

    /** 验证更多行动可架盾应对扑击，并分别扣除背包药剂与基础药水。 */
    @Test
    void mockedBattleChoicesUseShieldAndPotions() throws Exception {
        String gameId = "battle-items-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "create_skill", Map.of("abilityId", "guard", "name", "架盾", "template_id", "skill_guard"))
                .andExpect(status().isOk());
        performAction(gameId, 1, "acquire_item", Map.of("itemName", "山草药剂", "itemCategory", "herbal_draught", "itemTier", "common"))
                .andExpect(status().isOk());
        NarrativeResponse description = new NarrativeResponse("你完成了行动。", null, List.of("观察局势"));
        when(narrativeProvider.respond(any()))
                .thenReturn(new NarrativeResponse("灰背狼靠近。", openWolfEncounter(), List.of("观察局势")), description);
        assertTrue(stream(mockMvc, gameId, UUID.randomUUID(), Map.of("expectedRevision", 2, "playerInput", "沿路前进"))
                .getLast().at("/result/game/rulesetState/systems/battle/retreatOpen").asBoolean());
        performAction(gameId, 3, "attack", Map.of("targetId", "enemy-1")).andExpect(status().isOk());
        performAction(gameId, 4, "attack", Map.of("targetId", "enemy-1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.battle.tactics.pendingCharge.releaseRound").value(3));

        JsonNode shielded = stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 5, "choiceId", "use_skill:guard")).getLast().path("result");
        assertEquals("player", shielded.at("/confirmedEvents/0/target").asText());
        assertEquals(4, shielded.at("/confirmedEvents/0/amount").asInt());
        assertEquals("battle_charge_released", shielded.at("/confirmedEvents/2/type").asText());
        assertEquals(3, shielded.at("/confirmedEvents/2/amount").asInt());
        assertEquals(28, shielded.at("/game/rulesetState/player/hpCurrent").asInt());
        JsonNode remedy = choiceWithLabel(shielded.at("/game/actionChoices"), "使用「山草药剂」（恢复HP 5，SP 0）");
        assertTrue(remedy.at("/presentation/secondary").asBoolean());

        UUID useTurn = UUID.randomUUID();
        Map<String, Object> useRemedy = Map.of("expectedRevision", 6, "choiceId", remedy.path("id").asText());
        JsonNode healed = stream(mockMvc, gameId, useTurn, useRemedy).getLast().path("result");
        assertEquals(5, healed.at("/confirmedEvents/0/amount").asInt());
        assertEquals(33, healed.at("/game/rulesetState/player/hpCurrent").asInt());
        assertEquals(5, healed.at("/game/rulesetState/player/inventory").size());
        assertEquals("行动点不足，撤退需要 2 AP。可选择战斗休息，敌方照常行动。", choiceWithLabel(healed.at("/game/actionChoices"), "撤退")
                .at("/presentation/unavailableReason").asText());
        assertRejected(gameId, 7, "retreat", Map.of(), "行动点不足");

        JsonNode potion = stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 7, "choiceId", "use_item:" + ((ApState) gameRepository.load(gameId).orElseThrow().rulesetState()).inventory().stream().filter(item -> item.name().equals("基础药水")).findFirst().orElseThrow().id())).getLast().path("result");
        assertEquals(1, potion.at("/confirmedEvents/0/amount").asInt());
        assertEquals(1, potion.at("/game/rulesetState/player/inventory/2/count").asInt());
        assertEquals("battle_rest", potion.at("/game/actionChoices/0/id").asText());
        assertEquals(2, potion.at("/game/actionChoices").size());
        verify(narrativeProvider, times(5)).respond(any());
    }

    /** 验证更多行动绑定敌方或自身目标，技能致胜时当轮发放奖励。 */
    @Test
    void mockedBattleChoicesTargetDamageAndSelfHeal() throws Exception {
        String gameId = "battle-abilities-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "create_skill", Map.of("abilityId", "strike", "name", "突刺", "template_id", "skill_single_target_strike"))
                .andExpect(status().isOk());
        performAction(gameId, 1, "create_skill", Map.of("abilityId", "heal", "name", "回春", "template_id", "spell_self_heal"))
                .andExpect(status().isOk());
        performAction(gameId, 2, "start_battle", Map.of("monsterId", "high")).andExpect(status().isOk());
        when(narrativeProvider.respond(any())).thenReturn(new NarrativeResponse("你完成了行动。", null, List.of("继续战斗")));
        JsonNode strike = stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 3, "choiceId", "use_skill:strike")).getLast().path("result");
        assertEquals("enemy-1", strike.at("/confirmedEvents/0/target").asText());
        assertEquals(7, strike.at("/game/rulesetState/systems/battle/combatants/1/hp").asInt());
        JsonNode heal = stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 4, "choiceId", "cast_spell:heal")).getLast().path("result");
        assertEquals("player", heal.at("/confirmedEvents/0/target").asText());
        assertEquals(7, heal.at("/game/rulesetState/player/spCurrent").asInt());
        performAction(gameId, 5, "use_skill", Map.of("abilityId", "strike")).andExpect(status().isOk());
        JsonNode victory = stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 6, "choiceId", "use_skill:strike")).getLast().path("result");
        assertEquals("VICTORY", victory.at("/game/rulesetState/systems/battle/result").asText());
        assertEquals(2, victory.at("/confirmedEvents/0/amount").asInt());
        assertEquals(10, victory.at("/game/rulesetState/player/xp").asInt());
        assertFalse(victory.at("/game/actionChoices").valueStream().anyMatch(c -> c.path("id").asText().startsWith("attack:")));
    }

    /** 撤退受阻后的纠错不能擅自让过回合，只有澄清可以结束本次咨询。 */
    @Test
    void blockedRetreatRetryCannotSpendTurn() throws Exception {
        String gameId = "retreat-clarify-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "start_battle", Map.of("monsterId", "greyback_wolf")).andExpect(status().isOk());
        performAction(gameId, 1, "attack", Map.of("targetId", "enemy-1")).andExpect(status().isOk());
        when(narrativeProvider.respond(any())).thenReturn(
                new NarrativeResponse("尝试离开", new ActionIntent("retreat", "", List.of()), List.of("继续")),
                new NarrativeResponse("先休息", new ActionIntent("battle_rest", "", List.of()), List.of("继续")),
                new NarrativeResponse("退路未确认，下一步怎么做？", null, List.of("观察"), Map.of(), null, "needs_input"));
        List<JsonNode> events = stream(mockMvc, gameId, UUID.randomUUID(),
                Map.of("expectedRevision", 2, "playerInput", "现在能撤退吗？"));
        assertEquals(List.of("started", "attempt_failed", "attempt_failed", "complete"), eventTypes(events));
        assertTrue(events.getLast().at("/result/needsInput").asBoolean());
        assertEquals(2, gameRepository.load(gameId).orElseThrow().revision());
    }

    /** 验证撤退只使用开战确认的退路，且已保存的撤退不会重做或触发扑击。 */
    @Test
    void mockedRetreatRejectsBlockedAndEscapesBeforePounce() throws Exception {
        String blockedGame = "retreat-blocked-" + UUID.randomUUID();
        openApInTown(blockedGame);
        mockMvc.perform(post("/api/games/{gameId}/actions", blockedGame).contentType(APPLICATION_JSON).content("""
                {"expectedRevision":0,"type":"start_battle","arguments":[
                  {"name":"monsterId","type":"text","text":"greyback_wolf"},
                  {"name":"retreatOpen","type":"flag","flag":true}]}
                """)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("退路须由 GM 在开战时确认"));
        performAction(blockedGame, 0, "start_battle", Map.of("monsterId", "greyback_wolf"))
                .andExpect(status().isOk());
        JsonNode blocked = stream(mockMvc, blockedGame, UUID.randomUUID(),
                Map.of("expectedRevision", 1, "choiceId", "retreat")).getLast();
        assertEquals("ENGINE_ACTION_REJECTED", blocked.path("code").asText());
        assertEquals("退路尚未确认畅通。", blocked.path("message").asText());
        mockMvc.perform(get("/api/games/{gameId}", blockedGame)).andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.rulesetState.systems.battle.log.length()").value(0));
        verifyNoInteractions(narrativeProvider);

        String openGame = "retreat-open-" + UUID.randomUUID();
        openApInTown(openGame);
        when(narrativeProvider.respond(any()))
                .thenReturn(new NarrativeResponse("灰背狼挡在前方。", openWolfEncounter(), List.of("观察弱点")),
                        new NarrativeResponse("灰背狼逼近，但身后的道路仍然畅通。", null, List.of("观察弱点")))
                .thenThrow(NarrativeProviderException.invalidOutput("描写失败", null));
        JsonNode opened = stream(mockMvc, openGame, UUID.randomUUID(), "走向林边").getLast().path("result");
        assertTrue(opened.at("/game/rulesetState/systems/battle/retreatOpen").asBoolean());
        performAction(openGame, 1, "attack", Map.of("targetId", "enemy-1")).andExpect(status().isOk());
        performAction(openGame, 2, "attack", Map.of("targetId", "enemy-1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rulesetState.systems.battle.tactics.pendingCharge.releaseRound").value(3));
        UUID retreatTurn = UUID.randomUUID();
        Map<String, Object> retreat = Map.of("expectedRevision", 3, "choiceId", "retreat");
        JsonNode receipt = stream(mockMvc, openGame, retreatTurn, retreat).getLast().path("result");
        assertTrue(receipt.path("receiptOnly").asBoolean());
        assertEquals(4, receipt.at("/game/revision").asInt());
        assertEquals("ESCAPED", receipt.at("/game/rulesetState/systems/battle/result").asText());
        assertEquals(2, receipt.at("/game/rulesetState/systems/battle/combatants/0/currentAp").asInt());
        assertEquals(5, receipt.at("/game/rulesetState/systems/battle/log").size());
        assertTrue(receipt.at("/game/rulesetState/systems/battle/tactics/pendingCharge").isNull());
        assertEquals(31, receipt.at("/game/rulesetState/player/hpCurrent").asInt());
        assertEquals(10, receipt.at("/game/rulesetState/player/spCurrent").asInt());
        assertEquals(2, receipt.at("/game/rulesetState/player/inventory/2/count").asInt());
        assertEquals(0, receipt.at("/game/rulesetState/player/xp").asInt());
        assertEquals(15, receipt.at("/game/rulesetState/player/inventory/0/count").asInt());
        assertEquals("battle_retreated", receipt.at("/confirmedEvents/0/type").asText());
        assertEquals(1, receipt.path("confirmedEvents").size());
        MockMvc fresh = MockMvcBuilders.standaloneSetup(new NarrationStreamController(narrativeApplication)).build();
        assertEquals(receipt, stream(fresh, openGame, retreatTurn, retreat).getLast().path("result"));
        verify(narrativeProvider, times(12)).respond(any());
        performAction(openGame, 4, "start_battle", Map.of("monsterId", "high")).andExpect(status().isOk());
    }

    /** 创建 GM 发起的灰背狼遭遇，确认场景允许撤退。 */
    private static ActionIntent openWolfEncounter() {
        return new ActionIntent("start_battle", "", List.of(
                new ActionIntent.Argument("monsterId", new InitializationValue.Text("greyback_wolf")),
                new ActionIntent.Argument("retreatOpen", new InitializationValue.Flag(true))));
    }

    /** 按显示标签查找某个既有选项，用于读取服务器生成的标识。
     * @param choices 服务器返回的选项数组
     * @param label 要查找的选项显示名称
     */
    private static JsonNode choiceWithLabel(JsonNode choices, String label) {
        for (JsonNode choice : choices) {
            if (label.equals(choice.path("label").asText())) return choice;
        }
        throw new AssertionError("缺少候选行动：" + label);
    }

    /** 验证直接接取只结算一次，遇到过长选项后可以在第十次补全描写。 */
    @Test
    void streamedChoiceUsesTenDescriptionAttemptsWithoutReapplyingAction() throws Exception {
        String gameId = "retry-choice-" + UUID.randomUUID();
        openApInTown(gameId);
        performAction(gameId, 0, "register_npc", Map.of("npcId", "clerk", "npcType", "merchant", "name", "记录员"))
                .andExpect(status().isOk());
        performAction(gameId, 1, "offer_quest", Map.of("questId", "caravan_job", "questTemplateId", "lost_caravan",
                        "questGiverNpcId", "clerk", "questGoal", "调查商队"))
                .andExpect(status().isOk());
        String atLimit = "去医帐问那个归来的先遣队员关于当晚巡逻时看到什么";
        NarrativeResponse tooLong = new NarrativeResponse("记录员替你登记。", null, List.of(atLimit + "？"));
        NarrativeResponse valid = new NarrativeResponse("记录员替你登记。", null, List.of(atLimit, "去医帐问那个归来的先遣队员"));
        List<NarrativeResponse> replies = new ArrayList<>(Collections.nCopies(9, tooLong));
        replies.add(valid);
        when(narrativeProvider.respond(any())).thenAnswer(returnsElementsOf(replies));
        UUID turnId = UUID.randomUUID();
        Map<String, Object> payload = Map.of("expectedRevision", 2, "choiceId", "accept_quest:caravan_job");
        List<JsonNode> events = stream(mockMvc, gameId, turnId, payload);
        assertEquals(List.of("started", "committed"), eventTypes(events.subList(0, 2)));
        assertFailedAttempts(events.subList(2, events.size() - 1), 1, 9);
        assertEquals("complete", events.getLast().path("type").asText());
        assertEquals("ACTIVE", events.getLast().at("/result/game/rulesetState/systems/questLog/0/status").asText());
        assertEquals(3, events.getLast().at("/result/game/revision").asInt());
        assertEquals("记录员替你登记。", events.getLast().at("/result/narration").asText());
        assertEquals(atLimit, events.getLast().at("/result/options/0").asText());
        assertTrue(events.getLast().at("/result/receiptOnly").isBoolean());
        assertFalse(events.getLast().at("/result/receiptOnly").asBoolean());
        MockMvc fresh = MockMvcBuilders.standaloneSetup(new NarrationStreamController(narrativeApplication)).build();
        assertEquals(events.getLast().path("result"), stream(fresh, gameId, turnId, payload).getLast().path("result"));
        ArgumentCaptor<NarrativePrompt> prompts = ArgumentCaptor.forClass(NarrativePrompt.class);
        verify(narrativeProvider, times(10)).respond(prompts.capture());
        assertTrue(prompts.getAllValues().stream().allMatch(prompt -> prompt.singleAttempt()
                && prompt.snapshot().equals(prompts.getValue().snapshot())));
        assertTrue(prompts.getAllValues().get(1).systemInstruction().contains("上一次描写与修正要求"));
    }

    /** 验证第十次才结算时直接返回回执，预算用尽后不再调用模型描写。 */
    @Test
    void streamedNarrationCapsModelCallsEvenWhenTenthAttemptCommits() throws Exception {
        String gameId = "retry-budget-" + UUID.randomUUID();
        openApInTown(gameId);
        NarrativeProviderException invalid = NarrativeProviderException.invalidOutput("格式错误", null);
        when(narrativeProvider.respond(any()))
                .thenThrow(Collections.nCopies(9, invalid).toArray(NarrativeProviderException[]::new))
                .thenReturn(new NarrativeResponse("你一直走到下午。", new ActionIntent("advance_time", "", List.of()),
                        List.of("继续赶路")));
        List<JsonNode> events = stream(mockMvc, gameId, UUID.randomUUID(), "继续走到下午");
        assertEquals("started", events.getFirst().path("type").asText());
        assertFailedAttempts(events.subList(1, events.size() - 2), 1, 9);
        assertEquals(List.of("committed", "complete"), eventTypes(events.subList(events.size() - 2, events.size())));
        assertEquals(1, events.getLast().at("/result/game/revision").asInt());
        assertTrue(events.getLast().at("/result/receiptOnly").asBoolean());
        verify(narrativeProvider, times(10)).respond(any());
    }

    /** 空动作提案只作临时材料，正式归档先保存无变化回执再更新结果正文。 */
    @Test
    void off03ActionlessDraftNeverBecomesHistoryOrScene() throws Exception {
        String gameId = "off03-draft-" + UUID.randomUUID();
        openApInTown(gameId);
        GameInstance<?> before = gameRepository.load(gameId).orElseThrow();
        when(narrativeProvider.respond(any())).thenAnswer(invocation -> {
            NarrativePrompt prompt = invocation.getArgument(0);
            if (!prompt.confirmedOnly()) return new NarrativeResponse("药已喝完，还收了十文。", null, List.of("收钱"), Map.of(),
                    new SceneDescription("fake_scene", "虚构地点", "已经交药的柜台", true));
            assertEquals("none", prompt.snapshot().turnResult().ruleResult());
            assertTrue(prompt.snapshot().turnResult().worldChanges().isEmpty());
            assertTrue(gameRepository.history(gameId).turns().getLast().display().receiptOnly());
            assertFalse(mapper.writeValueAsString(gameRepository.history(gameId)).contains("药已喝完"));
            return new NarrativeResponse("本次还没有交药或收钱，可以继续商量。", null, List.of("继续商量"));
        });
        List<JsonNode> events = stream(mockMvc, gameId, UUID.randomUUID(), "我想先问一问。");
        assertEquals(List.of("started", "committed", "complete"), eventTypes(events));
        assertTrue(events.get(1).at("/result/receiptOnly").asBoolean());
        assertTrue(events.get(1).at("/result/narration").asText().contains("没有确认新的规则变化"));
        assertEquals("本次还没有交药或收钱，可以继续商量。", events.getLast().at("/result/narration").asText());
        assertEquals(before.rulesetState(), gameRepository.load(gameId).orElseThrow().rulesetState());
        assertFalse(mapper.writeValueAsString(gameRepository.history(gameId)).contains("药已喝完"));
        mockMvc.perform(get("/api/games/{gameId}/scene-background", gameId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.typeLabels.fake_scene").doesNotExist());
        verify(narrativeProvider, times(2)).respond(any());
    }

    /** 动作拒绝后回退空动作时，把未执行事实提供给结果描写，不发布回退草稿。 */
    @Test
    void off03RejectedActionThenNullRetainsFailureFacts() throws Exception {
        String gameId = "off03-reject-" + UUID.randomUUID();
        openApInTown(gameId);
        GameInstance<?> before = gameRepository.load(gameId).orElseThrow();
        AtomicInteger proposals = new AtomicInteger();
        when(narrativeProvider.respond(any())).thenAnswer(invocation -> {
            NarrativePrompt prompt = invocation.getArgument(0);
            if (!prompt.confirmedOnly()) return proposals.getAndIncrement() == 0
                    ? new NarrativeResponse("已用药。", new ActionIntent("use_item", "", List.of(new ActionIntent.Argument("itemId", new InitializationValue.Text("missing-item")))), List.of("继续"))
                    : new NarrativeResponse("交易成功，钱药已经交接。", null, List.of("把新药收好"));
            assertEquals("none", prompt.snapshot().turnResult().ruleResult());
            assertTrue(prompt.snapshot().turnResult().lastRejection().explanation().contains("missing-item"));
            assertEquals("ENGINE_ACTION_REJECTED", prompt.snapshot().turnResult().lastRejection().reason());
            return new NarrativeResponse("指定物品不存在，本轮没有用药或交接。", null, List.of("查看背包"));
        });
        List<JsonNode> events = stream(mockMvc, gameId, UUID.randomUUID(), "使用我指定的药。");
        assertEquals(List.of("started", "attempt_failed", "committed", "complete"), eventTypes(events));
        assertEquals(before.rulesetState(), gameRepository.load(gameId).orElseThrow().rulesetState());
        assertFalse(mapper.writeValueAsString(gameRepository.history(gameId)).contains("交易成功"));
        verify(narrativeProvider, times(3)).respond(any());
    }

    /** 只有世界字段变化时也根据实际结果描写，不因引擎事件为空直接发布初稿。 */
    @Test
    void off03WorldOnlyChangeGetsConfirmedDescription() throws Exception {
        String gameId = "off03-world-" + UUID.randomUUID();
        openApInTown(gameId);
        GameInstance<?> before = gameRepository.load(gameId).orElseThrow();
        when(narrativeProvider.respond(any())).thenAnswer(invocation -> {
            NarrativePrompt prompt = invocation.getArgument(0);
            if (!prompt.confirmedOnly()) return new NarrativeResponse("已经到桥头，还拿了新药。", null, List.of("服新药"), Map.of(
                    "location", new InitializationValue.Text("镇东木桥"), "unknown", new InitializationValue.Text("不会生效")));
            assertEquals("none", prompt.snapshot().turnResult().ruleResult());
            assertTrue(prompt.snapshot().turnResult().worldChanges().stream().anyMatch(change -> change.field().equals("location") && change.after().equals("镇东木桥")));
            assertFalse(prompt.snapshot().turnResult().worldChanges().stream().anyMatch(change -> change.field().equals("unknown")));
            return new NarrativeResponse("你走到镇东木桥，没有交接物品。", null, List.of("观察木桥"));
        });
        JsonNode response = mapper.readTree(mockMvc.perform(post("/api/games/{gameId}/narration", gameId).contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("expectedRevision", 0, "playerInput", "走到镇东木桥"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertEquals("你走到镇东木桥，没有交接物品。", response.path("narration").asText());
        assertEquals("镇东木桥", response.at("/game/world/location").asText());
        assertEquals(before.rulesetState(), gameRepository.load(gameId).orElseThrow().rulesetState());
        verify(narrativeProvider, times(2)).respond(any());
    }

    /** 无规则变化回合的描写耗尽时保留可信回执，重连不得重算或重调模型。 */
    @Test
    void off03NoChangeDescriptionExhaustionRecoversReceipt() throws Exception {
        String gameId = "off03-empty-" + UUID.randomUUID();
        openApInTown(gameId);
        GameInstance<?> before = gameRepository.load(gameId).orElseThrow();
        when(narrativeProvider.respond(any())).thenReturn(new NarrativeResponse("十文已经到账。", null, List.of("收好钱")))
                .thenThrow(NarrativeProviderException.invalidOutput("模拟描写失败", null));
        UUID turnId = UUID.randomUUID();
        Map<String, Object> payload = Map.of("expectedRevision", 0, "playerInput", "问一下价格。");
        List<JsonNode> events = stream(mockMvc, gameId, turnId, payload);
        assertFailedAttempts(events.subList(2, events.size() - 1), 2, 10);
        assertTrue(events.getLast().at("/result/receiptOnly").asBoolean());
        assertTrue(events.getLast().at("/result/narration").asText().contains("没有确认新的规则变化"));
        assertFalse(mapper.writeValueAsString(gameRepository.history(gameId)).contains("十文已经到账"));
        assertEquals(before.rulesetState(), gameRepository.load(gameId).orElseThrow().rulesetState());
        MockMvc fresh = MockMvcBuilders.standaloneSetup(new NarrationStreamController(narrativeApplication)).build();
        assertEquals(events.getLast().path("result"), stream(fresh, gameId, turnId, payload).getLast().path("result"));
        verify(narrativeProvider, times(10)).respond(any());
    }

    /** 无动作开场仍需正式描写，建档之前不发布候选正文。 */
    @Test
    void off03OpeningNeverReturnsUnconfirmedDraft() throws Exception {
        String gameId = "off03-opening-" + UUID.randomUUID();
        openApInTown(gameId);
        GameInstance<?> initial = gameRepository.load(gameId).orElseThrow();
        when(narrativeProvider.respond(any())).thenAnswer(invocation -> {
            NarrativePrompt prompt = invocation.getArgument(0);
            if (!prompt.confirmedOnly()) return new NarrativeResponse("开场已送出十枚。", null, List.of("收钱"));
            assertTrue(prompt.snapshot().turnResult() != null);
            return new NarrativeResponse("你站在镇中，尚未交接钱款。", null, List.of("观察四周"));
        });
        assertEquals("你站在镇中，尚未交接钱款。", narrativeApplication.prepareOpening(initial, "zh-CN").narration());
        verify(narrativeProvider, times(2)).respond(any());
        assertEquals(initial, gameRepository.load(gameId).orElseThrow());
    }

    /** 正式描写不能再次结算或把已保存的结果反转成未执行澄清。
     * @param invalidKind 动作、世界更新或澄清三种非法结果
     */
    @ParameterizedTest
    @ValueSource(strings = {"action", "updates", "needs_input"})
    void off03FinalDescriptionCannotSubmitChanges(String invalidKind) throws Exception {
        String gameId = "off03-final-" + UUID.randomUUID();
        openApInTown(gameId);
        GameInstance<?> before = gameRepository.load(gameId).orElseThrow();
        AtomicInteger descriptions = new AtomicInteger();
        when(narrativeProvider.respond(any())).thenAnswer(invocation -> {
            NarrativePrompt prompt = invocation.getArgument(0);
            if (!prompt.confirmedOnly()) return new NarrativeResponse("准备对话。", null, List.of("继续"));
            if (descriptions.getAndIncrement() == 0) return new NarrativeResponse("结果中再次修改。",
                    invalidKind.equals("action") ? new ActionIntent("rest", "", List.of()) : null, List.of("继续"),
                    invalidKind.equals("updates") ? Map.of("location", new InitializationValue.Text("非法地点")) : Map.of(),
                    null, invalidKind.equals("needs_input") ? "needs_input" : "propose");
            return new NarrativeResponse("没有交接，仍在原地。", null, List.of("继续对话"));
        });
        List<JsonNode> events = stream(mockMvc, gameId, UUID.randomUUID(), "问一句话。");
        assertEquals(List.of("started", "committed", "attempt_failed", "complete"), eventTypes(events));
        assertEquals(before.rulesetState(), gameRepository.load(gameId).orElseThrow().rulesetState());
        assertEquals(before.worldState().location(), gameRepository.load(gameId).orElseThrow().worldState().location());
        assertEquals(1, gameRepository.load(gameId).orElseThrow().revision());
        verify(narrativeProvider, times(3)).respond(any());
    }

    /** 验证一段失败事件的类型和连续尝试序号。
     * @param events 模拟流中属于失败尝试的事件片段
     * @param first 起始尝试序号，含该次
     * @param last 结束尝试序号，含该次
     */
    private static void assertFailedAttempts(List<JsonNode> events, int first, int last) {
        assertEquals(Collections.nCopies(last - first + 1, "attempt_failed"), eventTypes(events));
        assertEquals(IntStream.rangeClosed(first, last).boxed().toList(),
                events.stream().map(node -> node.path("attempt").asInt()).toList());
    }

    /** 获取一次模拟文本回合的 SSE 数据。
     * @param client 用于发送请求的 MockMvc 实例
     * @param gameId 本轮所属存档标识
     * @param turnId 重连时复用的回合标识
     * @param input 本轮玩家输入
     */
    private List<JsonNode> stream(MockMvc client, String gameId, UUID turnId, String input) throws Exception {
        return stream(client, gameId, turnId, Map.of("expectedRevision", 0, "playerInput", input));
    }

    /** 获取模拟叙事回合的 SSE 数据，玩家可发送正文或选择服务端行动。
     * @param client 用于发送请求的 MockMvc 实例
     * @param gameId 本轮所属存档标识
     * @param turnId 重连时复用的回合标识
     * @param payload 完整的叙事请求字段
     */
    private List<JsonNode> stream(MockMvc client, String gameId, UUID turnId, Map<String, Object> payload) throws Exception {
        MvcResult opened = client.perform(post("/api/games/{gameId}/narration/turns/{turnId}", gameId, turnId)
                        .accept("text/event-stream").contentType(APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(request().asyncStarted()).andReturn();
        return readSse(client, opened);
    }

    /** 等待模拟 SSE 请求完成并读取按顺序发送的 JSON 事件。
     * @param client 发起请求的 MockMvc 实例
     * @param opened 已进入异步模式的请求结果
     */
    private List<JsonNode> readSse(MockMvc client, MvcResult opened) throws Exception {
        opened.getAsyncResult(8000);
        String response = client.perform(asyncDispatch(opened)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<JsonNode> events = new ArrayList<>();
        for (String line : response.lines().toList()) {
            if (line.startsWith("data:")) events.add(mapper.readTree(line.substring(5)));
        }
        return events;
    }

    /** 取得模拟回合推送的事件顺序。
     * @param events 模拟流收到的事件
     */
    private static List<String> eventTypes(List<JsonNode> events) {
        return events.stream().map(node -> node.path("type").asText()).toList();
    }
    /** 汇总 HTTP 返回背包中的指定类型数量。
     * @param inventory 接口实际返回的背包列表
     * @param type 物品类型
     */
    private static long inventoryCount(JsonNode inventory, String type) {
        return inventory.valueStream().filter(item -> type.equals(item.path("type").asText())).mapToLong(item -> item.path("count").asLong()).sum();
    }

}
