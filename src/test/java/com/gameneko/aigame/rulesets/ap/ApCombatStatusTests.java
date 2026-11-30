package com.gameneko.aigame.rulesets.ap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.StartBattle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.function.IntSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 验证真实模板绑定后的战斗状态、命中和行动前轮转。 */
class ApCombatStatusTests {
    private ObjectNode rules;
    private ApContent content;

    /** 加载内置素材和 AP 模板。 */
    @BeforeEach
    void loadContent() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        rules = mapper.createObjectNode();
        for (JsonNode rule : new ApTemplatePolicy(mapper).defaults()) {
            rules.set(rule.path("template_id").asText(), rule);
        }
        try (InputStream input = getClass().getResourceAsStream("/world/templates/isekai.json")) {
            content = ApTemplateContent.configure(mapper.readTree(input).path("world_template"), rules);
        }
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
                new AcquireItem("解毒剂", "antidote", "common", 0), 0, content).nextState();
        ApState active = runtime.resolve(equipped, new StartBattle("芦苇滩", "marsh_viper", false), 0, content).nextState();
        BattleAction defend = new BattleAction(ActionKind.DEFEND, "", "", "");
        ApState firstHit = runtime.resolve(active, defend, 0, content).nextState();
        RulesetResolution<ApState, ApEvent> repeated = runtime.resolve(firstHit, defend, 0, content);
        assertEquals(List.of(new CombatStatus("中毒", ApRulesetRuntime.POISON, 7, 8)),
                repeated.nextState().battle().combatant("player").statuses());
        assertEquals(1, repeated.events().stream().filter(event -> "battle_poison_tick".equals(event.type())).count());
        RulesetResolution<ApState, ApEvent> cured = runtime.resolve(repeated.nextState(),
                new BattleAction(ActionKind.ITEM, "", "", "解毒剂"), 0, content);
        assertTrue(cured.nextState().battle().combatant("player").statuses().isEmpty());
        assertTrue(cured.events().getFirst().description().contains("解除中毒"));
        assertFalse(cured.events().stream().anyMatch(event -> "battle_poison_tick".equals(event.type())));
        assertEquals(2, cured.nextState().inventory().size());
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
        return runtime.initialize(new ApInitializationRequest("岚", 20, "未定", "swordsman", difficulty), content);
    }
}
