package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.CharacterFixture;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.InitializeWorldRequest;
import com.gameneko.aigame.application.WorldInitializationService;
import com.gameneko.aigame.content.ClasspathContentCatalog;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.ActionSource;
import com.gameneko.aigame.engine.CharacterProfile;
import com.gameneko.aigame.engine.EngineResolution;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.DefaultResourceLoader;
import java.io.IOException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 使用真实引擎验证委托的分期入包和截止时段。 */
class ApQuestTermsTests {
    private final ObjectMapper mapper = new ObjectMapper();
    private final ApGameEngineRuntime engine;

    /** 从本地规则创建测试引擎，不调用外部模型。 */
    ApQuestTermsTests() throws IOException {
        engine = ApTemplateContent.builtIn(new ApTemplatePolicy(mapper).defaults());
    }

    /** 创建默认难度的内置规则玩家并登记当前餐段。
     */
    private ApState initial() {
        Map<String, InitializationValue> answers = engine.defaultInitializationAnswers();

        ApState base = engine.onPeriodStarted(engine.initialize(CharacterProfile.defaults(), answers, CharacterFixture.standard()), world()).nextState();
        return engine.resolve(base, new ActionIntent("register_npc", "", List.of(text("npcId", "alu"), text("name", "阿芦")))).nextState();
    }

    /** 返回不调用模型的第1天上午世界夹具。 */
    private WorldState world() {
        ClasspathContentCatalog catalog = new ClasspathContentCatalog(mapper, new DefaultResourceLoader());
        return new WorldInitializationService(catalog).initialize(InitializeWorldRequest.defaults("isekai_grey")).startPeriods();
    }

    /** 创建文本参数。@param key 字段名 @param value 字段内容 */
    private ActionIntent.Argument text(String key, String value) {
        return new ActionIntent.Argument(key, new InitializationValue.Text(value));
    }

    /** 解析实际委托参数。@param terms 条款 JSON @param type 发布或复合接取 */
    private ActionIntent offer(String terms, String type) throws IOException {
        return new ActionIntent(type, "", List.of(text("questId", "gate"), text("questTitle", "旧闸"),
                text("questGoal", "调查旧闸"), text("questGiverNpcId", "alu"),
                new ActionIntent.Argument("terms", new InitializationValue.ObjectValue(mapper.readTree(terms)))));
    }

    private static final String MIXED = """
        {"advance":[{"name":"银币","type":"currency","count":2,"effects":{}}],
         "completion":[{"name":"银币","type":"currency","count":3,"effects":{}},
                       {"name":"青锋","type":"weapon","count":1,"effects":{},"weaponDamageBonus":3},
                       {"name":"面包","type":"food","count":2,"effects":{"supplyUnits":1}}]}
        """;
    private static final ActionIntent COMPLETE = new ActionIntent("complete_quest", "gate",
            List.of(new ActionIntent.Argument("npcId", new InitializationValue.Text("alu"))));

