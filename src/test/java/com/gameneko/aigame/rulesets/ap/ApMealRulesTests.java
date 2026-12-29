package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.CharacterFixture;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.InitializeWorldRequest;
import com.gameneko.aigame.application.WorldInitializationService;
import com.gameneko.aigame.content.ClasspathContentCatalog;
import com.gameneko.aigame.engine.ActionIntent;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 覆盖分难度餐段、漏餐幂等、主动消费与任务战斗门槛，不替代真实GM验收。 */
class ApMealRulesTests {
    private final ObjectMapper mapper = new ObjectMapper();
    private final ApGameEngineRuntime engine;

    /** 从本地规则创建测试引擎，不调用外部模型。 */
    ApMealRulesTests() throws IOException {
        engine = ApTemplateContent.builtIn(new ApTemplatePolicy(mapper).defaults());
    }

    /** 创建指定难度的内置规则玩家并登记当前餐段。
     * @param difficulty 叙事、冒险、艰难或噩梦的稳定标识
     */
    private ApState initial(String difficulty) {
        Map<String, InitializationValue> answers = new HashMap<>(engine.defaultInitializationAnswers());
        answers.put("difficulty", new InitializationValue.Text(difficulty));
        return engine.onPeriodStarted(engine.initialize(CharacterProfile.defaults(), answers, CharacterFixture.standard()), world()).nextState();
    }

    /** 返回不调用模型的第1天上午世界夹具。 */
    private WorldState world() {
        ClasspathContentCatalog catalog = new ClasspathContentCatalog(mapper, new DefaultResourceLoader());
        return new WorldInitializationService(catalog).initialize(InitializeWorldRequest.defaults("isekai_grey")).startPeriods();
    }

    /** 按当前条目ID提交既有使用动作。
     * @param state 使用前的权威状态
     * @param itemId 明确选定的条目ID
     */
    private EngineResolution<ApState> eat(ApState state, String itemId) {
        return engine.resolve(state, new ActionIntent("use_item", "", List.of(text("itemId", itemId))));
    }

    /** 构造文本参数。
     * @param name 协议字段名
     * @param value 原始文本
     */
    private ActionIntent.Argument text(String name, String value) {
        return new ActionIntent.Argument(name, new InitializationValue.Text(value));
    }

    /** 两餐合并白天，三餐逐时段结算；库存存在也不自动消费，重复调用不重复升级。
     * @param difficulty 被验证的四档难度之一
     */
    @ParameterizedTest
    @ValueSource(strings = {"story", "adventure", "hard", "nightmare"})
    void mealWindowsAndFirstHungerAreAuthoritative(String difficulty) {
        ApState state = initial(difficulty);
        ApInventory original = state.player().inventory();
        WorldState time = world();
        int[] expected = ApMealRules.mealsPerDay(difficulty) == 2 ? new int[]{0, 1, 2, 2, 3, 3} : new int[]{1, 2, 3, 3, 3, 3};
        for (int level : expected) {
            time = time.advancePeriod();
            int before = state.systems().hungerLevel();
            EngineResolution<ApState> result = engine.onPeriodStarted(state, time);
            state = result.nextState();
            assertEquals(level, state.systems().hungerLevel());
            assertEquals(original, state.player().inventory());
            if (!result.events().isEmpty()) {
                assertEquals(new InitializationValue.Flag(before == 0 && level > 0), result.events().getFirst().details().get("firstHunger"));
            }
            assertSame(state, engine.onPeriodStarted(state, time).nextState());
            assertTrue(engine.onPeriodStarted(state, time).events().isEmpty());
        }
    }

    /** 没有任何食品开局也不追罚此前餐次。 */
    @Test
    void openingDoesNotPenalizeOrConsume() {
        ApState empty = initial("hard").withInventory(List.of());
        assertEquals(0, empty.systems().hungerLevel());
        assertEquals("1:morning", empty.systems().mealWindowId());
        assertFalse(empty.systems().mealSatisfied());
        assertTrue(engine.onPeriodStarted(empty, world()).events().isEmpty());
    }

