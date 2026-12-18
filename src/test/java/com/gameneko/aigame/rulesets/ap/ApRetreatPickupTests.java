package com.gameneko.aigame.rulesets.ap;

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
import com.gameneko.aigame.engine.ActionSource;
import com.gameneko.aigame.engine.SupportedAction;
import org.springframework.core.io.DefaultResourceLoader;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 覆盖分难度餐段、漏餐幂等、主动消费与任务战斗门槛，不替代真实GM验收。 */
class ApRetreatPickupTests {
    private final ObjectMapper mapper = new ObjectMapper();
    private final ApGameEngineRuntime engine;

    /** 从本地规则创建测试引擎，不调用外部模型。 */
    ApRetreatPickupTests() throws IOException {
        engine = ApTemplateContent.builtIn(new ApTemplatePolicy(mapper).defaults());
    }

    /** 创建指定难度的内置规则玩家并登记当前餐段。
     * @param difficulty 叙事、冒险、艰难或噩梦的稳定标识
     */
    private ApState initial(String difficulty) {
        Map<String, InitializationValue> answers = new HashMap<>(engine.defaultInitializationAnswers());
        answers.put("difficulty", new InitializationValue.Text(difficulty));
        return engine.onPeriodStarted(engine.initialize(CharacterProfile.defaults(), answers), world()).nextState();
    }

    /** 返回不调用模型的第1天上午世界夹具。 */
    private WorldState world() {
        ClasspathContentCatalog catalog = new ClasspathContentCatalog(mapper, new DefaultResourceLoader());
        return new WorldInitializationService(catalog).initialize(InitializeWorldRequest.defaults("isekai_grey")).startPeriods();
    }

    /** 以畅通退路开始一场单怪遭遇。@param state 开战前状态 */
    private ApState start(ApState state) {
        return engine.resolve(state, new ActionIntent("start_battle", "", List.of(
                new ActionIntent.Argument("monsterId", new InitializationValue.Text("charging_attack")),
                new ActionIntent.Argument("retreatOpen", new InitializationValue.Flag(true))))).nextState();
    }

    /** 构造野外拾取。@param items 无服务端 ID 的物品清单 */
    private ActionIntent pickup(String items) throws IOException {
        return new ActionIntent("acquire_item", "", List.of(new ActionIntent.Argument("items",
                new InitializationValue.ListValue(mapper.readTree(items)))));
    }

