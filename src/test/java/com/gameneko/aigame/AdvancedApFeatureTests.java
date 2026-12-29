package com.gameneko.aigame;

import com.gameneko.aigame.rulesets.ap.ApItem;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.content.ClasspathContentCatalog;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.EngineActionChoice;
import com.gameneko.aigame.engine.EngineResolution;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.engine.PriceModifier;
import com.gameneko.aigame.engine.TimedEvent;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.rulesets.ap.ApBattle;
import com.gameneko.aigame.rulesets.ap.ApContent;
import com.gameneko.aigame.rulesets.ap.ApGameEngineRuntime;
import com.gameneko.aigame.rulesets.ap.ApItemEffect;
import com.gameneko.aigame.rulesets.ap.ApNpc;
import com.gameneko.aigame.rulesets.ap.ApQuest;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdvancedApFeatureTests {
    private final ClasspathContentCatalog catalog = new ClasspathContentCatalog(new ObjectMapper(), new DefaultResourceLoader());
    private final ApRulesetRuntime runtime = new ApRulesetRuntime();

    @Test
    void complexItemEffectsAreAppliedAndConsumed() {
        var state = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest("hero", 16, "", CharacterFixture.standard(), "adventure"), ApTemplateFixture.confirmed(catalog));
        var item = new ApItem(null, "tonic", "consumable", 1, new ApItemEffect(7, 3, true, List.of(new ApItemEffect.StatusApplication("focus", 2, "")), 0, 0, 0), "", 0, 0);
        state = state.withInventory(List.of(item)).withVitality(10, 1).withStatusEffect(new ApRulesetRuntime.StatusEffect("poison", 2, "HP -1"));
        var next = runtime.resolve(state, new ApRulesetRuntime.UseItem(item.id()), 0, ApTemplateFixture.confirmed(catalog)).nextState();
        assertEquals(17, next.hpCurrent());
        assertEquals(4, next.spCurrent());
        assertEquals(1, next.statusEffects().size());
        assertEquals("focus", next.statusEffects().getFirst().name());
        assertEquals(0, next.inventory().size());
    }

    /** 验证结构化目标仍是委托验收的前置条件，奖励只能结算一次。 */
    @Test
    void questLifecycleRequiresObjectivesAndPaysOnce() {
        ApContent content = ApTemplateFixture.confirmed(catalog);
        ApRulesetRuntime.ApState state = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest("hero", 16, "", CharacterFixture.standard(), "adventure"), content);
        state = runtime.resolve(state, new ApRulesetRuntime.RegisterNpc("guide", "向导", "merchant", "forest", 1), 0, content).nextState();
        ApQuest quest = new ApQuest("q1", "Clear", "forest", "guide", "清理道路", "", ApQuest.Status.AVAILABLE,
                List.of(new ApQuest.Objective("wolves", "", 0, 2)), ApQuest.Reward.fixed(50, 7, 1, 0), new ApQuest.Moment(1, WorldState.Period.MORNING), 5, null, null, "");
        state = runtime.resolve(state, new ApRulesetRuntime.OfferQuest(quest), 0, ApTemplateFixture.confirmed(catalog)).nextState();
        state = runtime.resolve(state, new ApRulesetRuntime.AcceptQuest("q1"), 0, ApTemplateFixture.confirmed(catalog)).nextState();
        ApRulesetRuntime.ApState beforeObjectives = state;
        assertThrows(IllegalArgumentException.class, () -> runtime.resolve(beforeObjectives,
                new ApRulesetRuntime.CompleteQuest("q1", "guide"), 0, content));
        state = runtime.resolve(state, new ApRulesetRuntime.ProgressQuest("q1", 0, 2), 0, ApTemplateFixture.confirmed(catalog)).nextState();
        state = runtime.resolve(state, new ApRulesetRuntime.CompleteQuest("q1", "guide"), 0, content).nextState();
        assertEquals(ApQuest.Status.COMPLETED, state.systems().questLog().getFirst().status());
        assertEquals(22, state.player().inventory().copper());
        ApRulesetRuntime.ApState completed = state;
        assertThrows(IllegalArgumentException.class, () -> runtime.resolve(completed, new ApRulesetRuntime.CompleteQuest("q1", "guide"), 0, content));
    }

    @Test
    void npcRelationshipIsBoundedAndInteractionIsRecorded() {
        org.junit.jupiter.api.Assertions.assertTrue(ApTemplateFixture.confirmed(catalog).npcTypes().containsKey("merchant"));
        var state = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest("hero", 16, "", CharacterFixture.standard(), "adventure"), ApTemplateFixture.confirmed(catalog));
        state = runtime.resolve(state, new ApRulesetRuntime.RegisterNpc("n1", "Mara", "merchant", "town", 2), 0, ApTemplateFixture.confirmed(catalog)).nextState();
        for (int i = 0; i < 30; i++) state = runtime.resolve(state, new ApRulesetRuntime.InteractNpc("n1", "trade", ApNpc.InteractionResult.POSITIVE, i, 1), 0, ApTemplateFixture.confirmed(catalog)).nextState();
        assertEquals(100, state.systems().npcs().getFirst().relationship());
        assertEquals(30, state.systems().npcs().getFirst().interactions().size());
    }

    /** 验证确认按最新的双方资产重新校验，库存变化时原报价失效且双方资产不变。 */
    @Test
    void exchangeConfirmationRechecksAssetsAndClearsInvalidProposal() {
        ApContent content = ApTemplateFixture.confirmed(catalog);
        ApRulesetRuntime.ApState state = runtime.initialize(
                new ApRulesetRuntime.ApInitializationRequest("hero", 16, "", CharacterFixture.standard(), "adventure"), content);
        ApItem tonic = new ApItem("山草药剂", "consumable", "", 1);
        state = runtime.resolve(state, new ApRulesetRuntime.RegisterNpc("horn", "霍恩", "merchant", "town", 1), 0, content).nextState();
        ApGameEngineRuntime engine = new ApGameEngineRuntime();
        ApItem copper = state.inventory().stream().filter(item -> item.type().equals("currency")).findFirst().orElseThrow();
        ObjectMapper mapper = new ObjectMapper();
        ActionIntent proposal = new ActionIntent("exchange_with_npc", "", List.of(
                new ActionIntent.Argument("npcId", new InitializationValue.Text("horn")),
                new ActionIntent.Argument("give", new InitializationValue.ListValue(mapper.valueToTree(List.of(Map.of("itemId", copper.id(), "count", 2))))),
                new ActionIntent.Argument("receive", new InitializationValue.ListValue(mapper.valueToTree(List.of(Map.of("name", "山草药剂", "type", "consumable", "count", 1, "effects", Map.of("hpRecovery", 5))))))));
        ApRulesetRuntime.ApState pending = engine.resolve(state, proposal).nextState();
        EngineActionChoice confirmation = engine.actionChoices(pending).getFirst();
        ApRulesetRuntime.ApState changed = pending.withInventory(pending.inventory().stream().filter(item -> !item.type().equals("currency")).toList());
        EngineResolution<ApRulesetRuntime.ApState> result = engine.resolve(changed, confirmation.intent());
        assertEquals("npc_exchange_expired", result.events().getFirst().type());
        assertEquals(changed.player().inventory(), result.nextState().player().inventory());
        assertEquals(changed.inventory(), result.nextState().inventory());
        assertEquals(changed.npcs(), result.nextState().npcs());
        assertTrue(engine.actionChoices(result.nextState()).stream().noneMatch(choice -> choice.confirmation() != null));
    }

    /** 验证按素材开战、叙事行动后自动轮转以及敌方攻击的整数减伤。 */
    @Test
    void battleUsesInitiativeAndIntegerMitigationFormula() {
        var state = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest("hero", 16, "", CharacterFixture.standard(), "adventure"), ApTemplateFixture.confirmed(catalog));
        ApRulesetRuntime.ApState started = runtime.resolve(state, new ApRulesetRuntime.StartBattle("test", "high", false), 0,
                ApTemplateFixture.confirmed(catalog)).nextState();
        var battle = started.systems().battle();
        assertEquals(2, battle.combatants().size());
        assertEquals(battle.turnOrder().getFirst(), battle.currentActor().id());
        var player = battle.combatants().stream().filter(ApBattle.Combatant::player).findFirst().orElseThrow();
        var enemy = battle.combatants().stream().filter(c -> !c.player()).findFirst().orElseThrow();
        assertEquals("high", enemy.monsterType());
        ApRulesetRuntime.ApState acted = runtime.resolve(started,
                new ApRulesetRuntime.BattleAction(ApBattle.ActionKind.NARRATIVE, "", "", ""), 0,
                ApTemplateFixture.confirmed(catalog)).nextState();
        assertEquals(2, acted.systems().battle().log().size());
        assertEquals(enemy.hp(), acted.battle().combatant(enemy.id()).hp());
        assertEquals(player.hp() - 1, acted.hpCurrent());
        assertEquals(player.maxAp() - 1, acted.systems().battle().combatant(player.id()).currentAp());
    }

    @Test
    void worldDeadlineAndPriceAreTypedAndDeterministic() {
        WorldState state = new WorldState("w", "1", 0, null, null, null, null, null, 1, "",
                Map.of(), "", List.of(), List.of(), Map.of(), List.of());
        TimedEvent event = new TimedEvent("e1", "plot", "desc", "answer", "late", 0, 3, 2,
                TimedEvent.Status.ACTIVE, "");
        state = state.schedule(event).resolveTimedEvent("e1", "done");
        assertEquals(TimedEvent.Status.RESOLVED, state.deadlineEvents().getFirst().status());
        state = state.withPriceModifiers(Map.of(PriceModifier.Category.ALL, new PriceModifier("all", 125)));
        assertEquals(125, state.price(100, PriceModifier.Category.FOOD));
    }
}