    /** 一份高档食品清除lv3，标记本餐并按实际上限恢复；无参考价或额外入口。 */
    @Test
    void activeFoodClearsAllHungerAndPreservesOtherAssets() {
        ApState state = initial("hard");
        ApItem food = new ApItem("meal", "药膳饭", "food", 2,
                new ApItemEffect(6, 2, false, List.of(), 0, 0, 0, 1, false), "", 0, 0);
        state = state.withPlayer(state.player().withInventory(ApInventory.supplies(60, 0, 3).add(food)))
                .withVitality(state.hpMax() - 1, state.spMax() - 1)
                .withSystems(state.systems().withMealState(3, "1:morning", false));
        EngineResolution<ApState> result = eat(state, food.id());
        ApState after = result.nextState();
        assertEquals(0, after.systems().hungerLevel());
        assertTrue(after.systems().mealSatisfied());
        assertEquals(1, after.player().inventory().require("meal").count());
        assertEquals(60, after.player().inventory().copper());
        assertEquals(3, after.inventory().stream().filter(item -> item.name().equals("基础药水")).findFirst().orElseThrow().count());
        assertEquals(after.hpMax(), after.hpCurrent());
        assertEquals(after.spMax(), after.spCurrent());
        assertTrue(result.events().getFirst().description().contains("饥饿lv3→lv0"));
        assertTrue(result.events().getFirst().description().contains("实际恢复 1 点生命"));
        assertTrue(engine.actionChoices(after).stream().noneMatch(choice -> choice.id().equals("use_item:meal")));
        assertTrue(engine.actionChoices(after).stream().anyMatch(choice -> choice.id().startsWith("use_item:")));
    }

    /** 多吃不预支未来餐次，清除后再次漏餐重新产生首次饥饿事件。 */
    @Test
    void multipleMealsDoNotPrepayFutureAndHungerCanRestart() throws Exception {
        ApState state = initial("adventure");
        ApItem food = state.inventory().stream().filter(item -> item.effects().supplyUnits() > 0).findFirst().orElseThrow();
        state = eat(state, food.id()).nextState();
        state = eat(state, food.id()).nextState();
        WorldState evening = world().advancePeriod().advancePeriod();
        state = engine.onPeriodStarted(state, evening).nextState();
        assertEquals(0, state.systems().hungerLevel());
        assertFalse(state.systems().mealSatisfied());
        EngineResolution<ApState> missed = engine.onPeriodStarted(state, evening.advancePeriod());
        assertEquals(1, missed.nextState().systems().hungerLevel());
        assertEquals(new InitializationValue.Flag(true), missed.events().getFirst().details().get("firstHunger"));
        assertFalse(mapper.valueToTree(missed.nextState().systems()).has("hungry"));
        assertEquals(missed.nextState(), mapper.readValue(mapper.writeValueAsString(missed.nextState()), ApState.class));
    }

    /** 药剂清异常状态不算进食；物品失败不改变等级或本餐完成状态。 */
    @Test
    void medicineAndInvalidItemCannotSatisfyMeal() {
        ApState base = initial("adventure");
        ApState state = base.withVitality(base.hpMax() - 5, base.spMax())
                .withSystems(base.systems().withMealState(3, "1:daylight", false));
        ApItem potion = state.inventory().stream().filter(item -> item.name().equals("基础药水")).findFirst().orElseThrow();
        ApState used = eat(state, potion.id()).nextState();
        assertEquals(3, used.systems().hungerLevel());
        assertFalse(used.systems().mealSatisfied());
        assertThrows(IllegalArgumentException.class, () -> eat(state, "missing"));
        assertEquals(3, state.systems().hungerLevel());
    }

