package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.CharacterFixture;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.InitializeWorldRequest;
import com.gameneko.aigame.application.WorldInitializationService;
import com.gameneko.aigame.content.ClasspathContentCatalog;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.CharacterProfile;
import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.engine.EngineResolution;
import com.gameneko.aigame.engine.EngineActionChoice;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import org.junit.jupiter.api.Test;
import com.gameneko.aigame.engine.ActionSource;
import com.gameneko.aigame.engine.SupportedAction;
import org.springframework.core.io.DefaultResourceLoader;
import java.io.IOException;
import java.util.HashMap;
import java.util.Collections;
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
        return engine.onPeriodStarted(engine.initialize(CharacterProfile.defaults(), answers, CharacterFixture.standard()), world()).nextState();
    }

    /** 返回不调用模型的第1天上午世界夹具。 */
    private WorldState world() {
        ClasspathContentCatalog catalog = new ClasspathContentCatalog(mapper, new DefaultResourceLoader());
        return new WorldInitializationService(catalog).initialize(InitializeWorldRequest.defaults("isekai_grey")).startPeriods();
    }

    /** 按事件选择结算指导，合并同一回合的不同说明，不影响普通提案。 */
    @Test
    void scopesGuidanceToConfirmedEvents() {
        ApState state = initial("adventure");
        ConfirmedEvent exchange = new ConfirmedEvent(engine.id(), "npc_exchange_proposed", "待确认");
        ConfirmedEvent use = new ConfirmedEvent(engine.id(), "battle_action", "使用道具", 1, "player", "item",
                Map.of("remainingCount", new InitializationValue.IntegerNumber(0)));
        assertTrue(engine.projectForNarration(state, List.of()).resultGuidance().isEmpty());
        String offer = engine.projectForNarration(state, List.of(exchange)).resultGuidance();
        assertTrue(offer.contains("proposed"));
        assertFalse(offer.contains("remainingCount"));
        String battle = engine.projectForNarration(state, List.of(use)).resultGuidance();
        assertTrue(battle.contains("remainingCount"));
        assertTrue(battle.contains("减伤"));
        assertFalse(battle.contains("proposed"));
    }

    /** 以畅通退路开始一场单怪遭遇。@param state 开战前状态 */
    private ApState start(ApState state) {
        return engine.resolve(state, new ActionIntent("start_battle", "", List.of(
                new ActionIntent.Argument("monsterId", new InitializationValue.Text("charging_attack")),
                new ActionIntent.Argument("retreatOpen", new InitializationValue.Flag(true))))).nextState();
    }

    /** 构造指定额外敌人数的同类型遭遇，校验数量与实例边界。@param extra 额外敌人数 */
    private ActionIntent encounter(int extra) {
        return new ActionIntent("start_battle", "", List.of(
                new ActionIntent.Argument("monsterId", new InitializationValue.Text("charging_attack")),
                new ActionIntent.Argument("others", new InitializationValue.ListValue(mapper.valueToTree(
                        Collections.nCopies(extra, Map.of("monsterId", "charging_attack", "silhouette", "bat")))))));
    }

    /** 用固定开战提案代替模型，检查首名与同伴的缺省剪影、显式选择和非法标识。 */
    @Test
    void bindSilhouettesPerEnemy() {
        ApState before = initial("adventure");
        assertEquals("unknown", start(before).battle().tactics().get("enemy-1").silhouette());
        ActionIntent.Argument monster = new ActionIntent.Argument("monsterId", new InitializationValue.Text("basic_attack"));
        ActionIntent.Argument others = new ActionIntent.Argument("others", new InitializationValue.ListValue(
                mapper.valueToTree(List.of(Map.of("monsterId", "basic_attack"),
                        Map.of("monsterId", "basic_attack", "silhouette", "robot")))));
        for (String key : List.of("slime", "unknown")) {
            ActionIntent intent = new ActionIntent("start_battle", "", List.of(monster,
                    new ActionIntent.Argument("silhouette", new InitializationValue.Text(key)), others));
            ApState state = engine.resolve(before, intent).nextState();
            Map<String, ApBattle.Tactics> tactics = state.battle().tactics();
            assertEquals(key, tactics.get("enemy-1").silhouette());
            assertEquals("unknown", tactics.get("enemy-2").silhouette());
            assertEquals("robot", tactics.get("enemy-3").silhouette());
            assertTrue(new ApRulesetRuntime().project(state).battleGuidance().contains("仅供界面显示"));
        }
        ActionIntent invalid = new ActionIntent("start_battle", "", List.of(monster,
                new ActionIntent.Argument("silhouette", new InitializationValue.Text("invalid"))));
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(before, invalid));
    }

    /** 三敌分别行动，指定目标的观察不会给另外两只提供暴击。 */
    @Test
    void separateTacticsAndTurns() {
        ApState before = initial("adventure");
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(before, encounter(3)));
        ApState state = engine.resolve(before, encounter(2)).nextState();
        assertEquals(4, state.battle().turnOrder().size());
        assertEquals("bat", state.battle().tactics().get("enemy-2").silhouette());
        ApState observed = engine.resolve(state, new ActionIntent("inspect_enemy", "enemy-2", List.of())).nextState();
        assertEquals(4, observed.battle().log().size());
        assertEquals(4, observed.battle().log().stream().map(ApBattle.BattleEvent::actorId).distinct().count());
        assertEquals(ApBattle.Weakness.READY, observed.battle().tactics().get("enemy-2").weakness());
        assertEquals(ApBattle.Weakness.UNSEEN, observed.battle().tactics().get("enemy-1").weakness());
        // 同一初态强制敌方全选普攻，排除待机或姿态差异对整轮防御比较的影响。
        ApBattleRules attacking = new ApBattleRules(mapper.createObjectNode(), () -> 3, () -> 100);
        ApState unguarded = attacking.resolve(state, new ApRulesetRuntime.BattleAction(
                ApBattle.ActionKind.INSPECT, "enemy-2", "", ""), ApContent.empty()).nextState();
        ApState defended = attacking.resolve(state, new ApRulesetRuntime.BattleAction(
                ApBattle.ActionKind.DEFEND, "", "", ""), ApContent.empty()).nextState();
        assertTrue(defended.hpCurrent() > unguarded.hpCurrent());
        assertEquals(3, defended.battle().log().stream().filter(event -> event.action() == ApBattle.ActionKind.ATTACK
                && event.damage() == 1).count());
        assertFalse(defended.battle().currentActor().defending());
        assertEquals(1, defended.battle().log().stream().filter(event -> event.actorId().equals("player")).count());
    }

    /** 目标、档位与预览绑定，客户端不得直接伪造特殊动作。 */
    @Test
    void specialIsBoundToChosenTarget() {
        ApState state = engine.resolve(initial("adventure"), encounter(2)).nextState();
        String option = "强袭｜enemy-2｜与同伴夹击";
        List<EngineActionChoice> choices = state.suggestedChoices(List.of(option));
        List<EngineActionChoice> team = choices.stream().filter(choice -> choice.label().contains("夹击")).toList();
        assertEquals(1, team.size());
        EngineActionChoice choice = team.getFirst();
        assertTrue(choice.label().contains("75%"));
        assertEquals("enemy-2", choice.intent().target());
        assertTrue(state.allowsOptionChange(option, "强袭｜enemy-2｜借坡势猛攻"));
        assertFalse(state.allowsOptionChange(option, "强袭｜enemy-1｜借坡势猛攻"));
        assertFalse(state.allowsOptionChange(option, "决胜｜enemy-2｜借坡势猛攻"));
        assertThrows(IllegalArgumentException.class, () -> engine.validateActionSource(choice.intent(), ActionSource.DIRECT_REQUEST));
        assertThrows(IllegalArgumentException.class, () -> engine.validateActionSource(choice.intent(), ActionSource.NARRATIVE_PROPOSAL));
        ApState after = engine.resolve(state, choice.intent()).nextState();
        assertEquals(state.battle().currentActor().currentAp() - 3, after.battle().currentActor().currentAp());
        assertEquals(4, after.battle().log().size());
        assertTrue(after.battle().combatant("enemy-2").hp() < state.battle().combatant("enemy-2").hp());
        assertEquals(state.battle().combatant("enemy-1").hp(), after.battle().combatant("enemy-1").hp());
    }

    /** 验证全歼判定边界、整场奖励、失败反击及 AP 扣除，固定的是骰值，未替换结算。 */
    @Test
    void finishingManeuverAtThreshold() {
        ApState state = engine.resolve(initial("adventure"), encounter(2)).nextState();
        ApRulesetRuntime.BattleAction action = new ApRulesetRuntime.BattleAction(
                ApBattle.ActionKind.SPECIAL, "enemy-3", "FINISH", "");
        ApBattleRules success = new ApBattleRules(mapper.createObjectNode(), () -> 3, () -> 30);
        ApState before = state;
        assertThrows(IllegalArgumentException.class, () -> success.resolve(before, action, ApContent.empty()));
        String finish = "决胜｜任意｜击落悬石封住敌群";
        assertFalse(state.suggestedChoices(List.of(finish)).stream().anyMatch(choice -> choice.label().contains("决胜")));
        state = engine.resolve(state, new ActionIntent("inspect_enemy", "enemy-2", List.of())).nextState();
        assertTrue(state.suggestedChoices(List.of(finish)).stream().anyMatch(choice -> choice.label().contains("决胜")));
        assertTrue(state.suggestedChoices(List.of()).stream().anyMatch(choice -> choice.label().contains("险攻")));
        int prefix = state.battle().log().size();
        ApState won = success.resolve(state, action, ApContent.empty()).nextState();
        assertEquals(ApBattle.Result.VICTORY, won.battle().result());
        assertEquals(prefix + 1, won.battle().log().size());
        assertEquals(30, won.player().xp() - state.player().xp());
        assertFalse(won.battle().combatants().stream().anyMatch(unit -> !unit.player() && unit.alive()));
        ApBattleRules failure = new ApBattleRules(mapper.createObjectNode(), () -> 3, () -> 31);
        ApState lost = failure.resolve(state, action, ApContent.empty()).nextState();
        assertEquals(prefix + 4, lost.battle().log().size());
        ApBattle.BattleEvent attempt = lost.battle().log().stream()
                .filter(event -> event.action() == ApBattle.ActionKind.SPECIAL).findFirst().orElseThrow();
        assertEquals(0, attempt.damage());
        assertEquals(4, attempt.apCost());
        assertEquals(ApBattle.Result.ACTIVE, lost.battle().result());
    }

    /** 固定敌方决策骰，验证待机无收益、姿态减伤、闪避边界和复查条件。 */
    @Test
    void enemyStancesAndObservation() {
        ApState start = engine.resolve(initial("adventure"), encounter(1)).nextState();
        ApRulesetRuntime.BattleAction inspect = new ApRulesetRuntime.BattleAction(
                ApBattle.ActionKind.INSPECT, "enemy-2", "", "");
        ApRulesetRuntime.BattleAction strike = new ApRulesetRuntime.BattleAction(
                ApBattle.ActionKind.ATTACK, "enemy-2", "", "");
        ApBattleRules wait = new ApBattleRules(mapper.createObjectNode(), () -> 3, () -> 10);
        ApState waiting = wait.resolve(start, inspect, ApContent.empty()).nextState();
        assertTrue(waiting.battle().log().stream().anyMatch(event -> event.actorId().equals("enemy-2")
                && event.action() == ApBattle.ActionKind.WAIT && event.apCost() == 0 && event.damage() == 0));
        assertEquals(start.battle().combatant("enemy-2").currentAp(), waiting.battle().combatant("enemy-2").currentAp());
        assertThrows(IllegalArgumentException.class, () -> wait.resolve(waiting, inspect, ApContent.empty()));
        ApBattleRules dodge = new ApBattleRules(mapper.createObjectNode(), () -> 3, () -> 25);
        ApState dodging = dodge.resolve(start, inspect, ApContent.empty()).nextState();
        assertTrue(dodging.battle().combatant("enemy-2").dodging());
        assertTrue(dodging.battle().canInspect("enemy-2"));
        ApBattleRules boundary = new ApBattleRules(mapper.createObjectNode(), () -> 3, () -> 35);
        ApState missed = boundary.resolve(dodging, strike, ApContent.empty()).nextState();
        assertEquals(dodging.battle().combatant("enemy-2").hp(), missed.battle().combatant("enemy-2").hp());
        ApBattleRules hit = new ApBattleRules(mapper.createObjectNode(), () -> 3, () -> 36);
        ApState landed = hit.resolve(dodging, strike, ApContent.empty()).nextState();
        ApState defending = hit.resolve(start, inspect, ApContent.empty()).nextState();
        assertTrue(defending.battle().combatant("enemy-2").defending());
        ApState blocked = hit.resolve(defending, strike, ApContent.empty()).nextState();
        int hp = start.battle().combatant("enemy-2").hp();
        assertEquals((hp - landed.battle().combatant("enemy-2").hp()) / 2,
                hp - blocked.battle().combatant("enemy-2").hp());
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
        assertEquals(List.of("monsterId", "silhouette", "others", "loot", "retreatOpen"), engine.supportedActions().stream()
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
        assertSame(ready.battle(), engine.projectForNarration(ready, List.of()).state().battle());
        assertSame(done.nextState().battle(), engine.projectForNarration(done.nextState(), done.events()).state().battle());
        assertNull(engine.projectForNarration(done.nextState(), List.of()).state().battle());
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