    /** 同名装备绑定新条目，生命值和武器属性按新装备计算。 */
    @Test
    void selectSecondWeapon() throws IOException {
        ApState before = initial("adventure");
        ActionIntent intent = pickup("""
            [{"name":"银币","type":"currency","effects":{},"count":2},
             {"name":"青锋","type":"weapon","effects":{},"count":1,"weaponDamageBonus":2},
             {"name":"青锋","type":"weapon","effects":{},"count":1,"weaponDamageBonus":7},
             {"name":"干苔","type":"food","effects":{"supplyUnits":1},"count":3}]
            """);
        assertThrows(IllegalArgumentException.class, () -> engine.validateActionSource(intent, ActionSource.DIRECT_REQUEST));
        ApState found = engine.resolve(before, intent).nextState();
        ApItem sword = found.inventory().stream().filter(item -> item.weaponDamageBonus() == 7).findFirst().orElseThrow();
        ActionIntent choice = engine.actionChoices(found).stream().filter(c -> c.id().equals("equip_item:" + sword.id())).findFirst().orElseThrow().intent();
        ApState armed = engine.resolve(found, choice).nextState();
        assertEquals(sword.id(), armed.equipment().weaponId());
        assertEquals(armed, mapper.readValue(mapper.writeValueAsBytes(armed), ApState.class));
        assertEquals(armed.strength() + 7, start(armed).battle().combatant("player").power());
        ApState again = engine.resolve(armed, intent).nextState();
        assertEquals(2, again.player().inventory().require(sword.id()).count());
        assertEquals(armed.equipment(), again.equipment());
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(found, new ActionIntent("equip_item", "",
                List.of(new ActionIntent.Argument("itemName", new InitializationValue.Text("青锋"))))));
    }

    /** 非法拾取不能写入清单中的任何物品。 */
    @Test
    void rejectInvalidPickup() throws IOException {
        ApState before = initial("adventure");
        ActionIntent overflow = pickup("""
            [{"name":"毛线","type":"material","count":1,"effects":{}},
             {"name":"铜币","type":"currency","count":1000000000,"effects":{}}]
            """);
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(before, overflow));
        assertFalse(before.inventory().stream().anyMatch(i -> i.name().equals("毛线")));
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(before, pickup("[]")));
        for (String key : List.of("seed", "proposalSeed")) {
            assertThrows(IllegalArgumentException.class, () -> engine.resolve(before, new ActionIntent("acquire_item", "",
                    List.of(overflow.arguments().getFirst(), new ActionIntent.Argument(key, new InitializationValue.IntegerNumber(1))))));
        }
    }

    /** 退路和掉落均在声明中，战斗期间不接受跨地点更新。 */
    @Test
    void exposeRetreatAndProtectLocation() {
        assertEquals(List.of("monsterId", "loot", "retreatOpen"), engine.supportedActions().stream()
                .filter(a -> a.type().equals("start_battle")).findFirst().orElseThrow().parameters().stream()
                .map(SupportedAction.Parameter::name).toList());
        ApState before = initial("adventure");
        ApState battle = start(before);
        for (String key : List.of("location", "region", "visitedLocations")) {
            Map<String, InitializationValue> updates = Map.of(key, new InitializationValue.Text("偏远码头"));
            assertThrows(IllegalArgumentException.class, () -> engine.validateWorldUpdates(battle, world(), updates));
            engine.validateWorldUpdates(before, world(), updates);
        }
        assertTrue(battle.battle().retreatOpen());
    }

    /** 饥饿时有食物可以先吃再休息，不能自动撤退或在撤退后追击。 */
    @Test
    void eatRestRetreat() {
        ApState before = initial("adventure");
        ApState battle = start(before.withSystems(before.systems().withMealState(3, "1:daylight", false)));
        ApItem food = battle.inventory().stream().filter(i -> i.effects().supplyUnits() > 0).findFirst().orElseThrow();
        assertFalse(battle.allowsNarrativeOptions());
        assertTrue(ApBattleRules.retreatBlock(battle).contains(food.name()));
        ActionIntent escape = new ActionIntent("retreat", "", List.of());
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(battle, escape));
        ApState fed = engine.resolve(battle, new ActionIntent("use_item", "", List.of(
                new ActionIntent.Argument("itemId", new InitializationValue.Text(food.id()))))).nextState();
        assertEquals(0, fed.battle().currentActor().currentAp());
        assertTrue(ApBattleRules.retreatBlock(fed).contains("战斗休息"));
        assertTrue(new ApRulesetRuntime().project(fed).battleGuidance().contains("必须先主动战斗休息"));
        assertFalse(fed.allowsNarrativeOptions());
        assertTrue(fed.requiresClarificationAfterRejection(""));
        ApState ready = engine.resolve(fed, new ActionIntent("battle_rest", "", List.of())).nextState();
        EngineResolution<ApState> done = engine.resolve(ready, escape);
        assertEquals(ApBattle.Result.ESCAPED, done.nextState().battle().result());
        assertEquals(ready.hpCurrent(), done.nextState().hpCurrent());
        assertEquals(1, done.events().size());
        assertEquals(ready.battle().currentActor().currentAp() - 2, done.nextState().battle().combatant("player").currentAp());
    }

    /** 无食品让过回合可战败，不能误报撤退。 */
    @Test
    void starvationDefeat() {
        ApState before = initial("adventure");
        ApState hungry = before.withPlayer(before.player().withInventory(ApInventory.empty()))
                .withSystems(before.systems().withMealState(3, "1:daylight", false)).withVitality(1, 0);
        ApState battle = start(hungry);
        assertTrue(ApBattleRules.retreatBlock(battle).contains("无可用食品"));
        ApState lost = engine.resolve(battle, new ActionIntent("battle_rest", "", List.of())).nextState();
        assertEquals(ApBattle.Result.DEFEAT, lost.battle().result());
        assertFalse(lost.battle().active());
        assertFalse(lost.allowsNarrativeOptions());
        assertTrue(engine.actionChoices(lost).isEmpty());
        assertEquals(0, lost.hpCurrent());
    }
}
