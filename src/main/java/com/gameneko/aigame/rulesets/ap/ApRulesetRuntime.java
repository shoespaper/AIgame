package com.gameneko.aigame.rulesets.ap;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.gameneko.aigame.rulesets.ap.ApContent.AbilityMechanic;
import com.gameneko.aigame.rulesets.ap.ApContent.AbilityDefinition;
import com.gameneko.aigame.rulesets.ap.ApContent.DifficultyDefinition;
import com.gameneko.aigame.engine.ActionValidation;
import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.engine.GameState;
import com.gameneko.aigame.engine.RulesetResolution;
import com.gameneko.aigame.engine.RulesetRuntime;

import java.util.ArrayList;
import java.util.List;
import com.gameneko.aigame.engine.EngineActionChoice;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;

/** 执行 AP 规则，使用不可变状态和类型化事件记录结算结果。 */
public final class ApRulesetRuntime implements RulesetRuntime<ApRulesetRuntime.ApState, ApRulesetRuntime.ApAction,
        ApRulesetRuntime.ApEvent, ApRulesetRuntime.ApProjection> {
    private static final Map<String, Archetype> ARCHETYPES = Map.of(
            "swordsman", new Archetype(14, 12, 8, 12, 9, 9, "短剑", "+2", "皮背心"),
            "mage", new Archetype(7, 10, 16, 8, 14, 10, "学徒法杖", "+1", "法袍"),
            "ranger", new Archetype(11, 15, 10, 10, 12, 9, "短弓", "+1", "轻便布衣"),
            "alchemist", new Archetype(9, 10, 15, 9, 11, 13, "投石索", "+1", "工作围裙"));
    private static final Archetype DEFAULT = new Archetype(10, 10, 10, 10, 10, 10, "铁匕首", "+2", "旅行衫");
    private static final Map<String, DifficultyDefinition> DEFAULT_DIFFICULTIES = Map.of(
            "story", new DifficultyDefinition(50, 5, 3, 2, "叙事", "敌人很软，钱好赚，很少真的会死。用来讲故事。", 70, 70, 50, 150, 130, 5),
            "adventure", new DifficultyDefinition(15, 3, 2, 0, "冒险", "标准难度。会受伤，会缺钱，走错一步可能就没了。", 100, 100, 100, 100, 100, 7),
            "hard", new DifficultyDefinition(5, 2, 1, -1, "艰难", "敌人更硬更狠，战利品更少。每一场都要算。", 140, 130, 130, 120, 80, 8),
            "nightmare", new DifficultyDefinition(0, 1, 0, -2, "噩梦", "敌人远超同阶。能活下来就是运气。", 200, 180, 160, 150, 50, 10));
    static final String POISON = "poison";
    static final String VULNERABILITY = "vulnerability";
    private static final int POISON_MIN_TICKS = 3;
    private static final int POISON_MAX_TICKS = 10;
    private final ApBattleRules battleRules;
    private final boolean freeNpcTypes;

    /** 创建用于 AP 底层动作的运行时。 */
    public ApRulesetRuntime() {
        this(MissingNode.getInstance());
    }

    /** 创建使用已登记规则结算模板能力的运行时。
     * @param rules 按稳定标识索引的 AP 模板，未登记时为缺失节点
     */
    ApRulesetRuntime(JsonNode rules) {
        this(rules, false);
    }

    /** 创建允许或限制 NPC 角色类型的 AP 运行时。
     * @param rules 按稳定标识索引的结算规则
     * @param freeNpcTypes 无世界模板时允许 GM 自定 NPC 的显示类别
     */
    ApRulesetRuntime(JsonNode rules, boolean freeNpcTypes) {
        this(rules, () -> ThreadLocalRandom.current().nextInt(POISON_MIN_TICKS, POISON_MAX_TICKS + 1), freeNpcTypes);
    }

    /** 创建使用指定抽取器的规则运行时。
     * @param rules 已登记的规则模板
     * @param poisonDuration 独立于难度的中毒时长抽取器，返回 3 至 10
     */
    ApRulesetRuntime(JsonNode rules, IntSupplier poisonDuration) {
        this(rules, poisonDuration, false);
    }

    /** 创建持有规则、随机源和 NPC 类型约束的运行时。
     * @param rules 已登记的规则定义
     * @param poisonDuration 中毒时长抽取器，返回 3 至 10
     * @param freeNpcTypes 是否允许自定 NPC 的显示类别
     */
    private ApRulesetRuntime(JsonNode rules, IntSupplier poisonDuration, boolean freeNpcTypes) {
        this.battleRules = new ApBattleRules(rules, poisonDuration);
        this.freeNpcTypes = freeNpcTypes;
    }

    @Override public String id() { return "ap"; }
    @Override public String version() { return "baseline-1"; }

    public ApState initialize(ApInitializationRequest request) {
        return initialize(request, null);
    }

    /** 返回 AP 引擎拥有的难度配置。
     * @return 按难度标识索引的配置
     */
    static Map<String, DifficultyDefinition> difficultyPresets() {
        return DEFAULT_DIFFICULTIES;
    }

    /** 按职业和有效难度创建 AP 初始角色状态。
     * @param request 角色身份、职业标识和难度标识
     * @param content 世界书与模板的合并内容，可为空
     * @return 初始 AP 角色状态
     */
    public ApState initialize(ApInitializationRequest request, ApContent content) {
        if (request == null) throw new IllegalArgumentException("AP initialization input is required");
        String archetype = request.archetype() == null ? "swordsman" : request.archetype().toLowerCase().trim();
        Archetype preset = ARCHETYPES.getOrDefault(archetype, DEFAULT);
        String difficulty = request.difficulty() == null ? "adventure" : request.difficulty().toLowerCase().trim();
        DifficultyDefinition diff = difficultyPresets().get(difficulty);
        if (diff == null) throw new IllegalArgumentException("Unknown difficulty: " + difficulty);
        int hp = 20 + preset.constitution();
        int sp = 6 + Math.floorDiv(preset.intelligence(), 2);
        Talent talent = content == null ? null : content.talents().entrySet().stream().findFirst()
                .map(entry -> new Talent(entry.getKey(), entry.getValue().name(), entry.getValue().description(), false)).orElse(null);
        int armorBonus = switch (archetype) { case "swordsman" -> 1; case "mage", "ranger", "alchemist" -> 0; default -> 1; };
        ApItem weapon = new ApItem(preset.weapon(), "weapon", preset.damage(), 1);
        ApItem armor = new ApItem(null, preset.armor(), "armor", 1, ApItemEffect.none(), "", 0, armorBonus);
        ApInventory starting = ApInventory.supplies(diff.startingCopper(), diff.startingRations(), diff.startingPotions())
                .add(weapon).add(armor);
        return new ApState(new ApPlayer(request.characterName(), request.age(), request.gender(), archetype, difficulty,
                1, 0, 100, preset.strength(), preset.dexterity(), preset.constitution(), preset.intelligence(),
                preset.wisdom(), preset.charisma(), hp, hp, sp, sp,
                starting, new Equipment(weapon.id(), armor.id()), talent,
                List.of(), List.of(), List.of()), ApSystems.empty());
    }

    @Override public ActionValidation validate(ApState state, ApAction action) { return validate(state, action, null); }

    /** 检查类型化 AP 动作是否能在当前状态执行。
     * @param state 当前 AP 状态
     * @param action 待检查的动作
     * @param content 已确认世界素材，可为空
     */
    public ActionValidation validate(ApState state, ApAction action, ApContent content) {
        if (state == null || action == null) return ActionValidation.reject("State and action are required");
        if (state.hpCurrent() <= 0) return ActionValidation.reject("Character is not alive");
        if (action instanceof SupplyEvent supply) return supply.rations() >= 0 ? ActionValidation.accept() : ActionValidation.reject("补给数量无效");
        if (action instanceof LearnAbility learn) {
            AbilityDefinition definition = learn.definition() != null ? learn.definition() : content == null ? null : content.abilities().get(learn.abilityId());
            if (definition == null) return ActionValidation.reject("Unknown ability");
            if (state.hasAbility(learn.abilityId())) return ActionValidation.reject("Ability already learned");
            for (Map.Entry<String, Integer> requirement : definition.prerequisites().entrySet())
                if (state.attribute(requirement.getKey()) < requirement.getValue()) return ActionValidation.reject("Prerequisite not met: " + requirement.getKey());
            return ActionValidation.accept();
        }
        if (action instanceof EquipItem equip) {
            return state.inventory().stream().anyMatch(item -> item.id().equals(equip.itemId())
                    && ("weapon".equals(item.type()) || "armor".equals(item.type())))
                    ? ActionValidation.accept() : ActionValidation.reject("请指定当前背包中的武器或护甲条目 ID");
        }
        if (action instanceof UseItem use) {
            try { ApItemUseRules.requireUsable(state.player(), use.itemId()); return ActionValidation.accept(); }
            catch (IllegalArgumentException failure) { return ActionValidation.reject(failure.getMessage()); }
        }
        if (action instanceof GrantExperience grant) return grant.amount() > 0 ? ActionValidation.accept() : ActionValidation.reject("Experience must be positive");
        if (action instanceof Rest || action instanceof AdvanceDay) {
            return state.battle() == null || !state.battle().active()
                    ? ActionValidation.accept() : ActionValidation.reject("战斗中不能休息或推进日期");
        }
        if (action instanceof OfferQuest offer) {
            if (offer.quest() == null || state.systems().questLog().stream().anyMatch(q -> q.questId().equals(offer.quest().questId()))) {
                return ActionValidation.reject("Quest already exists");
            }
            return canInteractWithNpc(state, offer.quest().questGiverNpcId())
                    ? ActionValidation.accept() : ActionValidation.reject("委托人未登记或当前不可互动");
        }
        if (action instanceof AcceptQuest && state.systems().hungerLevel() == 3) return ActionValidation.reject("饥饿lv3，不能接取新任务；可以先交谈、购买或主动进食");
        if (action instanceof AcceptQuest accept) {
            ApQuest q = quest(state, accept.questId(), ApQuest.Status.AVAILABLE);
            if (q == null) return ActionValidation.reject("Quest is not available");
            return canInteractWithNpc(state, q.questGiverNpcId()) ? ActionValidation.accept() : ActionValidation.reject("委托人当前不可互动");
        }
        if (action instanceof ProgressQuest progress) {
            ApQuest current = quest(state, progress.questId(), ApQuest.Status.ACTIVE);
            return current != null && progress.amount() > 0 && progress.objectiveIndex() >= 0
                    && progress.objectiveIndex() < current.objectives().size()
                    ? ActionValidation.accept() : ActionValidation.reject("Quest progress is invalid");
        }
        if (action instanceof CompleteQuest complete) {
            ApQuest current = quest(state, complete.questId(), ApQuest.Status.ACTIVE);
            if (current == null || current.objectives().stream().anyMatch(objective -> !objective.complete())) {
                return ActionValidation.reject("Quest is not active or objectives are incomplete");
            }
            if (!current.questGiverNpcId().equals(complete.npcId())) return ActionValidation.reject("验收人与绑定的委托人不一致");
            return canInteractWithNpc(state, complete.npcId())
                    ? ActionValidation.accept() : ActionValidation.reject("委托人未登记或当前不可互动");
        }
        if (action instanceof FailQuest fail) return quest(state, fail.questId(), ApQuest.Status.ACTIVE) != null ? ActionValidation.accept() : ActionValidation.reject("Quest is not active");
        if (action instanceof RegisterNpc npc) return npc.npcId() != null && !npc.npcId().isBlank() && npc.name() != null && !npc.name().isBlank()
                && (freeNpcTypes || content == null || content.npcTypes().containsKey(npc.npcType()))
                && state.systems().npcs().stream().noneMatch(value -> value.npcId().equals(npc.npcId()))
                ? ActionValidation.accept() : ActionValidation.reject("NPC data is invalid or type is unknown");
        if (action instanceof InteractNpc interact) {
            ApNpc current = npc(state, interact.npcId());
            return current != null && current.status() == ApNpc.Status.ACTIVE
                    && interact.action() != null && !interact.action().isBlank()
                    ? ActionValidation.accept() : ActionValidation.reject("NPC 不可交谈或互动无效");
        }
        if (action instanceof ExchangeWithNpc exchange) {
            try {
                ApExchangeRules.resolve(state, exchange);
                return ActionValidation.accept();
            } catch (IllegalArgumentException exception) {
                return ActionValidation.reject(exception.getMessage());
            }
        }
        if (action instanceof RecordNpcLifeEvent lifeEvent) return npc(state, lifeEvent.npcId()) != null && lifeEvent.description() != null && !lifeEvent.description().isBlank() ? ActionValidation.accept() : ActionValidation.reject("NPC life event is invalid");
        if (action instanceof SetNpcStatus update) return npc(state, update.npcId()) != null && update.status() != null ? ActionValidation.accept() : ActionValidation.reject("NPC status update is invalid");
        if (action instanceof TickNpcs) return ActionValidation.accept();
        if (action instanceof AcquireItem) return ActionValidation.accept();
        if (action instanceof StartBattle start) {
            if (state.battle() != null && state.battle().active()) {
                return ActionValidation.reject("当前无法发起战斗");
            }
            if (start.monsterId() == null || start.monsterId().isBlank()) {
                return ActionValidation.reject("缺少遭遇怪物素材标识");
            }
            if (start.others().size() >= ApBattle.MAX_ENEMIES) return ActionValidation.reject("敌人最多 " + ApBattle.MAX_ENEMIES + " 名");
            if (content == null || !content.monsters().containsKey(start.monsterId())) {
                return ActionValidation.reject("找不到怪物素材：" + start.monsterId());
            }
            for (Opponent enemy : start.others()) {
                if (!content.monsters().containsKey(enemy.monsterId())) return ActionValidation.reject("找不到怪物素材：" + enemy.monsterId());
            }
            return ActionValidation.accept();
        }
        if (action instanceof BattleAction battle) {
            try {
                battleRules.validate(state, battle, content);
                return ActionValidation.accept();
            } catch (IllegalArgumentException exception) {
                return ActionValidation.reject(exception.getMessage());
            }
        }
        return ActionValidation.reject("Unsupported AP action");
    }









    /** 保存一次战斗动作校验后得到的结算参数。
     * @param actor 当前行动者
     * @param target 已确认的敌方目标，自身效果或无目标时为空
     * @param ability 按已学实例解析的能力，普通动作时为空
     * @param apCost 行动点消耗
     */


    @Override public RulesetResolution<ApState, ApEvent> resolve(ApState state, ApAction action) { return resolve(state, action, 0, null); }
    public RulesetResolution<ApState, ApEvent> resolve(ApState state, ApAction action, int hpRecoveryBonus) { return resolve(state, action, hpRecoveryBonus, null); }

    /** 校验并执行 AP 动作，返回新状态和本轮实际产生的事件。
     * @param state 当前 AP 状态
     * @param action 待执行的 AP 动作
     * @param hpRecoveryBonus 难度带来的额外日恢复生命点数
     * @param content 已确认的世界素材，可为空
     */
    public RulesetResolution<ApState, ApEvent> resolve(ApState state, ApAction action, int hpRecoveryBonus, ApContent content) {
        if (state != null && action instanceof BattleAction battle) {
            return battleRules.resolve(state, battle, content);
        }
        if (state != null && state.hpCurrent() > 0 && action instanceof ExchangeWithNpc exchange) {
            return ApExchangeRules.resolve(state, exchange);
        }
        ActionValidation validation = validate(state, action, content);
        if (!validation.accepted()) throw new IllegalArgumentException(validation.reason());
        if (action instanceof SupplyEvent supply) {
            return result(state.withPlayer(state.player().withInventory(state.player().inventory().addAll(ApInventory.supplies(0, supply.rations(), 0).items()))),
                    new ApEvent("supply_event", supply.rations(), supply.name() + "带来 " + supply.rations() + " 份口粮。",
                            supply.id(), "player"));
        }
        if (action instanceof LearnAbility learn) {
            AbilityDefinition definition = learn.definition() != null ? learn.definition() : Objects.requireNonNull(content).abilities().get(learn.abilityId());
            Ability ability = learnedAbility(definition, learn.templateId());
            ApState next = "spell".equals(definition.kind()) ? state.withSpellsAdd(ability) : state.withSkillsAdd(ability);
            return result(next, new ApEvent("learn_ability", 1, "学会了「" + ability.name() + "」。", "player", ability.id()));
        }
        if (action instanceof EquipItem equip) {
            ApItem item = state.player().inventory().require(equip.itemId());
            Equipment slots = state.equipment();
            Equipment next = "weapon".equals(item.type()) ? new Equipment(item.id(), slots.armorId())
                    : new Equipment(slots.weaponId(), item.id());
            return result(state.withEquipment(next), new ApEvent("equip_item", 1,
                    "已装备「" + item.name() + "」（ID：" + item.id() + "）。", "player", item.id()));
        }
        if (action instanceof UseItem use) return useItem(state, use);
        if (action instanceof GrantExperience grant) {
            ApState next = state.withPlayer(state.player().gainExperience(grant.amount()));
            return result(next, new ApEvent("experience", grant.amount(), next.level() - state.level()));
        }
        if (action instanceof Rest) {
            int hp = Math.min(2, state.hpMax() - state.hpCurrent());
            int sp = Math.min(2, state.spMax() - state.spCurrent());
            return result(state.withVitality(state.hpCurrent() + hp, state.spCurrent() + sp),
                    new ApEvent("rest", hp, "休息恢复了 " + hp + " 点生命和 " + sp + " 点法力。", "player", "player"));
        }
        if (action instanceof AdvanceDay) return advanceDay(state, hpRecoveryBonus);
        if (action instanceof OfferQuest offer) {
            ApQuest quest = offer.quest();
            ApState next = state.withSystems(state.systems().withQuest(quest));
            return result(next, ApQuestTerms.event(quest, state, next));
        }
        if (action instanceof AcceptQuest accept) {
            ApQuest q = quest(state, accept.questId(), ApQuest.Status.AVAILABLE);
            ApQuest active = q.accept(accept.now() == null ? q.published() : accept.now());
            ApState next = state.withSystems(state.systems().replaceQuest(active))
                    .withPlayer(state.player().withInventory(state.player().inventory().addAll(q.reward().advance())));
            return result(next, ApQuestTerms.event(active, state, next));
        }
        if (action instanceof ProgressQuest progress) return questTransition(state, progress.questId(), q -> q.progress(progress.objectiveIndex(), progress.amount()), "quest_progress");
        if (action instanceof CompleteQuest complete) {
            ApQuest q = quest(state, complete.questId(), ApQuest.Status.ACTIVE);
            ApQuest completed = q.complete();
            ApState next = state.withSystems(state.systems().replaceQuest(completed))
                    .withPlayer(state.player().withInventory(state.player().inventory().addAll(q.reward().completion())));
            if (q.reward().experience() > 0) next = next.withPlayer(next.player().gainExperience(q.reward().experience()));
            return result(next, ApQuestTerms.event(completed, state, next));
        }
        if (action instanceof FailQuest fail) {
            ApQuest failed = quest(state, fail.questId(), ApQuest.Status.ACTIVE).fail(fail.reason());
            ApState next = state.withSystems(state.systems().replaceQuest(failed));
            return result(next, ApQuestTerms.event(failed, state, next));
        }
        if (action instanceof RegisterNpc register) return result(state.withSystems(state.systems().withNpc(createNpc(register, content))),
                new ApEvent("npc_registered", 1, register.name() + "已登场。本次只登记人物，尚未交付或使用任何物品。若玩家提出赠送或交换，仍需后续提出方案并由玩家确认；正文应交代这一步尚未完成。", register.npcId(), ""));
        if (action instanceof InteractNpc interact) {
            ApNpc current = npc(state, interact.npcId());
            SplittableRandom random = new SplittableRandom(interact.seed());
            int magnitude = random.nextInt(3, 9);
            int relation = interact.result() == ApNpc.InteractionResult.POSITIVE ? magnitude
                    : interact.result() == ApNpc.InteractionResult.NEGATIVE ? -magnitude : random.nextInt(0, 3);
            ApNpc updated = current.interact(interact.day(), interact.action(), interact.result(), relation);
            int change = updated.relationship() - current.relationship();
            return result(state.withSystems(state.systems().replaceNpc(updated)), new ApEvent("npc_interaction", change,
                    "与「" + current.name() + "」进行了互动，关系变化 " + change + "。",
                    "player", current.npcId()));
        }
        if (action instanceof RecordNpcLifeEvent lifeEvent) {
            ApNpc current = npc(state, lifeEvent.npcId());
            return result(state.withSystems(state.systems().replaceNpc(current.withLifeEvent(new ApNpc.LifeEvent(lifeEvent.day(), lifeEvent.description())))), new ApEvent("npc_life_event", 1));
        }
        if (action instanceof SetNpcStatus update) {
            ApNpc current = npc(state, update.npcId());
            return result(state.withSystems(state.systems().replaceNpc(current.withStatus(update.status()))), new ApEvent("npc_status", 1));
        }
        if (action instanceof TickNpcs tick) {
            List<ApNpc> next = state.systems().npcs().stream().map(npc -> npc.dailyTick(tick.day(), tick.seed() ^ npc.npcId().hashCode())).toList();
            return result(state.withSystems(state.systems().withNpcs(next)), new ApEvent("npc_tick", next.size()));
        }
        if (action instanceof AcquireItem acquire) {
            ApInventory additions = ApInventory.empty().addAll(acquire.items());
            ApInventory next = state.player().inventory().addAll(additions.items());
            List<ApEvent> events = new ArrayList<>();
            for (ApItem item : additions.items()) {
                ApItem received = next.items().stream().filter(candidate -> candidate.sameKind(item)).findFirst().orElseThrow();
                events.add(new ApEvent("item_acquired", item.count(), "拾取「" + item.name() + "」×" + item.count()
                        + "，入包后共" + received.count() + "（ID：" + received.id() + "）。", "player", received.id()));
            }
            return new RulesetResolution<>(state.withPlayer(state.player().withInventory(next)), events);
        }
        if (action instanceof StartBattle start) return battleRules.startBattle(state, start, content);
        throw new IllegalArgumentException("Unsupported AP action");
    }

    /** 使用背包道具并报告实际恢复量。
     * @param state 结算前的 AP 状态
     * @param use 要使用的道具
     */
    private RulesetResolution<ApState, ApEvent> useItem(ApState state, UseItem use) {
        ApItemUseRules.Result used = ApItemUseRules.use(state.player(), use.itemId());
        ApState next = state.withPlayer(used.player());
        if (used.item().effects().supplyUnits() > 0) next = next.withSystems(next.systems().satisfyMeal());
        return result(next, new ApEvent("use_item", used.hp(), 0, used.description(state.systems()), "player", used.item().id(), used.receipt()));
    }

    /** 结算 AP 的恢复和状态。
     * @param state 本轮开始时的 AP 角色状态
     * @param bonus 难度提供的额外生命恢复点数
     */
    private RulesetResolution<ApState, ApEvent> advanceDay(ApState state, int bonus) {
        int hpRecovery = Math.max(0, state.hpMax() / 4 + bonus);
        int spRecovery = state.spMax() / 2;
        ApState next = state.withVitality(Math.min(state.hpMax(), state.hpCurrent() + hpRecovery), Math.min(state.spMax(), state.spCurrent() + spRecovery))
                .withStatusEffects(tickStatusEffects(state.statusEffects()));
        return result(next, new ApEvent("advance_day", 1));
    }

    private RulesetResolution<ApState, ApEvent> questTransition(ApState state, String id, java.util.function.UnaryOperator<ApQuest> transition, String event) {
        ApQuest current = state.systems().questLog().stream().filter(q -> q.questId().equals(id)).findFirst().orElseThrow();
        return result(state.withSystems(state.systems().replaceQuest(transition.apply(current))), new ApEvent(event, 1));
    }



    /** 组装持久化能力以及结算使用的能力视图。
     * @param definition AP 解码后的能力定义
     * @param templateId 绑定的登记规则标识，底层独立定义可为空
     */
    static Ability learnedAbility(AbilityDefinition definition, String templateId) {
        return new Ability(definition.id(), definition.kind(), definition.tier(), definition.apCost(), definition.spCost(),
                definition.power(), definition.name(), definition.effectHint(), definition.description(), definition.mechanic(), templateId);
    }
    /** 根据已确认素材登记 NPC 身份、关系和日程。
     * @param input 人物登记参数
     * @param content 已确认世界素材，可为空
     */
    private ApNpc createNpc(RegisterNpc input, ApContent content) {
        ApContent.NpcTemplate template = content == null ? null : content.npcTypes().get(input.npcType());
        String personality = template == null || template.personalities().isEmpty() ? "" : template.personalities().get(new SplittableRandom(input.seed()).nextInt(template.personalities().size()));
        String scheduleTemplate = template == null ? "" : template.scheduleTemplate();
        List<ApNpc.ScheduleEntry> schedule = scheduleTemplate.isBlank() ? List.of()
                : List.of(new ApNpc.ScheduleEntry("all_day", input.location(), scheduleTemplate));
        return new ApNpc(input.npcId(), input.name(), input.npcType(), personality, input.location(),
                template == null ? 0 : template.relationshipBase(), ApNpc.Status.ACTIVE, schedule,
                List.of(), List.of(), template != null && template.canTrain(), template != null && template.canCombat(),
                template != null && template.sellsItems(), template != null && template.givesQuests(), scheduleTemplate);
    }
    private ApQuest quest(ApState state, String id, ApQuest.Status status) { return state.systems().questLog().stream().filter(q -> q.questId().equals(id) && q.status() == status).findFirst().orElse(null); }
    private ApNpc npc(ApState state, String id) { return state.systems().npcs().stream().filter(n -> n.npcId().equals(id)).findFirst().orElse(null); }

    /** 检查当前权威状态中的 NPC 是否可互动。
     * @param state 当前 AP 状态
     * @param npcId NPC 实例标识
     */
    private boolean canInteractWithNpc(ApState state, String npcId) {
        ApNpc current = npc(state, npcId);
        return current != null && current.status() == ApNpc.Status.ACTIVE;
    }
    private List<StatusEffect> tickStatusEffects(List<StatusEffect> effects) { return effects.stream().filter(e -> e.duration() > 1).map(e -> new StatusEffect(e.name(), e.duration() - 1, e.penalty())).toList(); }
    /** 包装单个确认结果。@param state 新状态 @param event 确认事件 */
    private RulesetResolution<ApState, ApEvent> result(ApState state, ApEvent event) { return new RulesetResolution<>(state, List.of(event)); }
    /** 生成含饮食语义的只读投影，供提案和结果描写共用。
     * @param state 当前已确认的AP状态
     */
    @Override public ApProjection project(ApState state) {
        String effect = ApMealRules.effectDescription(state.systems().hungerLevel());
        if (state.systems().hungerLevel() == 3) effect += "玩家要求接取新任务时，正文应明确说明本次未执行及原因，不能只描写准备场面。";
        ApBattle.Snapshot battle = state.battle();
        String guidance = "";
        if (battle != null && battle.active() && battle.currentActor().player()) {
            String reason = ApBattleRules.retreatBlock(state);
            guidance = ApManeuver.instruction(battle.surveyed()) + "仍在战斗，不能写已脱战或已到达目的地。"
                    + (battle.retreatOpen() ? "退路始终畅通，不能又写敌人封住去路。" : "不能擅自打开退路。")
                    + "待机仅警戒或停步，不回复资源。防御和闪避是姿态，按确认事件描述实际伤害。只有确认的蓄势事件或待释放状态才表示敌方蓄势，伤势轻重按当前生命比例描写。"
                    + (reason.isEmpty() ? "当前可撤退。" : reason + "提案时若玩家想撤退，用 needs_input 解释原因并询问下一步，禁止代为休息或进食。");
            if (battle.currentActor().currentAp() == 0) {
                guidance += "当前 AP 为零。正文结尾必须明确眼下不能攻击、防御、喝药或撤退，禁止暗示可以马上动手或跑走。"
                        + (battle.currentActor().maxAp() > 0
                        ? "上限不等于当前值，必须先主动战斗休息恢复行动点，期间仍会遭到敌方行动。"
                        : "只能按上述食品情况说明进食或让过的条件和风险，别添加其他可执行的动作。");
            }
        } else if (battle != null && battle.result() == ApBattle.Result.DEFEAT) {
            guidance = "本场已战败，明确交代战斗结束，不能继续行动、用药、撤退或擅自复活。";
        } else if (battle != null) {
            guidance = "仅本轮有 battle_retreated 且结果 ESCAPED 时可写本次撤出，不等于已抵达目的地。战败不能写成撤退。";
        }
        if (battle != null) {
            guidance += "沿用剧情已确认的敌人身份和外貌。silhouette 仅供界面显示，"
                    + ApBattle.UNKNOWN_SILHOUETTE + " 仅表示没有合适剪影，不据此推断形态、能力或改变叙事。";
        }
        return new ApProjection(state, ApMealRules.instruction(), effect, guidance);
    }

    private record Archetype(int strength, int dexterity, int intelligence, int constitution, int wisdom, int charisma, String weapon, String damage, String armor) {}
    public record ApInitializationRequest(String characterName, int age, String gender, String archetype, String difficulty) {}

    /** 组合唯一玩家与 AP 剧情、任务和战斗状态。
     * @param player 当前玩家，不可为空
     * @param systems AP 世界内系统状态，不可为空
     */
    public record ApState(ApPlayer player, ApSystems systems) implements GameState {
        /** 校验组合对象，拒绝缺失状态。 */
        public ApState { if (player == null || systems == null) throw new IllegalArgumentException("AP 状态缺少玩家或系统"); }
        /** 撤退被拒或耗尽行动点后漏报澄清时，禁止纠错代替玩家消耗回合。
         * @param actionType 被拒动作类型，空提案传空字符串
         */
        @Override
        public boolean requiresClarificationAfterRejection(String actionType) {
            return battle() != null && battle().active() && (ApGameEngineRuntime.RETREAT.equals(actionType)
                    || (actionType.isEmpty() && battle().currentActor().currentAp() == 0));
        }

        /** 战斗时只接受已绑定的选项。 */
        @Override public boolean choicesOnly() { return battle() != null && battle().active(); }

        /** 从有效建议中生成战术。@param options 已保存的模型建议 */
        @Override public List<EngineActionChoice> suggestedChoices(List<String> options) {
            return choicesOnly() ? ApManeuver.choices(battle(), options) : List.of();
        }

        /** 仅允许调整战术叙述，禁止通过问答提升规则效果。@param before 原建议 @param after 修改建议 */
        @Override public boolean allowsOptionChange(String before, String after) {
            return choicesOnly() && ApManeuver.parse(before) != null
                    && ApManeuver.parse(before).unlocked(battle().surveyed()) && ApManeuver.parse(before) == ApManeuver.parse(after)
                    && ApManeuver.binding(before) != null && ApManeuver.binding(before).equals(ApManeuver.binding(after));
        }

        /** 战斗、倒下或待交易时禁止修改正文和规则。 */
        @Override
        public boolean allowsGmChanges() {
            return hpCurrent() > 0 && (battle() == null || !battle().active()) && systems.pendingExchange() == null;
        }

        /** 只受理最近一次独立用药的确证差异。
         * @param previous 上一次提交前的规则状态
         * @param events 引擎真实结算事件
         */
        @Override
        public Optional<Repair> verifyRepair(GameState previous, List<ConfirmedEvent> events) {
            if (!(previous instanceof ApState before) || !before.allowsGmChanges() || !allowsGmChanges()
                    || events.size() != 1) return Optional.empty();
            return ApItemUseRules.verifyRepair(before, this, events.getFirst());
        }

        /** 零 AP 时使用权威行动和进食提示，战败后不建议继续行动。 */
        @Override
        public boolean allowsNarrativeOptions() {
            return hpCurrent() > 0 && (battle() == null || !battle().active() || battle().currentActor().currentAp() > 0);
        }
        /** 读取玩家的 characterName。 */
        public String characterName() { return player.characterName(); }
        /** 读取玩家的 age。 */
        public int age() { return player.age(); }
        /** 读取玩家的 gender。 */
        public String gender() { return player.gender(); }
        /** 读取玩家的 archetype。 */
        public String archetype() { return player.archetype(); }
        /** 读取玩家的 difficulty。 */
        public String difficulty() { return player.difficulty(); }
        /** 读取玩家的 level。 */
        public int level() { return player.level(); }
        /** 读取玩家的 xp。 */
        public long xp() { return player.xp(); }
        /** 读取玩家的 xpToNext。 */
        public long xpToNext() { return player.xpToNext(); }
        /** 读取玩家的 strength。 */
        public int strength() { return player.strength(); }
        /** 读取玩家的 dexterity。 */
        public int dexterity() { return player.dexterity(); }
        /** 读取玩家的 constitution。 */
        public int constitution() { return player.constitution(); }
        /** 读取玩家的 intelligence。 */
        public int intelligence() { return player.intelligence(); }
        /** 读取玩家的 wisdom。 */
        public int wisdom() { return player.wisdom(); }
        /** 读取玩家的 charisma。 */
        public int charisma() { return player.charisma(); }
        /** 读取玩家的 hpCurrent。 */
        public int hpCurrent() { return player.hpCurrent(); }
        /** 读取玩家的 hpMax。 */
        public int hpMax() { return player.hpMax(); }
        /** 读取玩家的 spCurrent。 */
        public int spCurrent() { return player.spCurrent(); }
        /** 读取玩家的 spMax。 */
        public int spMax() { return player.spMax(); }
        /** 读取玩家的 equipment。 */
        public Equipment equipment() { return player.equipment(); }
        /** 读取玩家的 uniqueTalent。 */
        public Talent uniqueTalent() { return player.uniqueTalent(); }
        /** 读取玩家的 statusEffects。 */
        public List<StatusEffect> statusEffects() { return player.statusEffects(); }
        /** 读取玩家的 skills。 */
        public List<Ability> skills() { return player.skills(); }
        /** 读取玩家的 spells。 */
        public List<Ability> spells() { return player.spells(); }
        /** 读取唯一背包的物品列表。 */
        public List<ApItem> inventory() { return player.inventory().items(); }
        /** 读取未受饥饿影响的行动点上限。 */
        @JsonProperty(access = JsonProperty.Access.READ_ONLY)
        public int getBaseBattleAp() { return Math.min(12, 4 + dexterity() / 3 + level() / 3); }
        /** 替换玩家。@param value 已结算的新玩家 */
        public ApState withPlayer(ApPlayer value) { return new ApState(value, systems); }
        /** 替换系统状态。@param value 已结算的系统状态 */
        public ApState withSystems(ApSystems value) { return new ApState(player, value); }
        /** 更新生命法力。@param hp 生命点数 @param sp 法力点数 */
        public ApState withVitality(int hp, int sp) { return withPlayer(player.withVitality(hp, sp)); }
        /** 更新唯一背包。@param value 通过约束的物品列表 */
        public ApState withInventory(List<ApItem> value) { return withPlayer(player.withInventory(new ApInventory(value))); }
        /** 更新装备。@param value 新装备选择 */
        public ApState withEquipment(Equipment value) { return withPlayer(player.withEquipment(value)); }
        /** 更新持续状态。@param value 新持续状态列表 */
        public ApState withStatusEffects(List<StatusEffect> value) { return withPlayer(player.withStatuses(value)); }
        /** 添加持续状态。@param effect 新状态 */
        public ApState withStatusEffect(StatusEffect effect) { List<StatusEffect> next = new ArrayList<>(statusEffects()); next.add(effect); return withStatusEffects(next); }
        /** 更新经验进度。@param value 等级 @param nextXp 本级经验 @param nextNeed 下级经验要求 */
        public ApState withProgression(int value, long nextXp, long nextNeed) { return withPlayer(player.withProgression(value, nextXp, nextNeed)); }
        /** 学习技能。@param ability 已校验技能 */
        public ApState withSkillsAdd(Ability ability) { return withPlayer(player.learn(ability, false)); }
        /** 学习法术。@param ability 已校验法术 */
        public ApState withSpellsAdd(Ability ability) { return withPlayer(player.learn(ability, true)); }
        /** 应用开局生命加成。@param bonus 非负加成 */
        public ApState withStartingHealthBonus(int bonus) { return withPlayer(player.withStartingHealthBonus(bonus)); }
        /** 检查能力是否已学。@param id 能力实例 ID */
        public boolean hasAbility(String id) { return player.hasAbility(id); }
        /** 返回当前委托记录。 */
        public List<ApQuest> questLog() { return systems.questLog(); }
        /** 返回当前人物记录。 */
        public List<ApNpc> npcs() { return systems.npcs(); }
        /** 返回当前战斗，可为空。 */
        public ApBattle.Snapshot battle() { return systems.battle(); }
        /** 根据属性 ID 读取数值。@param name 属性标识 */
        public long attribute(String name) { return switch (name) { case "STR" -> strength(); case "DEX" -> dexterity(); case "CON" -> constitution(); case "INT" -> intelligence(); case "WIS" -> wisdom(); case "CHA" -> charisma(); case "level" -> level(); default -> 0; }; }
    }

    /** 已穿戴的背包条目。@param weaponId 武器 ID，空串表示未装备 @param armorId 护甲 ID，空串表示未装备 */
    public record Equipment(String weaponId, String armorId) {
        /** 判断条目是否正在穿戴。@param id 背包条目标识 */
        public boolean contains(String id) { return id.equals(weaponId) || id.equals(armorId); }
    }
    public record Talent(String type, String name, String description, boolean awakened) {}
    public record StatusEffect(String name, int duration, String penalty) { public StatusEffect { if (duration <= 0) throw new IllegalArgumentException("Status duration must be positive"); } }
    /** 保存角色已经学会的能力，以及结算时要查找的规则。
     * @param id 游戏内能力实例标识，施放时使用此标识
     * @param kind 能力类别，skill 或 spell
     * @param tier 能力层级
     * @param apCost 展示用的行动点消耗
     * @param spCost 展示用的法力消耗
     * @param power 展示用的威力
     * @param name 能力显示名称
     * @param effectHint 效果提示
     * @param description 能力的叙事描述
     * @param mechanic 已解码的效果视图
     * @param templateId 已登记规则标识，底层独立定义可为空
     */
    public record Ability(String id, String kind, int tier, int apCost, int spCost, int power, String name,
                          String effectHint, String description, AbilityMechanic mechanic, String templateId) {}

    /** AP 入口从结构化意图解析出的类型化动作。 */
    public sealed interface ApAction permits SupplyEvent, Rest, AdvanceDay, GrantExperience, LearnAbility, EquipItem, UseItem, OfferQuest, AcceptQuest, ProgressQuest, CompleteQuest, FailQuest, RegisterNpc, InteractNpc, ExchangeWithNpc, TickNpcs, RecordNpcLifeEvent, SetNpcStatus, AcquireItem, StartBattle, BattleAction { String type(); }
    /** 表示一次由已登记事件发放的补给。
     * @param id 世界补给事件素材标识
     * @param name 用于叙事的事件名称
     * @param rations 该事件发放的口粮份数
     */
    public record SupplyEvent(String id, String name, int rations) implements ApAction {
        /** 返回补给事件类型。 */
        public String type() { return "supply_event"; }
    }
    public record Rest() implements ApAction { public String type() { return "rest"; } }
    public record AdvanceDay() implements ApAction { public String type() { return "advance_day"; } }
    public record GrantExperience(long amount) implements ApAction { public String type() { return "grant_experience"; } }
    /** 表示一次学习已登记能力或 AI 创作的能力。
     * @param abilityId 学习后保存的能力实例标识
     * @param definition 已解析的能力定义，底层可从世界素材读取时为空
     * @param templateId 实例绑定的规则标识，底层独立定义可为空
     */
    public record LearnAbility(String abilityId, AbilityDefinition definition, String templateId) implements ApAction {
        /** 使用世界素材中登记的技能。
         * @param abilityId 已登记的技能标识
         */
        public LearnAbility(String abilityId) { this(abilityId, null, null); }
        /** 返回学习能力动作的类型标识。 */
        public String type() { return "learn_ability"; } }
    /** 根据物品类型选择槽位。@param itemId 当前持有的装备 ID */
    public record EquipItem(String itemId) implements ApAction {
        /** 返回装备动作标识。 */
        public String type() { return "equip_item"; } }
    public record UseItem(String itemId) implements ApAction { public String type() { return "use_item"; } }
    public record OfferQuest(ApQuest quest) implements ApAction { public String type() { return "offer_quest"; } }
    /** 接取已登记委托。@param questId 任务标识 @param now 当前时段，预览校验时可空 */
    public record AcceptQuest(String questId, ApQuest.Moment now) implements ApAction {
        /** 仅提供标识时使用发布时段。@param questId 任务标识 */
        public AcceptQuest(String questId) { this(questId, null); }
        public String type() { return "accept_quest"; }
    }
    public record ProgressQuest(String questId, int objectiveIndex, int amount) implements ApAction { public String type() { return "progress_quest"; } }
    /** 根据已验收的剧情请求完成一张委托。
     * @param questId 委托实例标识
     * @param npcId 本轮验收的委托人实例标识
     */
    public record CompleteQuest(String questId, String npcId) implements ApAction {
        /** 返回完成委托的动作标识。 */
        public String type() { return "complete_quest"; }
    }
    public record FailQuest(String questId, String reason) implements ApAction { public String type() { return "fail_quest"; } }
    /** 登记需要持续互动的叙事人物，不初始化库存。
     * @param npcId 人物实例 ID
     * @param name 显示名称
     * @param npcType 人物规则类别
     * @param location 所在地点
     * @param seed 性格选择随机种子
     */
    public record RegisterNpc(String npcId, String name, String npcType, String location, long seed) implements ApAction {
        /** 返回登记动作标识。 */
        public String type() { return "register_npc"; }
    }

    /** 玩家与一个已登记 NPC 的双向交换意图。
     * @param npcId 交易对象的实例标识
     * @param give 玩家交付的资产，可为空的一侧用空资产表示
     * @param receive NPC 交付的资产，可为空的一侧用空资产表示
     */
    public record ExchangeWithNpc(String npcId, List<InventoryPayment> give, List<ApItem> receive) implements ApAction {
        /** 复制已谈妥的付出和获得。 */
        public ExchangeWithNpc { give = List.copyOf(give); receive = List.copyOf(receive); }
        /** 返回交换动作标识。 */
        public String type() { return "exchange_with_npc"; }
    }
    /** 玩家付出的具体物品。@param itemId 当前条目 ID @param count 交付数量 */
    public record InventoryPayment(String itemId, long count) {
        /** 拒绝空 ID 或非法数量。 */
        public InventoryPayment { if (itemId == null || itemId.isBlank() || count <= 0 || count > ApItem.MAX_COUNT) throw new IllegalArgumentException("交付物品或数量无效"); }
    }
    public record InteractNpc(String npcId, String action, ApNpc.InteractionResult result, long seed, long day) implements ApAction { public InteractNpc(String npcId, String action, ApNpc.InteractionResult result, long seed) { this(npcId, action, result, seed, 0); } public String type() { return "interact_npc"; } }
    public record TickNpcs(long seed, long day) implements ApAction { public TickNpcs(long seed) { this(seed, 0); } public String type() { return "tick_npcs"; } }
    public record RecordNpcLifeEvent(String npcId, String description, long day) implements ApAction { public String type() { return "record_npc_life_event"; } }
    public record SetNpcStatus(String npcId, ApNpc.Status status) implements ApAction { public String type() { return "set_npc_status"; } }
    /** 结算一次发现的物品。@param items 已校验的非空拾取清单 */
    public record AcquireItem(List<ApItem> items) implements ApAction {
        /** 复制清单，禁止没有实际物品的拾取。 */
        public AcquireItem {
            items = List.copyOf(items);
            if (items.isEmpty()) throw new IllegalArgumentException("拾取清单不能为空");
        }
        /** 返回拾取动作标识。 */
        public String type() { return "acquire_item"; }
    }
    /** 按 GM 指定的素材发起普通遭遇。
     * @param encounterName 遭遇展示名称
     * @param silhouette 首名敌人剪影
     * @param others 其他敌人配置
     * @param monsterId 已登记的怪物素材标识
     * @param retreatOpen GM 已根据场景确认的退路是否畅通
     * @param loot GM 在开战时确认的结构化掉落，省略为空
     */
    public record StartBattle(String encounterName, String monsterId, boolean retreatOpen, List<ApItem> loot,
                              String silhouette, List<Opponent> others) implements ApAction {
        /** 创建仅含一名对手的遭遇。
         * @param encounterName 遭遇名称
         * @param monsterId 怪物类型
         * @param retreatOpen 退路是否畅通
         * @param loot 遭遇额外掉落
         */
        public StartBattle(String encounterName, String monsterId, boolean retreatOpen, List<ApItem> loot) {
            this(encounterName, monsterId, retreatOpen, loot, ApBattle.UNKNOWN_SILHOUETTE, List.of());
        }
        /** 固定本场掉落，防止结算时重新生成。 */
        public StartBattle { others = List.copyOf(others); loot = loot == null ? List.of() : List.copyOf(loot); }
        /** 创建没有额外掉落的遭遇。
         * @param encounterName 遭遇显示名称
         * @param monsterId 已登记怪物 ID
         * @param retreatOpen 是否有已确认退路
         */
        public StartBattle(String encounterName, String monsterId, boolean retreatOpen) { this(encounterName, monsterId, retreatOpen, List.of()); }
        /** 返回开始战斗的动作标识。 */
        public String type() { return "start_battle"; }
    }
    /** 同场敌方素材。@param monsterId 规则类型 @param silhouette 仅用于显示的剪影 */
    public record Opponent(String monsterId, String silhouette) {}
    public record BattleAction(ApBattle.ActionKind action, String targetId, String abilityId, String itemId) implements ApAction { public String type() { return "battle_action"; } }
    /** 记录 AP 引擎确认的状态变化，供叙事和接口返回。
     * @param type AP 事件类型
     * @param amount 实际变化量，单位由事件类型决定
     * @param levelsGained 本次提升的等级数，未升级时为零
     * @param description 供叙事使用的权威结果
     * @param subject 行动者标识，可为空字符串
     * @param target 受影响的实体标识，可为空字符串
     * @param itemUse 物品使用证据，其他事件为空
     * @param details 引擎生成的本次类型化事实，其他事件为空集合
     */
    public record ApEvent(String type, long amount, int levelsGained, String description, String subject, String target,
                          @JsonInclude(JsonInclude.Include.NON_NULL) ApItemUseReceipt itemUse,
                          Map<String, InitializationValue> details) {
        /** 固定事件附加事实。 */
        public ApEvent { details = details == null ? Map.of() : Map.copyOf(details); }
        /** 创建带物品使用证据的事件。
         * @param type 事件类型
         * @param amount 实际数值变化
         * @param levelsGained 提升等级数
         * @param description 权威描述
         * @param subject 行动者
         * @param target 目标
         * @param itemUse 可空的物品使用证据
         */
        public ApEvent(String type, long amount, int levelsGained, String description, String subject, String target, ApItemUseReceipt itemUse) {
            this(type, amount, levelsGained, description, subject, target, itemUse, Map.of());
        }
        /** 创建不涉及物品消耗的完整事件。
         * @param type 事件类型
         * @param amount 实际数值变化
         * @param levelsGained 提升等级
         * @param description 权威结果描述
         * @param subject 行动者标识
         * @param target 目标标识
         */
        public ApEvent(String type, long amount, int levelsGained, String description, String subject, String target) {
            this(type, amount, levelsGained, description, subject, target, null);
        }
        /** 创建简洁的状态变化事件。
         * @param type AP 事件类型
         * @param amount 事件的数值
         */
        public ApEvent(String type, long amount) {
            this(type, amount, 0);
        }

        /** 创建数值变化事件并记录升级。
         * @param type AP 事件类型
         * @param amount 事件的数值
         * @param levelsGained 本次提升的等级数
         */
        public ApEvent(String type, long amount, int levelsGained) {
            this(type, amount, levelsGained, type + "：" + amount, "", "");
        }

        /** 创建带可读结果和参与者信息的事件。
         * @param type AP 事件类型
         * @param amount 事件的数值
         * @param description 实际结算结果
         * @param subject 行动者标识，可为空字符串
         * @param target 受影响的实体标识，可为空字符串
         */
        public ApEvent(String type, long amount, String description, String subject, String target) {
            this(type, amount, 0, description, subject, target);
        }
    }
    /** 为提案与结果描写提供同一权威状态及其饮食规则，不另存状态。
     * @param state 当前AP权威快照
     * @param mealRules 当前引擎的餐段、消费和等级规则说明
     * @param hungerEffect 当前等级的已生效约束与正文边界
     * @param battleGuidance 战斗行动与描写约束
     */
    public record ApProjection(ApState state, String mealRules, String hungerEffect, String battleGuidance) {}
}