    /** 验证直执行和复合接取均只发一次，银币独立、装备不自动穿戴、食品不自动食用。
     * @param combined 是否走发布并接取
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void mixedRewards(boolean combined) throws IOException {
        ApState before = initial();
        ApState active = engine.resolve(before, offer(MIXED, combined ? "offer_and_accept_quest" : "offer_quest"), world()).nextState();
        if (!combined) {
            assertEquals(before.player(), active.player());
            ActionIntent choice = engine.actionChoices(active).stream().filter(c -> c.id().equals("accept_quest:gate")).findFirst().orElseThrow().intent();
            active = engine.resolve(active, choice, world()).nextState();
        }
        assertNull(active.questLog().getFirst().due());
        WorldState tomorrow = world().advancePeriod().advancePeriod().advancePeriod();
        ApState saved = engine.onPeriodStarted(active, tomorrow).nextState();
        assertEquals(ApQuest.Status.ACTIVE, saved.questLog().getFirst().status());
        ApItem silver = saved.inventory().stream().filter(i -> i.name().equals("银币")).findFirst().orElseThrow();
        assertEquals(2, silver.count());
        assertEquals(saved, mapper.readValue(mapper.writeValueAsBytes(saved), ApState.class));
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(saved, new ActionIntent("accept_quest", "gate", List.of())));
        ApState done = engine.resolve(saved, COMPLETE, tomorrow).nextState();
        assertEquals(5, done.player().inventory().require(silver.id()).count());
        assertEquals(before.player().inventory().copper(), done.player().inventory().copper());
        assertTrue(done.inventory().stream().anyMatch(i -> i.name().equals("青锋") && i.weaponDamageBonus() == 3));
        assertEquals(before.equipment(), done.equipment());
        assertEquals(before.player().inventory().foodCount() + 2, done.player().inventory().foodCount());
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(done, COMPLETE, tomorrow));
    }

    /** 截止时段内可验收，下一时段只终止一次，已发预付保留。 */
    @Test
    void deadlineAndAbandonment() throws IOException {
        EngineResolution<ApState> publication = engine.resolve(initial(), timedOffer("{\"day\":2,\"period\":\"morning\"}"), world());
        assertTrue(publication.events().stream().anyMatch(event -> event.description().contains("无需返还")
                && event.description().contains("第2天上午结束前有效")));
        ApState offered = publication.nextState();
        ApState active = engine.resolve(offered, new ActionIntent("accept_quest", "gate", List.of()), world()).nextState();
        WorldState due = world().advancePeriod().advancePeriod().advancePeriod();
        assertEquals(ApQuest.Status.COMPLETED, engine.resolve(engine.onPeriodStarted(active, due).nextState(), COMPLETE, due).nextState().questLog().getFirst().status());
        for (ApState prior : List.of(offered, active)) {
            EngineResolution<ApState> expired = engine.onPeriodStarted(prior, due.advancePeriod());
            assertEquals("deadline_expired", expired.nextState().questLog().getFirst().failureReason());
            assertEquals(prior.inventory(), expired.nextState().inventory());
            assertEquals(1, expired.events().stream().filter(e -> e.type().equals("quest_failed")).count());
            assertTrue(engine.onPeriodStarted(expired.nextState(), due.advancePeriod()).events().isEmpty());
        }
        ApState failed = engine.resolve(active, new ActionIntent("fail_quest", "gate", List.of(text("reason", "abandoned")))).nextState();
        assertEquals(active.inventory(), failed.inventory());
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(failed, COMPLETE));
    }

    /** 原例预付十铜，完成另付二十铜。 */
    @Test
    void originalPayment() throws IOException {
        ApState state = initial();
        state = state.withPlayer(state.player().withInventory(ApInventory.supplies(50, 0, 0)));
        String terms = """
          {"advance":[{"name":"铜币","type":"currency","count":10,"effects":{}}],
           "completion":[{"name":"铜币","type":"currency","count":20,"effects":{}}]}
          """;
        ActionIntent proposal = offer(terms, "offer_and_accept_quest");
        ApState active = engine.resolve(state, proposal, world()).nextState();
        assertEquals(60, active.player().inventory().copper());
        assertEquals(80, engine.resolve(active, COMPLETE).nextState().player().inventory().copper());
        assertThrows(IllegalArgumentException.class, () -> engine.validateActionSource(offer(terms,"offer_quest"), ActionSource.DIRECT_REQUEST));
    }

    /** 无预付时只在验收发物品，最后一项溢出不部分发奖。 */
    @Test
    void completionOverflowIsAtomic() throws IOException {
        ApState base = initial();
        base = base.withPlayer(base.player().withInventory(ApInventory.supplies(ApItem.MAX_COUNT, 0, 0)));
        String terms = """
            {"completion":[{"name":"银币","type":"currency","count":1,"effects":{}},
                           {"name":"铜币","type":"currency","count":1,"effects":{}}]}
            """;
        ApState active = engine.resolve(base, offer(terms, "offer_and_accept_quest"), world()).nextState();
        assertEquals(base.player(), active.player());
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(active, COMPLETE, world()));
        assertEquals(ApQuest.Status.ACTIVE, active.questLog().getFirst().status());
        assertEquals(base.player(), active.player());
    }

    /** 接取当天计入一天期限，未接取时不提前计时。 */
    @Test
    void relativeDeadlineStartsOnAcceptance() throws IOException {
        ApState offered = engine.resolve(initial(), timedOffer("{\"days\":1}"), world()).nextState();
        WorldState tomorrow = world().advancePeriod().advancePeriod().advancePeriod();
        ApState available = engine.onPeriodStarted(offered, tomorrow).nextState();
        ApState active = engine.resolve(available, new ActionIntent("accept_quest", "gate", List.of()), tomorrow).nextState();
        assertEquals(new ApQuest.Moment(2, WorldState.Period.EVENING), active.questLog().getFirst().due());
        WorldState late = tomorrow.advancePeriod().advancePeriod().advancePeriod();
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(active, COMPLETE, late));
        assertEquals(ApQuest.Status.FAILED, engine.onPeriodStarted(active, late).nextState().questLog().getFirst().status());
    }

    /** 创建限时发布动作。@param json 独立的期限对象 */
    private ActionIntent timedOffer(String json) throws IOException {
        ActionIntent single = offer(MIXED, "offer_quest");
        List<ActionIntent.Argument> args = new ArrayList<>(single.arguments());
        args.add(new ActionIntent.Argument("deadline", new InitializationValue.ObjectValue(mapper.readTree(json))));
        return new ActionIntent(single.type(), "", args);
    }

    /** 拒绝不完整、混用或越界的期限。@param json 非法期限 */
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"day\":2}", "{\"period\":\"morning\"}", "{\"days\":0}", "{\"days\":1.5}",
            "{\"day\":2,\"period\":\"night\"}", "{\"day\":2,\"period\":\"morning\",\"days\":1}"})
    void malformedDeadline(String json) {
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> engine.resolve(initial(), timedOffer(json), world())).getMessage().contains("deadline"));
    }

    /** 复合接取和批量发布共享单项期限校验，批量中无期限的另一项保持独立。 */
    @Test
    void compoundAndBatchDeadlines() throws IOException {
        ActionIntent first = timedOffer("{\"day\":2,\"period\":\"morning\"}");
        ApState state = initial();
        ApState active = engine.resolve(state, new ActionIntent("offer_and_accept_quest", "", first.arguments()), world()).nextState();
        assertEquals(new ApQuest.Moment(2, WorldState.Period.MORNING), active.questLog().getFirst().due());
        List<ActionIntent.Argument> args = new ArrayList<>();
        for (ActionIntent.Argument field : first.arguments()) {
            args.add(new ActionIntent.Argument(field.name() + "1", field.value()));
        }
        args.add(text("questId2", "bridge"));
        args.add(text("questTitle2", "老桥"));
        args.add(text("questGoal2", "调查老桥"));
        args.add(text("questGiverNpcId2", "alu"));
        ApState batch = engine.resolve(state, new ActionIntent("offer_quests", "", args), world()).nextState();
        assertEquals(active.questLog().getFirst().due(), batch.questLog().getFirst().due());
        assertNull(batch.questLog().getLast().due());
        args.add(new ActionIntent.Argument("deadline2", new InitializationValue.ObjectValue(mapper.readTree("{\"days\":0}"))));
        assertTrue(assertThrows(IllegalArgumentException.class, () ->
                engine.resolve(state, new ActionIntent("offer_quests", "", args), world())).getMessage().contains("第2项委托"));
        assertTrue(state.questLog().isEmpty());
    }

    /** 拒绝错误条款。@param terms 结构错误或包含非法奖励的对象 */
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"dueDay\":2}", "{\"advance\":42}", "{\"totalCopper\":3}",
            "{\"completion\":[{\"name\":\"银币\",\"type\":\"currency\",\"count\":1,\"effects\":{\"hpRecovery\":3}}]}"})
    void malformed(String terms) {
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(initial(), offer(terms, "offer_quest"), world()));
    }
}
