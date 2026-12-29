package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.CharacterFixture;
import com.gameneko.aigame.engine.WorldState;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.CharacterProfile;
import com.gameneko.aigame.engine.EngineResolution;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.engine.RulesetResolution;
import com.gameneko.aigame.rulesets.ap.ApBattle.ActionKind;
import com.gameneko.aigame.rulesets.ap.ApBattle.Combatant;
import com.gameneko.aigame.rulesets.ap.ApBattle.CombatStatus;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.AcquireItem;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApEvent;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApInitializationRequest;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.BattleAction;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.LearnAbility;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.AcceptQuest;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.OfferQuest;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ProgressQuest;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.RecordNpcLifeEvent;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.SetNpcStatus;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.StartBattle;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.TickNpcs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.function.IntSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 验证真实模板绑定后的战斗状态、命中和行动前轮转。 */
class ApCombatStatusTests {
    private ObjectNode rules;
    private ApContent content;
    private JsonNode materials;
    private JsonNode defaults;

    /** 加载内置素材和 AP 模板。 */
    @BeforeEach
    void loadContent() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        rules = mapper.createObjectNode();
        defaults = new ApTemplatePolicy(mapper).defaults();
        for (JsonNode rule : defaults) {
            rules.set(rule.path("template_id").asText(), rule);
        }
        try (InputStream input = getClass().getResourceAsStream("/world/templates/isekai.json")) {
            materials = mapper.readTree(input).path("world_template");
            content = ApTemplateContent.configure(materials, rules);
        }
    }

    /** 两种规则来源都能按存档中的实例标识施放同名初始能力。@param builtIn 是否使用内置规则 */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void startingAbilitiesSurviveReload(boolean builtIn) throws IOException {
        ApGameEngineRuntime engine = builtIn ? ApTemplateContent.builtIn(defaults) : new ApGameEngineRuntime(content, materials, rules);
        ObjectNode proposal = CharacterFixture.scholar().putNull("armor").putNull("weapon");
        proposal.withArray("abilities").addObject().put("rule", "spell_damage").put("name", "微光").put("description", "灼伤敌人");
        proposal.withArray("abilities").addObject().put("rule", "skill_guard").put("name", "微光").put("description", "格挡");
        ApState initial = engine.initialize(CharacterProfile.defaults(), engine.defaultInitializationAnswers(), proposal);
        ObjectMapper mapper = new ObjectMapper();
        ApState loaded = mapper.readValue(mapper.writeValueAsBytes(initial), ApState.class);
        assertEquals(initial.spells(), loaded.spells());
        assertEquals(initial.skills(), loaded.skills());
        assertEquals("", loaded.equipment().weaponId());
        assertEquals("", loaded.equipment().armorId());
        String spellId = loaded.spells().getFirst().id();
        assertFalse(spellId.equals(loaded.skills().getFirst().id()));
        ApState battle = engine.resolve(loaded, new ActionIntent("start_battle", "", List.of(
                new ActionIntent.Argument("monsterId", new InitializationValue.Text(builtIn ? "charging_attack" : "greyback_wolf"))))).nextState();
        assertEquals(loaded.strength(), battle.battle().combatant("player").power());
        assertEquals(loaded.constitution() / 3, battle.battle().combatant("player").mitigation());
        ApState cast = engine.resolve(battle, new ActionIntent("cast_spell", spellId, List.of(
                new ActionIntent.Argument("abilityId", new InitializationValue.Text(spellId)),
                new ActionIntent.Argument("targetId", new InitializationValue.Text("enemy-1"))))).nextState();
        assertEquals(loaded.spCurrent() - 3, cast.spCurrent());
    }

    /** 校验属性边界、装备文本、能力数量、重复规则及额外数值。 */
    @Test
    void rejectsUnauthorizedStartingValues() {
        ObjectNode proposal = CharacterFixture.scholar();
        ApStartingKit.read(proposal, rules);
        ObjectNode stats = proposal.withObject("/attributes");
        stats.put("strength", 6).put("intelligence", 17);
        assertThrows(IllegalArgumentException.class, () -> ApStartingKit.read(proposal, rules));
        stats.put("strength", 7).put("intelligence", 16.0);
        assertThrows(IllegalArgumentException.class, () -> ApStartingKit.read(proposal, rules));
        stats.put("intelligence", 16);
        proposal.put("weapon", "木".repeat(ApItem.MAX_NAME_LENGTH + 1));
        assertThrows(IllegalArgumentException.class, () -> ApStartingKit.read(proposal, rules));
        proposal.put("weapon", "木".repeat(ApItem.MAX_NAME_LENGTH));
        ObjectNode first = proposal.withArray("abilities").addObject().put("rule", "unknown").put("name", "松风").put("description", "格挡");
        assertThrows(IllegalArgumentException.class, () -> ApStartingKit.read(proposal, rules));
        first.put("rule", "skill_guard").put("power", 99);
        assertThrows(IllegalArgumentException.class, () -> ApStartingKit.read(proposal, rules));
        first.remove("power");
        ApStartingKit.read(proposal, rules);
        proposal.withArray("abilities").add(first.deepCopy());
        assertThrows(IllegalArgumentException.class, () -> ApStartingKit.read(proposal, rules));
        proposal.withArray("abilities").remove(1);
        proposal.withArray("abilities").add(first.deepCopy().put("rule", "spell_damage")).add(first.deepCopy().put("rule", "spell_self_heal"));
        assertThrows(IllegalArgumentException.class, () -> ApStartingKit.read(proposal, rules));
    }

    /** 测试两类游戏中的内部 NPC、任务和战斗动作，以及敌方自动蓄势与释放。
     * @param builtIn 是否使用无世界模板的 AP 内置规则
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void internalActionsUseTheSameRulesInBothModes(boolean builtIn) {
        ApGameEngineRuntime engine = builtIn ? ApTemplateContent.builtIn(defaults) : new ApGameEngineRuntime(content, materials, rules);
        ApState initial = engine.initialize(CharacterProfile.defaults(), engine.defaultInitializationAnswers(), CharacterFixture.standard());
        ApState withNpc = engine.resolve(initial, new ActionIntent("register_npc", "", List.of(
                new ActionIntent.Argument("npcId", new InitializationValue.Text("guide")),
                new ActionIntent.Argument("name", new InitializationValue.Text("向导")),
                new ActionIntent.Argument("npcType", new InitializationValue.Text(builtIn ? "向导" : "merchant"))))).nextState();
        ApRulesetRuntime runtime = new ApRulesetRuntime(rules);
        ApState recorded = runtime.resolve(withNpc, new RecordNpcLifeEvent("guide", "回到营地", 1)).nextState();
        assertEquals("回到营地", recorded.npcs().getFirst().lifeEvents().getFirst().description());
        ApState marked = runtime.resolve(recorded, new SetNpcStatus("guide", ApNpc.Status.MISSING)).nextState();
        assertEquals(ApNpc.Status.MISSING, marked.npcs().getFirst().status());
        assertEquals("npc_tick", runtime.resolve(marked, new TickNpcs(1L, 2L)).events().getFirst().type());

        ApQuest quest = new ApQuest("road", "查路", "林道", "guide", "确认道路通行", "", ApQuest.Status.AVAILABLE,
                List.of(new ApQuest.Objective("road", "查路", 0, 1)), ApQuest.Reward.fixed(5, 0, 0, 0), new ApQuest.Moment(1, WorldState.Period.MORNING), 0, null, null, "");
        ApState offered = runtime.resolve(withNpc, new OfferQuest(quest)).nextState();
        ApState accepted = runtime.resolve(offered, new AcceptQuest("road")).nextState();
        assertEquals("quest_progress", runtime.resolve(accepted, new ProgressQuest("road", 0, 1)).events().getFirst().type());

        ApState battle = engine.resolve(initial, new ActionIntent("start_battle", "", List.of(
                new ActionIntent.Argument("monsterId", new InitializationValue.Text(builtIn ? "charging_attack" : "greyback_wolf"))))).nextState();
        for (ActionKind kind : List.of(ActionKind.HEAVY, ActionKind.DODGE, ActionKind.FOCUS)) {
            ApState acted = runtime.resolve(battle, new BattleAction(kind, "enemy-1", "", "")).nextState();
            assertEquals(kind, acted.battle().log().getFirst().action());
        }
        ApBattle.Snapshot snapshot = battle.battle();
        Combatant enemy = snapshot.combatant("enemy-1");
        Combatant wounded = enemy.update(enemy.maxHp() / 2, enemy.sp(), enemy.power(), enemy.mitigation(), enemy.currentAp(),
                enemy.guard(), enemy.exposedRounds(), enemy.defending(), enemy.dodging(), enemy.statuses(), enemy.usedAbilities());
        ApState prepared = battle.withSystems(battle.systems().withBattle(snapshot.with(snapshot.round(), snapshot.turnIndex(),
                List.of(snapshot.combatant("player"), wounded), snapshot.log(), true, snapshot.result(), snapshot.tactics())));
        ActionIntent defend = new ActionIntent("defend", "", List.of());
        EngineResolution<ApState> charging = engine.resolve(prepared, defend);
        assertTrue(charging.events().stream().anyMatch(event -> "battle_charge".equals(event.type())));
        EngineResolution<ApState> released = engine.resolve(charging.nextState(), defend);
        assertTrue(released.events().stream().anyMatch(event -> "battle_charge_released".equals(event.type())));
    }

    /** 验证难度只影响毒伤，时长抽取上下界与防御独立。
     * @param difficulty 本局开局难度
     * @param percent 百点最大生命的预期毒伤
     * @param rolls 固定的随机次数边界
     */
    @ParameterizedTest
    @CsvSource({"story, 5, 3", "story, 5, 10", "adventure, 7, 3", "adventure, 7, 10",
            "hard, 8, 3", "hard, 8, 10", "nightmare, 10, 3", "nightmare, 10, 10"})
    void poisonUsesDifficultyPercentAndIndependentDuration(String difficulty, int percent, int rolls) {
        IntSupplier chance = mock(IntSupplier.class);
        when(chance.getAsInt()).thenReturn(rolls);
        ApRulesetRuntime runtime = new ApRulesetRuntime(rules, chance);
        ApState started = runtime.resolve(player(runtime, difficulty).withStartingHealthBonus(68),
                new StartBattle("芦苇滩", "marsh_viper", false), 0, content).nextState();
        RulesetResolution<ApState, ApEvent> result = runtime.resolve(started,
                new BattleAction(ActionKind.DEFEND, "", "", ""), 0, content);
        Combatant player = result.nextState().battle().combatant("player");
        assertEquals(100, player.maxHp());
        assertEquals(99 - percent, player.hp());
        assertFalse(player.defending());
        assertEquals(List.of(new CombatStatus("中毒", ApRulesetRuntime.POISON, percent, rolls - 1)), player.statuses());
        ApEvent tick = result.events().stream().filter(event -> "battle_poison_tick".equals(event.type())).findFirst().orElseThrow();
        assertEquals(percent, tick.amount());
        assertEquals("player", tick.target());
        assertTrue(result.events().stream().anyMatch(event -> event.description().contains("从 5 翻倍至 10")));
        verify(chance).getAsInt();
    }

    /** 验证破绽跨过敌方行动，随后按 2 点基础减免差值结算并消耗。 */
    @Test
    void vulnerabilityAffectsTheNextDirectHit() {
        ApRulesetRuntime runtime = new ApRulesetRuntime(rules, () -> 3);
        String ability = "vulnerability_strike";
        ApState learned = runtime.resolve(player(runtime, "adventure"),
                new LearnAbility(ability, content.abilities().get(ability), "skill_vulnerability_strike"), 0, content).nextState();
        ApState started = runtime.resolve(learned, new StartBattle("林道", "greyback_wolf", false), 0, content).nextState();
        ApBattle.Snapshot battle = started.battle();
        Combatant enemy = battle.combatant("enemy-1");
        Combatant armored = enemy.update(enemy.hp(), enemy.sp(), enemy.power(), 4, enemy.currentAp(),
                0, 0, false, false, List.of(), enemy.usedAbilities());
        ApState prepared = started.withSystems(started.systems().withBattle(battle.with(1, 0,
                List.of(battle.combatant("player"), armored), battle.log(), true, battle.result(), battle.tactics())));
        RulesetResolution<ApState, ApEvent> inflicted = runtime.resolve(prepared,
                new BattleAction(ActionKind.SKILL, "enemy-1", ability, ""), 0, content);
        assertEquals(2, inflicted.events().getFirst().amount());
        assertEquals(1, inflicted.nextState().battle().combatant("enemy-1").statuses().getFirst().duration());
        RulesetResolution<ApState, ApEvent> hit = runtime.resolve(inflicted.nextState(),
                new BattleAction(ActionKind.ATTACK, "enemy-1", "", ""), 0, content);
        assertEquals(28, hit.events().getFirst().amount());
        assertTrue(hit.events().getFirst().description().contains("命中破绽"));
        assertTrue(hit.nextState().battle().combatant("enemy-1").statuses().isEmpty());
        RulesetResolution<ApState, ApEvent> expired = runtime.resolve(inflicted.nextState(),
                new BattleAction(ActionKind.DEFEND, "", "", ""), 0, content);
        assertTrue(expired.nextState().battle().combatant("enemy-1").statuses().isEmpty());
        assertTrue(expired.events().stream().anyMatch(event -> "battle_vulnerability_expired".equals(event.type())));
    }

    /** 验证中毒刷新保留较长时长，解毒剂在后续跳伤前清除中毒。 */
    @Test
    void poisonDoesNotStackAndAntidoteStopsFutureTicks() {
        IntSupplier chance = mock(IntSupplier.class);
        when(chance.getAsInt()).thenReturn(10, 3);
        ApRulesetRuntime runtime = new ApRulesetRuntime(rules, chance);
        ApState equipped = runtime.resolve(player(runtime, "adventure"),
                new AcquireItem(List.of(new ApItem(null, "解毒剂", "consumable", 1,
                        new ApItemEffect(0, 0, true, List.of(), 0, 0, 0), "", 0, 0))), 0, content).nextState();
        ApState active = runtime.resolve(equipped, new StartBattle("芦苇滩", "marsh_viper", false), 0, content).nextState();
        BattleAction defend = new BattleAction(ActionKind.DEFEND, "", "", "");
        ApState firstHit = runtime.resolve(active, defend, 0, content).nextState();
        RulesetResolution<ApState, ApEvent> repeated = runtime.resolve(firstHit, defend, 0, content);
        assertEquals(List.of(new CombatStatus("中毒", ApRulesetRuntime.POISON, 7, 8)),
                repeated.nextState().battle().combatant("player").statuses());
        assertEquals(1, repeated.events().stream().filter(event -> "battle_poison_tick".equals(event.type())).count());
        RulesetResolution<ApState, ApEvent> cured = runtime.resolve(repeated.nextState(),
                new BattleAction(ActionKind.ITEM, "", "", repeated.nextState().inventory().stream().filter(item -> item.name().equals("解毒剂")).findFirst().orElseThrow().id()), 0, content);
        assertTrue(cured.nextState().battle().combatant("player").statuses().isEmpty());
        assertTrue(cured.events().getFirst().description().contains("清除角色异常状态"));
        assertFalse(cured.events().stream().anyMatch(event -> "battle_poison_tick".equals(event.type())));
        assertEquals(equipped.inventory().size() - 1, cured.nextState().inventory().size());
    }

    /** 验证中毒致死时跳过敌方行动，在同一次结算发奖。 */
    @Test
    void poisonEndsBattleAndGrantsRewardsBeforeEnemyCanAct() {
        ((ObjectNode) rules.path("skill_poison_strike").path("parameters")).put("power", 11);
        ApRulesetRuntime runtime = new ApRulesetRuntime(rules, () -> 3);
        String ability = "poison_strike";
        ApState learned = runtime.resolve(player(runtime, "adventure"),
                new LearnAbility(ability, content.abilities().get(ability), "skill_poison_strike"), 0, content).nextState();
        ApState started = runtime.resolve(learned, new StartBattle("林道", "lone_greyback_wolf", false), 0, content).nextState();
        RulesetResolution<ApState, ApEvent> victory = runtime.resolve(started,
                new BattleAction(ActionKind.SKILL, "enemy-1", ability, ""), 0, content);
        assertEquals(ApBattle.Result.VICTORY, victory.nextState().battle().result());
        assertEquals(1, victory.nextState().battle().log().size());
        assertEquals(10, victory.nextState().xp());
        assertTrue(victory.nextState().battle().combatant("enemy-1").statuses().isEmpty());
        assertEquals(List.of("battle_action", "battle_poison_applied", "battle_poison_tick", "battle_victory", "battle_settled"),
                victory.events().stream().map(ApEvent::type).toList());
        assertEquals(1, victory.events().get(2).amount());
    }

    /** 初始化一个战斗测试玩家。
     * @param runtime AP 结算运行时
     * @param difficulty 开局难度标识
     */
    private ApState player(ApRulesetRuntime runtime, String difficulty) {
        return runtime.initialize(new ApInitializationRequest("岚", 20, "未定", CharacterFixture.standard(), difficulty), content);
    }
}