    /** lv3拒绝接取，允许零AP开战。战斗中可花一回合进食，场外进食后能接取。 */
    @Test
    void hungerThreeBlocksQuestAndSetsBattleApToZero() {
        ApState state = initial("adventure");
        state = engine.resolve(state, new ActionIntent("register_npc", "", List.of(text("npcId", "shao"), text("name", "邵四娘")))).nextState();
        ApQuest quest = new ApQuest("letter", "送信到镇东", "镇东", "shao", "送信后汇报", "", ApQuest.Status.AVAILABLE,
                List.of(), ApQuest.Reward.none(), new ApQuest.Moment(1, WorldState.Period.MORNING), 0, null, null, "");
        ApState hungry = state.withSystems(state.systems().withQuest(quest).withMealState(3, "1:daylight", false));
        ActionIntent accept = new ActionIntent("accept_quest", "letter", List.of());
        ActionIntent battle = new ActionIntent("start_battle", "", List.of(text("monsterId", "charging_attack")));
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(hungry, accept));
        ApState fighting = engine.resolve(hungry, battle).nextState();
        assertTrue(fighting.battle().active());
        assertEquals(0, fighting.battle().currentActor().maxAp());
        assertEquals(0, fighting.battle().currentActor().currentAp());
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(fighting, new ActionIntent("defend", "", List.of())));
        ApState rested = engine.resolve(fighting, new ActionIntent("battle_rest", "", List.of())).nextState();
        assertEquals(0, rested.battle().currentActor().currentAp());
        assertTrue(engine.actionChoices(hungry).stream().filter(choice -> choice.id().startsWith("accept_quest:")).allMatch(choice -> choice.presentation().unavailableReason().contains("lv3")));
        assertEquals(ApQuest.Status.AVAILABLE, hungry.systems().questLog().getFirst().status());
        assertTrue(engine.project(hungry).hungerEffect().contains("本次未执行"));
        assertTrue(engine.project(hungry).mealRules().contains("不自动扣粮"));
        ApItem food = hungry.inventory().stream().filter(item -> item.effects().supplyUnits() > 0).findFirst().orElseThrow();
        ApState afterMeal = eat(fighting, food.id()).nextState();
        assertEquals(0, afterMeal.systems().hungerLevel());
        assertEquals(hungry.getBaseBattleAp(), afterMeal.battle().currentActor().maxAp());
        assertEquals(0, afterMeal.battle().currentActor().currentAp());
        ApState fed = eat(hungry, food.id()).nextState();
        assertEquals(ApQuest.Status.ACTIVE, engine.resolve(fed, accept).nextState().systems().questLog().getFirst().status());
        assertTrue(engine.resolve(fed, battle).nextState().battle().active());
        assertEquals(3, hungry.systems().hungerLevel());
    }

    /** 组合发布接取失败时不留下半项委托，旧版等待专用动作也不再公开。 */
    @Test
    void compositeAcceptanceAndFoodChoicesHaveNoBypass() {
        ApState base = initial("adventure");
        base = engine.resolve(base, new ActionIntent("register_npc", "", List.of(text("npcId", "shao"), text("name", "邵四娘")))).nextState();
        ApState state = base.withSystems(base.systems().withMealState(3, "1:daylight", false));
        ActionIntent offerAndAccept = new ActionIntent("offer_and_accept_quest", "", List.of(text("questId", "new-letter"),
                text("questGiverNpcId", "shao"), text("questTitle", "送信"), text("questGoal", "到镇东送信")));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> engine.resolve(state, offerAndAccept, world())).getMessage().contains("lv3"));
        assertTrue(state.systems().questLog().isEmpty());
        assertTrue(engine.supportedActions().stream().noneMatch(action -> action.type().equals("wait")));
    }

    /** lv1不减AP，lv2能在有效上限内休息；战斗进食解除上限但不赠送AP。
     * @param level 用于入战的饥饿等级，1或2
     */
    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void battleRestAndFoodRespectEffectiveAp(int level) {
        Map<String, InitializationValue> answers = new HashMap<>(engine.defaultInitializationAnswers());
        ApState base = engine.onPeriodStarted(engine.initialize(CharacterProfile.defaults(), answers, CharacterFixture.agile()), world()).nextState();
        assertEquals(9, base.getBaseBattleAp());
        ApState state = base.withSystems(base.systems().withMealState(level, "1:daylight", false));
        state = engine.resolve(state, new ActionIntent("start_battle", "", List.of(text("monsterId", "charging_attack")))).nextState();
        ApBattle.Combatant player = state.battle().combatants().stream().filter(ApBattle.Combatant::player).findFirst().orElseThrow();
        assertEquals(level == 1 ? state.getBaseBattleAp() : Math.max(1, state.getBaseBattleAp() / 2), player.maxAp());
        List<ApBattle.Combatant> units = state.battle().combatants().stream().map(unit -> unit.player() ? unit.withAp(0) : unit).toList();
        state = state.withSystems(state.systems().withBattle(new ApBattle.Snapshot(state.battle().round(), 0,
                state.battle().turnOrder(), units, state.battle().log(), true, state.battle().result(), state.battle().encounterName(), state.battle().tactics(), false)));
        state = engine.resolve(state, new ActionIntent("battle_rest", "", List.of())).nextState();
        player = state.battle().combatants().stream().filter(ApBattle.Combatant::player).findFirst().orElseThrow();
        assertEquals(Math.min(3, player.maxAp()), player.currentAp());
        int beforeAp = player.currentAp();
        ApItem food = state.inventory().stream().filter(item -> item.effects().supplyUnits() > 0).findFirst().orElseThrow();
        state = eat(state, food.id()).nextState();
        player = state.battle().combatants().stream().filter(ApBattle.Combatant::player).findFirst().orElseThrow();
        assertEquals(state.getBaseBattleAp(), player.maxAp());
        assertEquals(beforeAp - 1, player.currentAp());
        assertEquals(0, state.systems().hungerLevel());
        assertTrue(state.systems().mealSatisfied());
    }
}
