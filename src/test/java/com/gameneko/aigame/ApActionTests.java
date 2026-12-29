package com.gameneko.aigame;

import com.gameneko.aigame.rulesets.ap.ApInventory;
import com.gameneko.aigame.rulesets.ap.ApItem;
import java.util.List;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.infrastructure.ClasspathGameEngineFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.GameActionService;
import com.gameneko.aigame.application.GameInstanceService;
import com.gameneko.aigame.application.InitializeWorldRequest;
import com.gameneko.aigame.application.WorldInitializationService;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.content.ClasspathContentCatalog;
import com.gameneko.aigame.rulesets.ap.ApContent;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.rulesets.ap.ApGameEngineRuntime;
import com.gameneko.aigame.rulesets.ap.ApQuest;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ApActionTests {
    private final ClasspathContentCatalog catalog = new ClasspathContentCatalog(
            new ObjectMapper(), new DefaultResourceLoader());

    /** 验证开局只初始化餐段，不扣粮也不登记漏餐。 */
    @Test
    void openingMealWindowPreservesInventory() {
        var runtime = new ApRulesetRuntime();
        var initial = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest(
                "旅人", 16, "未定", CharacterFixture.standard(), "adventure"), ApTemplateFixture.confirmed(catalog));

        var world = new WorldInitializationService(catalog).initialize(InitializeWorldRequest.defaults("isekai_grey")).startPeriods();
        var resolution = new ApGameEngineRuntime().onPeriodStarted(initial, world);

        assertEquals(3, initial.player().inventory().foodCount());
        assertEquals(3, resolution.nextState().player().inventory().foodCount());
        assertEquals(0, resolution.nextState().systems().hungerLevel());
        assertEquals(List.of(), resolution.events());
    }

    @Test
    void experienceActionPreservesOverflowAndSupportsMultipleLevels() {
        var runtime = new ApRulesetRuntime();
        var initial = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest(
                "旅人", 16, "未定", CharacterFixture.standard(), "adventure"), ApTemplateFixture.confirmed(catalog));

        var resolution = runtime.resolve(initial, new ApRulesetRuntime.GrantExperience(350));
        var next = resolution.nextState();

        assertEquals(3, next.level());
        assertEquals(50, next.xp());
        assertEquals(300, next.xpToNext());
        assertEquals(2, resolution.events().getFirst().levelsGained());
        assertEquals(350, resolution.events().getFirst().amount());
    }

    @Test
    void experienceActionRejectsZeroOrNegativeAmounts() {
        var runtime = new ApRulesetRuntime();
        var initial = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest(
                "旅人", 16, "未定", CharacterFixture.standard(), "adventure"), ApTemplateFixture.confirmed(catalog));

        assertEquals(false, runtime.validate(initial, new ApRulesetRuntime.GrantExperience(0)).accepted());
        assertThrows(IllegalArgumentException.class,
                () -> runtime.resolve(initial, new ApRulesetRuntime.GrantExperience(-1)));
    }

    @Test
    void learnsCatalogAbilityOnlyWhenPrerequisitesAreMet() {
        var runtime = new ApRulesetRuntime();
        var initial = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest(
                "旅人", 16, "未定", CharacterFixture.standard(), "adventure"), ApTemplateFixture.confirmed(catalog));

        var next = runtime.resolve(initial, new ApRulesetRuntime.LearnAbility("skill_offense"), 0,
                ApTemplateFixture.confirmed(catalog)).nextState();

        assertEquals(1, next.skills().size());
        assertEquals("skill_offense", next.skills().getFirst().id());
        assertThrows(IllegalArgumentException.class, () -> runtime.resolve(next,
                new ApRulesetRuntime.LearnAbility("skill_offense"), 0, ApTemplateFixture.confirmed(catalog)));
    }

    @Test
    void equipsInventoryItemAndUsesPotionThroughTypedActions() {
        var runtime = new ApRulesetRuntime();
        var initial = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest(
                "旅人", 16, "未定", CharacterFixture.standard(), "adventure"), ApTemplateFixture.confirmed(catalog));
        var equipped = runtime.resolve(initial, new ApRulesetRuntime.EquipItem(initial.equipment().weaponId()), 0,
                ApTemplateFixture.confirmed(catalog)).nextState();
        var damaged = equipped.withVitality(10, equipped.spCurrent());
        var healed = runtime.resolve(damaged, new ApRulesetRuntime.UseItem(damaged.inventory().stream().filter(item -> item.effects().requiresMissingHp()).findFirst().orElseThrow().id()), 0,
                ApTemplateFixture.confirmed(catalog)).nextState();

        assertEquals("短剑", equipped.player().inventory().require(equipped.equipment().weaponId()).name());
        assertEquals(20, healed.hpCurrent());
        assertEquals(1, healed.player().inventory().items().stream().filter(item -> item.effects().requiresMissingHp()).mapToLong(ApItem::count).sum());
    }

    /** 验证完成任务会发放奖励定义中的资源和经验，并拒绝重复完成。 */
    @Test
    void completingQuestGrantsResourcesAndExperienceOnce() {
        ApRulesetRuntime runtime = new ApRulesetRuntime();
        ApContent world = ApTemplateFixture.confirmed(catalog);
        ApRulesetRuntime.ApState initial = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest(
                "旅人", 16, "未定", CharacterFixture.standard(), "adventure"), world);
        initial = runtime.resolve(initial, new ApRulesetRuntime.RegisterNpc("guide", "向导", "merchant", "forest", 1), 0, world).nextState();
        ApQuest quest = new ApQuest("quest-1", "商队委托", "forest", "guide", "调查商队", "", ApQuest.Status.AVAILABLE, List.of(),
                ApQuest.Reward.fixed(100, 5, 2, 1), new ApQuest.Moment(1, WorldState.Period.MORNING), 0, null, null, "");
        ApRulesetRuntime.ApState offered = runtime.resolve(initial, new ApRulesetRuntime.OfferQuest(quest), 0, world).nextState();
        ApRulesetRuntime.ApState active = runtime.resolve(offered, new ApRulesetRuntime.AcceptQuest(quest.questId()), 0, world).nextState();
        ApRulesetRuntime.CompleteQuest complete = new ApRulesetRuntime.CompleteQuest(quest.questId(), "guide");
        assertThrows(IllegalArgumentException.class, () -> runtime.resolve(active,
                new ApRulesetRuntime.CompleteQuest(quest.questId(), "other"), 0, world));
        ApRulesetRuntime.ApState next = runtime.resolve(active, complete, 0, world).nextState();

        assertEquals(2, next.level());
        assertEquals(20, next.player().inventory().copper());
        assertEquals(5, next.player().inventory().foodCount());
        assertEquals(3, next.player().inventory().items().stream().filter(item -> item.effects().requiresMissingHp()).mapToLong(ApItem::count).sum());
        assertThrows(IllegalArgumentException.class, () -> runtime.resolve(next, complete, 0, world));
    }

    /** 验证新时段缺粮会施加饥饿，补给结算后立即解除。 */
    /** 有食品也不自动进食，结束未吃的餐段才升级饥饿。 */
    @Test
    void mealWindowChecksMissedMealWithoutAutomaticConsumption() {
        ApRulesetRuntime runtime = new ApRulesetRuntime();
        ApRulesetRuntime.ApState initial = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest(
                "旅人", 16, "未定", CharacterFixture.standard(), "hard"), ApTemplateFixture.confirmed(catalog));
        WorldState world = new WorldInitializationService(catalog).initialize(InitializeWorldRequest.defaults("isekai_grey")).startPeriods();
        ApGameEngineRuntime engine = new ApGameEngineRuntime();
        ApRulesetRuntime.ApState initialized = engine.onPeriodStarted(initial, world).nextState();
        assertEquals(0, initialized.systems().hungerLevel());
        ApRulesetRuntime.ApState hungry = engine.onPeriodStarted(initialized, world.advancePeriod()).nextState();
        assertEquals(initial.player().inventory(), hungry.player().inventory());
        assertEquals(1, hungry.systems().hungerLevel());
        ApItem food = hungry.inventory().stream().filter(item -> item.effects().supplyUnits() > 0).findFirst().orElseThrow();
        ApRulesetRuntime.ApState recovered = engine.resolve(hungry, new ActionIntent("use_item", "", List.of(
                new ActionIntent.Argument("itemId", new InitializationValue.Text(food.id()))))).nextState();
        assertEquals(initial.player().inventory().foodCount() - 1, recovered.player().inventory().foodCount());
        assertEquals(0, recovered.systems().hungerLevel());
        assertEquals(true, recovered.systems().mealSatisfied());
    }

    @Test
    void existingStatusEffectsExpireDuringDailySettlement() {
        var runtime = new ApRulesetRuntime();
        var initial = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest(
                "旅人", 16, "未定", CharacterFixture.standard(), "adventure"), ApTemplateFixture.confirmed(catalog));
        var withStatus = initial.withStatusEffect(new ApRulesetRuntime.StatusEffect("中毒", 2, "HP -1"));

        var next = runtime.resolve(withStatus, new ApRulesetRuntime.AdvanceDay()).nextState();

        assertEquals(1, next.statusEffects().getFirst().duration());
    }

    @Test
    void deadCharactersCannotAdvanceTheDay() {
        var runtime = new ApRulesetRuntime();
        var initial = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest(
                "旅人", 16, "未定", CharacterFixture.standard(), "adventure"));
        var dead = initial.withVitality(0, initial.spCurrent());

        assertEquals(false, runtime.validate(dead, new ApRulesetRuntime.AdvanceDay()).accepted());
        assertThrows(IllegalArgumentException.class, () -> runtime.resolve(dead, new ApRulesetRuntime.AdvanceDay()));
    }

    @Test
    void applicationActionAdvancesRevisionAndWorldDayBeforeSaving() {
        AtomicReference<GameInstance<?>> saved = new AtomicReference<>();
        GameRepository repository = new GameRepository() {
            @Override public Optional<GameInstance<?>> load(String gameId) { return Optional.ofNullable(saved.get()); }
            @Override public void save(GameInstance<?> instance) { saved.set(instance); }
        };
        var instanceService = new GameInstanceService(new WorldInitializationService(catalog), catalog, new com.gameneko.aigame.infrastructure.ClasspathGameEngineFactory(), CharacterFixture.model());
        var initial = instanceService.initialize("demo", InitializeWorldRequest.defaults("isekai_grey"), "ap", apAnswers());
        repository.save(initial);

        @SuppressWarnings("unchecked") GameInstance<ApRulesetRuntime.ApState> updated = (GameInstance<ApRulesetRuntime.ApState>) (GameInstance<?>) new GameActionService(repository, catalog, new com.gameneko.aigame.infrastructure.ClasspathGameEngineFactory()).applyIntent("demo", 0, new com.gameneko.aigame.engine.ActionIntent("advance_day", "", java.util.List.of())).instance();

        assertEquals(1, updated.revision());
        assertEquals(2, updated.worldState().day());
        assertEquals(3, updated.rulesetState().player().inventory().foodCount());
        assertEquals(GameInstance.Lifecycle.ACTIVE, updated.lifecycle());
    }

    /** 验证连续日结继续推进日期、恢复资源并处理缺粮。 */
    @Test
    void applicationDailySettlementPreservesRecoveryAndHungerAcrossDays() {
        AtomicReference<GameInstance<?>> saved = new AtomicReference<>();
        GameRepository repository = new GameRepository() {
            /** 读取本测试的内存存档。
             * @param gameId 测试游戏标识
             */
            @Override public Optional<GameInstance<?>> load(String gameId) { return Optional.ofNullable(saved.get()); }
            /** 保存本测试的内存存档。
             * @param instance 最新权威实例
             */
            @Override public void save(GameInstance<?> instance) { saved.set(instance); }
        };
        GameInstanceService instanceService = new GameInstanceService(new WorldInitializationService(catalog), catalog, new ClasspathGameEngineFactory(), CharacterFixture.model());
        GameInstance<?> opened = instanceService.initialize("daily", InitializeWorldRequest.defaults("isekai_grey"), "ap", apAnswers());
        ApRulesetRuntime.ApState injured = ((ApRulesetRuntime.ApState) opened.rulesetState()).withVitality(5, 0);
        GameInstance<?> initial = opened.withProgress(opened.worldState(), injured);
        repository.save(initial);
        GameActionService actions = new GameActionService(repository, catalog, new ClasspathGameEngineFactory());
        GameInstance<?> updated = initial;
        for (int day = 0; day < 8; day++) {
            GameActionService.AppliedAction settlement = actions.applyIntent(
                    "daily", updated.revision(), new ActionIntent("advance_day", "", List.of()));
            assertEquals(List.of("meal_window_started", "meal_window_started", "advance_day"),
                    settlement.events().stream().map(ConfirmedEvent::type).toList());
            updated = settlement.instance();
        }
        ApRulesetRuntime.ApState state = (ApRulesetRuntime.ApState) updated.rulesetState();
        assertEquals(initial.worldState().day() + 8, updated.worldState().day());
        assertEquals(initial.revision() + 8, updated.revision());
        assertEquals(state.hpMax(), state.hpCurrent());
        assertEquals(state.spMax(), state.spCurrent());
        assertEquals(injured.player().inventory().foodCount(), state.player().inventory().foodCount());
        assertEquals(3, state.systems().hungerLevel());
    }

    @Test
    void applicationExperienceActionPersistsLevelProgression() {
        AtomicReference<GameInstance<?>> saved = new AtomicReference<>();
        GameRepository repository = new GameRepository() {
            @Override public Optional<GameInstance<?>> load(String gameId) { return Optional.ofNullable(saved.get()); }
            @Override public void save(GameInstance<?> instance) { saved.set(instance); }
        };
        var instanceService = new GameInstanceService(new WorldInitializationService(catalog), catalog, new com.gameneko.aigame.infrastructure.ClasspathGameEngineFactory(), CharacterFixture.model());
        repository.save(instanceService.initialize("xp", InitializeWorldRequest.defaults("isekai_grey"), "ap", apAnswers()));

        @SuppressWarnings("unchecked") GameInstance<ApRulesetRuntime.ApState> updated = (GameInstance<ApRulesetRuntime.ApState>) (GameInstance<?>) new GameActionService(repository, catalog, new com.gameneko.aigame.infrastructure.ClasspathGameEngineFactory()).applyIntent("xp", 0,
                new com.gameneko.aigame.engine.ActionIntent("grant_experience", "", java.util.List.of(
                        new com.gameneko.aigame.engine.ActionIntent.Argument("amount", new com.gameneko.aigame.engine.InitializationValue.IntegerNumber(100))))).instance();

        assertEquals(1, updated.revision());
        assertEquals(2, updated.rulesetState().level());
        assertEquals(0, updated.rulesetState().xp());
        assertEquals(200, updated.rulesetState().xpToNext());
    }

    /** 构造 AP 初始化所需的显式测试答案。 */
    private static java.util.Map<String, com.gameneko.aigame.engine.InitializationValue> apAnswers() {
        return java.util.Map.of("characterName", new com.gameneko.aigame.engine.InitializationValue.Text("旅人"),
                "age", new com.gameneko.aigame.engine.InitializationValue.IntegerNumber(16),
                "gender", new com.gameneko.aigame.engine.InitializationValue.Text("未定"),
                "difficulty", new com.gameneko.aigame.engine.InitializationValue.Text("adventure"));
    }
}
