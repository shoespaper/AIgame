package com.gameneko.aigame.rulesets.ap;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.gameneko.aigame.rulesets.ap.ApContent.AbilityMechanic;
import com.gameneko.aigame.rulesets.ap.ApContent.AbilityDefinition;
import com.gameneko.aigame.rulesets.ap.ApContent.DifficultyDefinition;
import com.gameneko.aigame.rulesets.ap.ApContent.MonsterDefinition;
import com.gameneko.aigame.rulesets.ap.ApContent.MonsterTactics;
import com.gameneko.aigame.engine.ActionValidation;
import com.gameneko.aigame.engine.GameState;
import com.gameneko.aigame.engine.RulesetResolution;
import com.gameneko.aigame.engine.RulesetRuntime;
import com.gameneko.aigame.rulesets.ap.ApBattle.Combatant;
import com.gameneko.aigame.rulesets.ap.ApBattle.CombatStatus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;
import java.util.random.RandomGenerator;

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
    private static final int BASIC_ATTACK_COST = 2;
    private static final int REST_RECOVERY = 3;
    static final String POISON = "poison";
    static final String VULNERABILITY = "vulnerability";
    private static final int VULNERABILITY_LOSS = 2;
    private static final int POISON_MIN_TICKS = 3;
    private static final int POISON_MAX_TICKS = 10;
    private final JsonNode rules;
    private final IntSupplier poisonDuration;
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
        this.rules = rules;
        this.poisonDuration = poisonDuration;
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
        return new ApState(request.characterName(), request.age(), request.gender(), archetype, difficulty,
                1, 0, 100, preset.strength(), preset.dexterity(), preset.constitution(), preset.intelligence(),
                preset.wisdom(), preset.charisma(), hp, hp, sp, sp,
                List.of(new Item(preset.weapon(), "weapon", preset.damage(), 1),
                        new Item(preset.armor(), "armor", "", 1, ApItemEffect.none(), 0, 0, 0, armorBonus)),
                new Equipment(preset.weapon(), preset.armor()),
                new Resources(diff.startingCopper(), diff.startingRations(), diff.startingPotions()), talent,
                List.of(), List.of(), List.of(), ApSystems.empty());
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
            for (var requirement : definition.prerequisites().entrySet())
                if (state.attribute(requirement.getKey()) < requirement.getValue()) return ActionValidation.reject("Prerequisite not met: " + requirement.getKey());
            return ActionValidation.accept();
        }
        if (action instanceof EquipItem equip) {
            return state.inventory().stream().anyMatch(item -> item.name().equals(equip.itemName()) && item.type().equals(equip.slot()))
                    ? ActionValidation.accept() : ActionValidation.reject("Item is not available for that equipment slot");
        }
        if (action instanceof UseItem use) {
            if (isPotion(use.itemName())) return state.resources().potions() > 0 && state.hpCurrent() < state.hpMax()
                    ? ActionValidation.accept() : ActionValidation.reject("Potion cannot be used");
            return state.inventory().stream().anyMatch(item -> item.name().equals(use.itemName()) && item.quantity() > 0 && item.effect().usable())
                    ? ActionValidation.accept() : ActionValidation.reject("Item is unavailable or has no usable effect");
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
        if (action instanceof AcceptQuest accept) return quest(state, accept.questId(), ApQuest.Status.AVAILABLE) != null ? ActionValidation.accept() : ActionValidation.reject("Quest is not available");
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
                ApNpcExchange.resolve(state, exchange);
                return ActionValidation.accept();
            } catch (IllegalArgumentException exception) {
                return ActionValidation.reject(exception.getMessage());
            }
        }
        if (action instanceof RecordNpcLifeEvent lifeEvent) return npc(state, lifeEvent.npcId()) != null && lifeEvent.description() != null && !lifeEvent.description().isBlank() ? ActionValidation.accept() : ActionValidation.reject("NPC life event is invalid");
        if (action instanceof SetNpcStatus update) return npc(state, update.npcId()) != null && update.status() != null ? ActionValidation.accept() : ActionValidation.reject("NPC status update is invalid");
        if (action instanceof TickNpcs) return ActionValidation.accept();
        if (action instanceof AcquireItem acquire) return content != null && acquire.name() != null && !acquire.name().isBlank()
                && !isPotion(acquire.name())
                && content.itemTemplates().containsKey(acquire.category() + ":" + acquire.tier())
                ? ActionValidation.accept() : ActionValidation.reject("Unknown item template");
        if (action instanceof StartBattle start) {
            if (state.battle() != null && state.battle().active()) {
                return ActionValidation.reject("当前无法发起战斗");
            }
            if (start.monsterId() == null || start.monsterId().isBlank()) {
                return ActionValidation.reject("缺少遭遇怪物素材标识");
            }
            if (content == null || !content.monsters().containsKey(start.monsterId())) {
                return ActionValidation.reject("找不到怪物素材：" + start.monsterId());
            }
            return ActionValidation.accept();
        }
        if (action instanceof BattleAction battle) {
            try {
                prepareBattleAction(state, battle, true, content);
                return ActionValidation.accept();
            } catch (IllegalArgumentException exception) {
                return ActionValidation.reject(exception.getMessage());
            }
        }
        return ActionValidation.reject("Unsupported AP action");
    }

    /** 准备战斗动作，一次性检查行动者、目标和模板资源消耗。
     * @param state 当前 AP 状态
     * @param action 待执行的类型化战斗动作
     * @param playerAction 是否由玩家发起；否则为引擎执行的敌方动作
     * @param content 本次战斗的已确认素材，可为空
     */
    private PreparedBattleAction prepareBattleAction(ApState state, BattleAction action, boolean playerAction, ApContent content) {
        ApBattle.Snapshot battle = state.battle();
        if (battle == null || !battle.active()) throw new IllegalArgumentException("没有进行中的战斗");
        ApBattle.Combatant actor = battle.currentActor();
        if (!actor.alive() || actor.player() != playerAction) throw new IllegalArgumentException("当前不是该行动者的回合");
        ApBattle.ActionKind kind = action.action();
        if (kind == null) throw new IllegalArgumentException("缺少战斗动作");
        Ability ability = kind == ApBattle.ActionKind.SKILL || kind == ApBattle.ActionKind.SPELL
                ? combatAbility(state, actor, action) : null;
        int cost = switch (kind) {
            case ATTACK, DEFEND, DODGE, INSPECT -> BASIC_ATTACK_COST;
            case RETREAT -> 2;
            case HEAVY -> 3;
            case ITEM, FOCUS, NARRATIVE -> 1;
            case REST, WAIT -> 0;
            case CHARGE -> Objects.requireNonNull(monsterTactics(content, actor)).chargeCost();
            case RELEASE -> Objects.requireNonNull(battle.tactics().pendingCharge()).releaseCost();
            case SPELL, SKILL -> Math.max(1, Objects.requireNonNull(ability).apCost());
        };
        boolean hungry = actor.player() && state.systems().hungry();
        if (kind == ApBattle.ActionKind.REST && hungry) {
            throw new IllegalArgumentException("饥饿时无法恢复行动力");
        }
        if (kind == ApBattle.ActionKind.WAIT && (!hungry || actor.currentAp() != 0)) {
            throw new IllegalArgumentException("只有饥饿且行动力耗尽时才能等待");
        }
        if (kind == ApBattle.ActionKind.REST && actor.currentAp() == actor.maxAp()) {
            throw new IllegalArgumentException("行动点已满，无需战斗休息");
        }
        if (kind == ApBattle.ActionKind.RETREAT && (!actor.player() || !battle.retreatOpen())) {
            throw new IllegalArgumentException("退路尚未确认畅通");
        }
        if (actor.currentAp() < cost) throw new IllegalArgumentException("行动点不足");
        if (ability != null && actor.sp() < ability.spCost()) throw new IllegalArgumentException("法力不足");

        ApBattle.Combatant target = null;
        boolean targetsOpponent = kind == ApBattle.ActionKind.ATTACK || kind == ApBattle.ActionKind.HEAVY
                || kind == ApBattle.ActionKind.INSPECT || kind == ApBattle.ActionKind.RELEASE
                || (ability != null && targetsOpponent(ability));
        if (targetsOpponent) {
            target = ability != null && (action.targetId() == null || action.targetId().isBlank())
                    ? battle.combatants().stream().filter(unit -> !unit.player() && unit.alive()).findFirst().orElse(null)
                    : target(battle, action.targetId());
            if (target == null || target.player() == actor.player()) {
                throw new IllegalArgumentException("无效的战斗目标：" + action.targetId());
            }
        } else if (ability != null && action.targetId() != null && !action.targetId().isBlank()
                && !action.targetId().equals(actor.id())) {
            throw new IllegalArgumentException("该能力只能以自身为目标");
        }
        if (kind == ApBattle.ActionKind.ITEM && !canUseCombatItem(state, actor, action.itemName())) {
            throw new IllegalArgumentException("战斗中没有可用的指定道具");
        }
        return new PreparedBattleAction(actor, target, ability, cost);
    }

    /** 返回能力是否指向战斗中的敌方单位。
     * @param ability 已学或解析了绑定模板的能力
     */
    static boolean targetsOpponent(Ability ability) {
        return switch (ability.mechanic().category()) {
            case DAMAGE, ATTACK_MODIFIER, DAMAGE_DEBUFF, DOT, DEBUFF -> true;
            default -> false;
        };
    }

    /** 检查角色是否有可用于本回合的道具。
     * @param state 当前 AP 状态
     * @param actor 当前行动者
     * @param name 背包道具名称或药水别名
     */
    private static boolean canUseCombatItem(ApState state, ApBattle.Combatant actor, String name) {
        if (!actor.player()) return false;
        if (isPotion(name)) return state.resources().potions() > 0 && actor.hp() < actor.maxHp();
        return state.inventory().stream().anyMatch(item -> item.name().equals(name)
                && item.quantity() > 0 && item.effect().usable());
    }

    /** 以已学实例标识确定能力，并按实例绑定的模板读取本次计算所需的参数。
     * @param state 当前 AP 角色状态
     * @param actor 本次行动者
     * @param action 指定技能实例及其施放类型的动作
     */
    private Ability combatAbility(ApState state, ApBattle.Combatant actor, BattleAction action) {
        Ability learned = findAbility(state, action.abilityId());
        if (learned == null) throw new IllegalArgumentException("未学习能力：" + action.abilityId());
        String expected = action.action() == ApBattle.ActionKind.SKILL ? "skill" : "spell";
        if (!expected.equals(learned.kind())) throw new IllegalArgumentException("施放动作与已学能力类别不符");
        Ability ability = learned;
        String templateId = learned.templateId();
        if (rules.isObject() || templateId != null) {
            if (templateId == null || templateId.isBlank()) throw new IllegalArgumentException("已学能力缺少 AP 模板绑定");
            AbilityDefinition definition = ApTemplateContent.ability(learned.id(), learned.name(), learned.description(),
                    rules.path(templateId), templateId);
            if (!expected.equals(definition.kind())) throw new IllegalArgumentException("绑定模板的能力类别已不匹配");
            ability = learnedAbility(definition, templateId);
        }
        if (!"active".equals(ability.mechanic().activation())) throw new IllegalArgumentException("被动能力不可主动施放");
        if (ability.mechanic().oncePerCombat() && actor.usedAbilities().contains(ability.id())) {
            throw new IllegalArgumentException("该能力在当前战斗已使用");
        }
        return ability;
    }

    /** 保存一次战斗动作校验后得到的结算参数。
     * @param actor 当前行动者
     * @param target 已确认的敌方目标，自身效果或无目标时为空
     * @param ability 按已学实例解析的能力，普通动作时为空
     * @param apCost 行动点消耗
     */
    private record PreparedBattleAction(ApBattle.Combatant actor, ApBattle.Combatant target, Ability ability, int apCost) {}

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
            RulesetResolution<ApState, ApEvent> acted = battleAction(state, battle, prepareBattleAction(state, battle, true, content), content);
            return continueBattle(acted, true, content);
        }
        if (state != null && state.hpCurrent() > 0 && action instanceof ExchangeWithNpc exchange) {
            return ApNpcExchange.resolve(state, exchange);
        }
        ActionValidation validation = validate(state, action, content);
        if (!validation.accepted()) throw new IllegalArgumentException(validation.reason());
        if (action instanceof SupplyEvent supply) {
            return result(state.withResources(state.resources().add(0, supply.rations(), 0)),
                    new ApEvent("supply_event", supply.rations(), supply.name() + "带来 " + supply.rations() + " 份口粮。",
                            supply.id(), "player"));
        }
        if (action instanceof LearnAbility learn) {
            AbilityDefinition definition = learn.definition() != null ? learn.definition() : Objects.requireNonNull(content).abilities().get(learn.abilityId());
            Ability ability = learnedAbility(definition, learn.templateId());
            ApState next = "spell".equals(definition.kind()) ? state.withSpellsAdd(ability) : state.withSkillsAdd(ability);
            return result(next, new ApEvent("learn_ability", 1, "学会了「" + ability.name() + "」。", "player", ability.id()));
        }
        if (action instanceof EquipItem equip) return result(state.withEquipment("weapon".equals(equip.slot())
                ? state.equipment().withWeapon(equip.itemName()) : state.equipment().withArmor(equip.itemName())),
                new ApEvent("equip_item", 1));
        if (action instanceof UseItem use) return useItem(state, use);
        if (action instanceof GrantExperience grant) {
            ApState next = applyExperience(state, grant.amount());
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
            return result(state.withSystems(state.systems().withQuest(quest)),
                    new ApEvent("quest_offered", 1, "委托「" + quest.title() + "」已发布。", "", quest.questId()));
        }
        if (action instanceof AcceptQuest accept) {
            ApQuest quest = quest(state, accept.questId(), ApQuest.Status.AVAILABLE);
            return result(state.withSystems(state.systems().replaceQuest(quest.accept())),
                    new ApEvent("quest_accepted", 1, "已接取委托「" + quest.title() + "」。", "player", quest.questId()));
        }
        if (action instanceof ProgressQuest progress) return questTransition(state, progress.questId(), q -> q.progress(progress.objectiveIndex(), progress.amount()), "quest_progress");
        if (action instanceof CompleteQuest complete) {
            ApQuest q = quest(state, complete.questId(), ApQuest.Status.ACTIVE);
            ApState next = state.withSystems(state.systems().replaceQuest(q.complete()));
            next = next.withResources(next.resources().add(q.reward().copper(), q.reward().rations(), q.reward().potions()));
            if (q.reward().experience() > 0) next = applyExperience(next, q.reward().experience());
            return result(next, new ApEvent("quest_completed", q.reward().experience(),
                    "完成「" + q.title() + "」，获得 " + q.reward().experience() + " 点经验、" + q.reward().copper()
                            + " 枚铜币、" + q.reward().rations() + " 份口粮和 " + q.reward().potions() + " 瓶药水。",
                    complete.npcId(), q.questId()));
        }
        if (action instanceof FailQuest fail) return questTransition(state, fail.questId(), q -> q.fail(fail.reason()), "quest_failed");
        if (action instanceof RegisterNpc register) return result(state.withSystems(state.systems().withNpc(createNpc(register, content))),
                new ApEvent("npc_registered", 1, register.name() + "已登场。", register.npcId(), ""));
        if (action instanceof InteractNpc interact) {
            ApNpc current = npc(state, interact.npcId());
            var random = new java.util.SplittableRandom(interact.seed());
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
            Item item = createItem(content, acquire.name(), acquire.category(), acquire.tier(), new SplittableRandom(acquire.seed()));
            List<Item> inventory = new ArrayList<>(state.inventory());
            int index = -1;
            for (int i = 0; i < inventory.size(); i++) {
                if (inventory.get(i).name().equals(item.name())) { index = i; break; }
            }
            if (index >= 0) {
                Item old = inventory.get(index);
                if (!old.type().equals(item.type()) || !old.effect().equals(item.effect())
                        || old.weaponDamageBonus() != item.weaponDamageBonus()
                        || old.armorMitigationBonus() != item.armorMitigationBonus()) {
                    throw new IllegalArgumentException("同名道具已有不同的效果：" + item.name());
                }
                inventory.set(index, new Item(old.name(), old.type(), old.damage(), Math.addExact(old.quantity(), 1), old.effect(), old.price(), old.value(), old.weaponDamageBonus(), old.armorMitigationBonus()));
            } else inventory.add(item);
            return result(state.withInventory(inventory), new ApEvent("item_acquired", 1,
                    "获得「" + item.name() + "」。", "player", acquire.category()));
        }
        if (action instanceof StartBattle start) return startBattle(state, start, content);
        throw new IllegalArgumentException("Unsupported AP action");
    }

    /** 使用背包道具并报告实际恢复量。
     * @param state 结算前的 AP 状态
     * @param use 要使用的道具
     */
    private RulesetResolution<ApState, ApEvent> useItem(ApState state, UseItem use) {
        if (isPotion(use.itemName())) {
            int hp = Math.min(state.hpMax(), state.hpCurrent() + 10);
            return result(state.withVitality(hp, state.spCurrent()).withResources(state.resources().withPotions(state.resources().potions() - 1)),
                    itemUsed("药水", hp - state.hpCurrent(), 0));
        }
        Item used = usableItem(state, use.itemName());
        ApItemEffect effect = used.effect();
        int hp = Math.min(state.hpMax(), Math.addExact(state.hpCurrent(), effect.hpRecovery()));
        int sp = Math.min(state.spMax(), Math.addExact(state.spCurrent(), effect.spRecovery()));
        List<StatusEffect> statuses = effect.clearStatuses() ? new ArrayList<>() : new ArrayList<>(state.statusEffects());
        effect.statusApplications().forEach(status -> statuses.add(new StatusEffect(status.name(), status.duration(), status.penalty())));
        return result(state.withVitality(hp, sp).withStatusEffects(statuses).withInventory(consumeItem(state.inventory(), used)),
                itemUsed(used.name(), hp - state.hpCurrent(), sp - state.spCurrent()));
    }

    /** 创建使用道具后的确认事件。
     * @param name 已使用道具的名称
     * @param hp 实际恢复的生命点数
     * @param sp 实际恢复的法力点数
     */
    private static ApEvent itemUsed(String name, int hp, int sp) {
        return new ApEvent("use_item", hp, "使用「" + name + "」，恢复 " + hp + " 点生命和 " + sp + " 点法力。",
                "player", "player");
    }

    /** 取出满足使用条件的背包道具。
     * @param state 当前 AP 状态
     * @param name 背包中的道具名称
     */
    private static Item usableItem(ApState state, String name) {
        return state.inventory().stream().filter(item -> item.name().equals(name)
                && item.quantity() > 0 && item.effect().usable()).findFirst().orElseThrow();
    }

    /** 结算 AP 的恢复、状态和任务倒计时。
     * @param state 本轮开始时的 AP 角色状态
     * @param bonus 难度提供的额外生命恢复点数
     */
    private RulesetResolution<ApState, ApEvent> advanceDay(ApState state, int bonus) {
        int hpRecovery = Math.max(0, state.hpMax() / 4 + bonus);
        int spRecovery = state.spMax() / 2;
        ApState next = state.withVitality(Math.min(state.hpMax(), state.hpCurrent() + hpRecovery), Math.min(state.spMax(), state.spCurrent() + spRecovery))
                .withStatusEffects(tickStatusEffects(state.statusEffects()));
        List<ApQuest> quests = next.systems().questLog().stream().map(ApQuest::tickDay).toList();
        next = next.withSystems(next.systems().withQuests(quests));
        return result(next, new ApEvent("advance_day", 1));
    }

    private RulesetResolution<ApState, ApEvent> questTransition(ApState state, String id, java.util.function.UnaryOperator<ApQuest> transition, String event) {
        ApQuest current = state.systems().questLog().stream().filter(q -> q.questId().equals(id)).findFirst().orElseThrow();
        return result(state.withSystems(state.systems().replaceQuest(transition.apply(current))), new ApEvent(event, 1));
    }

    /** 按指定怪物素材生成战斗，若敌方先动则自动结算其行动。
     * @param state 当前 AP 状态
     * @param start 已校验的遭遇名称和怪物素材标识
     * @param content 包含已确认怪物素材的世界定义
     */
    private RulesetResolution<ApState, ApEvent> startBattle(ApState state, StartBattle start, ApContent content) {
        ApBattle.Combatant monster = monsterCombatant(content.monsters().get(start.monsterId()), state.difficulty());
        List<ApBattle.Combatant> combatants = List.of(playerCombatant(state), monster).stream()
                .sorted(Comparator.comparingInt(ApBattle.Combatant::speed).reversed().thenComparing(ApBattle.Combatant::id)).toList();
        List<String> order = combatants.stream().map(ApBattle.Combatant::id).toList();
        ApBattle.Snapshot battle = new ApBattle.Snapshot(1, 0, order, combatants, List.of(), true,
                ApBattle.Result.ACTIVE, start.encounterName(), ApBattle.Tactics.initial(), start.retreatOpen());
        return continueBattle(result(state.withSystems(state.systems().withBattle(battle)),
                new ApEvent("battle_started", 1, "遭遇了「" + monster.name() + "」。", "player", monster.id())), false, content);
    }

    public Item createItem(ApContent content, String name, String category, String tier,
                           RandomGenerator random) {
        if (content == null || random == null) throw new IllegalArgumentException("World and random source are required");
        var template = content.itemTemplates().get(category + ":" + tier);
        if (template == null) throw new IllegalArgumentException("Unknown item template");
        long value = template.valueRange().roll(random);
        ApItemEffect effect = new ApItemEffect(template.hpRecovery(), template.spRecovery(),
                template.clearsStatuses(), List.of(), 0, 0, 0);
        String type = switch (category) {
            case "weapon", "armor", "accessory" -> category;
            default -> "consumable";
        };
        return new Item(name, type, category.equals("weapon") ? "+" + template.weaponDamageBonus() : "",
                1, effect, value, value, template.weaponDamageBonus(), template.armorMitigationBonus());
    }

    private ApBattle.Combatant playerCombatant(ApState state) {
        int power = state.strength() + weaponDamage(state);
        int mitigation = Math.floorDiv(state.constitution(), 3) + armorMitigation(state);
        int baseAp = state.getBaseBattleAp();
        int maxAp = state.systems().hungry() ? Math.max(1, baseAp / 2) : baseAp;
        return new ApBattle.Combatant("player", state.characterName(), true, "", state.hpCurrent(), state.hpMax(), state.spCurrent(), state.spMax(), power, mitigation, state.dexterity() + state.level(), maxAp, maxAp, 0, 0, false, false, List.of(), 0, 0, List.of(), Set.of());
    }

    /** 按模板和难度生成执行普通攻击的怪物战斗单位。
     * @param monster 已确认的怪物素材数值
     * @param difficulty AP 难度标识
     */
    private ApBattle.Combatant monsterCombatant(MonsterDefinition monster, String difficulty) {
        DifficultyDefinition preset = difficultyPresets().get(difficulty);
        int hp = Math.max(1, scale(monster.maxHp(), preset.enemyHpMultiplierPercent()));
        int power = scale(monster.attackPower(), preset.enemyPowerMultiplierPercent());
        int ap = Math.max(BASIC_ATTACK_COST, scale(monster.maxAp(), preset.enemyApMultiplierPercent()));
        int xp = scale(10, preset.experienceMultiplierPercent());
        int copper = scale(1, preset.goldMultiplierPercent());
        return new ApBattle.Combatant("enemy-1", monster.name(), false, monster.id(), hp, hp, 0, 0,
                power, 0, 6, ap, ap, 0, 0, false, false, List.of(), xp, copper, List.of(), Set.of());
    }

    /** 应用已通过校验的战斗动作并记录实际效果。
     * @param state 当前 AP 状态
     * @param action 待执行的战斗动作
     * @param prepared 本次校验后的行动者、目标、模板能力与消耗
     * @param content 已确认的怪物素材，可为空
     */
    private RulesetResolution<ApState, ApEvent> battleAction(ApState state, BattleAction action,
                                                            PreparedBattleAction prepared, ApContent content) {
        ApBattle.Snapshot battle = state.battle();
        ApBattle.Tactics tactics = battle.tactics();
        ApBattle.ActionKind kind = action.action();
        ApBattle.Combatant actor = prepared.actor();
        ApBattle.Combatant target = prepared.target();
        Ability ability = prepared.ability();
        List<ApBattle.Combatant> values = new ArrayList<>(battle.combatants());
        int cost = prepared.apCost();
        int spCost = ability == null ? 0 : ability.spCost();
        int guardBefore = actor.guard();
        int powerUsed = 0;
        int apRestored = 0;
        int damage = 0;
        int hpRestored = 0;
        int spRestored = 0;
        String outcome = "";
        String effect = "";
        String eventType = "battle_action";
        String detail = "";
        List<ApEvent> statusEvents = new ArrayList<>();
        if (kind == ApBattle.ActionKind.ATTACK || kind == ApBattle.ActionKind.HEAVY || kind == ApBattle.ActionKind.RELEASE) {
            int power = switch (kind) {
                case HEAVY -> scale(actor.power(), 150);
                case RELEASE -> scale(actor.power(), tactics.pendingCharge().powerPercent());
                default -> actor.power();
            };
            powerUsed = power;
            DamageResult hit = damage(power, target);
            int appliedDamage = hit.damage();
            outcome = hit.outcome();
            if (kind == ApBattle.ActionKind.ATTACK && actor.player() && appliedDamage > 0 && tactics.weakness() == ApBattle.Weakness.READY) {
                tactics = tactics.withWeakness(ApBattle.Weakness.SPENT);
                appliedDamage = scale(appliedDamage, 150);
                outcome = "CRITICAL";
                eventType = "battle_critical";
                detail = "命中了已识别的弱点，触发暴击。";
            }
            if (kind == ApBattle.ActionKind.RELEASE) {
                tactics = tactics.withCharge(null);
                eventType = "battle_charge_released";
            }
            damage = Math.min(target.hp(), appliedDamage);
            detail += hit.description();
            target = applyDirectHit(target, hit, damage);
            MonsterDefinition monster = !actor.player() && content != null ? content.monsters().get(actor.monsterType()) : null;
            if (!actor.player() && kind == ApBattle.ActionKind.ATTACK && damage > 0 && target.alive()
                    && monster != null && monster.poisonous()) {
                target = applyStrikeStatus(state, actor, target, POISON, statusEvents);
            }
            actor = actor.update(actor.hp(), actor.sp(), actor.power(), actor.mitigation(), actor.currentAp() - cost, actor.guard(), action.action() == ApBattle.ActionKind.HEAVY ? 1 : actor.exposedRounds(), actor.defending(), actor.dodging(), actor.statuses(), actor.usedAbilities());
            values = replace(replace(values, actor), target);
        } else if (action.action() == ApBattle.ActionKind.DEFEND) {
            actor = actor.update(actor.hp(), actor.sp(), actor.power(), actor.mitigation(), actor.currentAp() - cost,
                    actor.guard(), actor.exposedRounds(), true, false, actor.statuses(), actor.usedAbilities());
            values = replace(values, actor);
            detail = "下一次直接命中的基础防御减免翻倍。";
        } else if (kind == ApBattle.ActionKind.WAIT) {
            eventType = "battle_wait";
            detail = "饥饿时等待不会恢复行动力。";
        } else if (kind == ApBattle.ActionKind.REST) {
            apRestored = Math.min(REST_RECOVERY, actor.maxAp() - actor.currentAp());
            actor = actor.withAp(actor.currentAp() + apRestored);
            values = replace(values, actor);
            eventType = "battle_rest";
            if (!actor.player() && tactics.pendingCharge() != null) {
                tactics = tactics.withCharge(null);
                detail = "行动点不足，取消蓄势。";
            }
            detail += "休息恢复了 " + apRestored + " 点行动点。";
        } else if (kind == ApBattle.ActionKind.INSPECT) {
            MonsterTactics known = monsterTactics(content, target);
            actor = actor.withAp(actor.currentAp() - cost);
            values = replace(values, actor);
            eventType = "battle_inspected";
            boolean found = known != null && !known.weaknessHint().isBlank();
            if (found && tactics.weakness() == ApBattle.Weakness.UNSEEN) {
                tactics = tactics.withWeakness(ApBattle.Weakness.READY);
                detail = known.weaknessHint() + "下一次命中的普通攻击将触发一次弱点暴击。";
            } else if (!found) {
                detail = "没有发现可利用的弱点。";
            }
            ApBattle.PendingCharge pending = tactics.pendingCharge();
            detail += pending != null
                    ? "已识别蓄势：第 " + pending.releaseRound() + " 轮敌方行动时将尝试扑击。" + pending.cue()
                    : "当前未发现蓄势。" + (known == null ? "" : known.attackHabit());
        } else if (kind == ApBattle.ActionKind.CHARGE) {
            MonsterTactics known = Objects.requireNonNull(monsterTactics(content, actor));
            int releaseRound = Math.addExact(battle.round(), 1);
            tactics = tactics.withCharge(new ApBattle.PendingCharge(releaseRound, known.releaseCost(),
                    known.releasePowerPercent(), known.chargeCue()));
            actor = actor.withAp(actor.currentAp() - cost);
            values = replace(values, actor);
            eventType = "battle_charge";
            detail = known.chargeCue() + "已开始蓄势，将在第 " + releaseRound + " 轮的敌方回合尝试扑击。";
        } else if (kind == ApBattle.ActionKind.NARRATIVE || kind == ApBattle.ActionKind.RETREAT) {
            actor = actor.withAp(actor.currentAp() - cost);
            values = replace(values, actor);
            if (kind == ApBattle.ActionKind.RETREAT) {
                eventType = "battle_retreated";
                outcome = "ESCAPED";
                detail = "已成功撤出本场战斗。";
            }
        } else if (action.action() == ApBattle.ActionKind.DODGE) {
            actor = actor.update(actor.hp(), actor.sp(), actor.power(), actor.mitigation(), actor.currentAp() - cost, actor.guard(), actor.exposedRounds(), false, true, actor.statuses(), actor.usedAbilities()); values = replace(values, actor);
        } else if (action.action() == ApBattle.ActionKind.FOCUS) {
            spRestored = Math.min(2, actor.maxSp() - actor.sp());
            actor = actor.update(actor.hp(), actor.sp() + spRestored, actor.power(), actor.mitigation(), actor.currentAp() - cost, actor.guard(), actor.exposedRounds(), actor.defending(), actor.dodging(), actor.statuses(), actor.usedAbilities());
            values = replace(values, actor);
        } else if (action.action() == ApBattle.ActionKind.ITEM) {
            if (isPotion(action.itemName())) {
                effect = "药水";
                hpRestored = Math.min(10, actor.maxHp() - actor.hp());
                actor = actor.update(actor.hp() + hpRestored, actor.sp(), actor.power(), actor.mitigation(), actor.currentAp() - cost, actor.guard(), actor.exposedRounds(), actor.defending(), actor.dodging(), actor.statuses(), actor.usedAbilities());
                state = state.withResources(state.resources().withPotions(state.resources().potions() - 1));
            } else {
                Item used = usableItem(state, action.itemName());
                effect = used.name();
                ApItemEffect itemEffect = used.effect();
                hpRestored = Math.min(itemEffect.hpRecovery(), actor.maxHp() - actor.hp());
                spRestored = Math.min(itemEffect.spRecovery(), actor.maxSp() - actor.sp());
                List<ApBattle.CombatStatus> statuses = itemEffect.clearStatuses() ? List.of() : actor.statuses();
                if (itemEffect.clearStatuses() && hasStatus(actor, POISON)) {
                    detail = "解除中毒。";
                }
                actor = actor.update(actor.hp() + hpRestored, actor.sp() + spRestored, actor.power(), actor.mitigation(), actor.currentAp() - cost, actor.guard(), actor.exposedRounds(), actor.defending(), actor.dodging(), statuses, actor.usedAbilities());
                state = state.withInventory(consumeItem(state.inventory(), used));
            }
            values = replace(values, actor);
        } else if (ability != null) {
            AbilityMechanic mechanic = ability.mechanic();
            Set<String> usedAbilities = new HashSet<>(actor.usedAbilities());
            if (mechanic.oncePerCombat()) usedAbilities.add(ability.id());
            List<ApBattle.CombatStatus> statuses = new ArrayList<>(actor.statuses());
            int nextGuard = actor.guard();
            int nextHp = actor.hp();
            switch (mechanic.category()) {
                case DAMAGE, ATTACK_MODIFIER, DAMAGE_DEBUFF, DOT -> {
                    int basePower = ability.templateId() != null || ability.power() > 0 ? ability.power()
                            : mechanic.power() > 0 ? mechanic.power() : actor.power();
                    int power = scale(basePower, mechanic.powerMultiplierPercent());
                    if (mechanic.category() == AbilityMechanic.Category.ATTACK_MODIFIER && mechanic.powerMultiplierPercent() == 100) power = scale(actor.power(), 150);
                    powerUsed = power;
                    DamageResult hit = damage(power, target);
                    damage = Math.min(target.hp(), hit.damage()); outcome = hit.outcome();
                    detail += hit.description();
                    target = applyDirectHit(target, hit, damage);
                    if (damage > 0 && target.alive() && (POISON.equals(mechanic.effect()) || VULNERABILITY.equals(mechanic.effect()))) {
                        target = applyStrikeStatus(state, actor, target, mechanic.effect(), statusEvents);
                    } else if (damage > 0 && target.alive()
                            && (mechanic.category() == AbilityMechanic.Category.DAMAGE_DEBUFF || mechanic.category() == AbilityMechanic.Category.DOT)) {
                        String statusEffect = mechanic.effect().isBlank() ? "hp_drain" : mechanic.effect();
                        List<ApBattle.CombatStatus> targetStatuses = new ArrayList<>(target.statuses());
                        targetStatuses.add(new ApBattle.CombatStatus(ability.name(), statusEffect, mechanic.amount(), Math.max(1, mechanic.duration())));
                        target = target.update(target.hp(), target.sp(), target.power(), target.mitigation(), target.currentAp(), target.guard(), target.exposedRounds(), target.defending(), target.dodging(), targetStatuses, target.usedAbilities());
                    }
                    values = replace(values, target);
                    if (mechanic.activation().equals("active") && mechanic.category() == AbilityMechanic.Category.ATTACK_MODIFIER) actor = actor.update(actor.hp(), actor.sp(), actor.power(), actor.mitigation(), actor.currentAp(), actor.guard(), 1, actor.defending(), actor.dodging(), statuses, usedAbilities);
                }
                case HEAL, SELF_HEAL -> {
                    hpRestored = Math.min(mechanic.healAmount(), actor.maxHp() - actor.hp());
                    nextHp += hpRestored;
                    if (mechanic.clearStatuses()) statuses.clear();
                }
                case DEBUFF -> {
                    List<ApBattle.CombatStatus> targetStatuses = new ArrayList<>(target.statuses());
                    String statusEffect = mechanic.effect().isBlank() ? "exposed" : mechanic.effect();
                    if (statusEffect.endsWith("_drain") && statusEffect.startsWith("mitigation")) {
                        int applied = Math.min(target.mitigation(), mechanic.amount());
                        target = target.update(target.hp(), target.sp(), target.power(), target.mitigation() - applied, target.currentAp(), target.guard(), target.exposedRounds(), target.defending(), target.dodging(), targetStatuses, target.usedAbilities());
                        statusEffect = "mitigation_restore";
                        targetStatuses.add(new ApBattle.CombatStatus(ability.name(), statusEffect, applied, Math.max(1, mechanic.duration())));
                    } else targetStatuses.add(new ApBattle.CombatStatus(ability.name(), statusEffect, mechanic.amount(), Math.max(1, mechanic.duration())));
                    target = target.update(target.hp(), target.sp(), target.power(), target.mitigation(), target.currentAp(), target.guard(), target.exposedRounds(), target.defending(), target.dodging(), targetStatuses, target.usedAbilities());
                    values = replace(values, target);
                }
                case SELF_BUFF -> {
                    if ("guard".equals(mechanic.buffStat())) nextGuard += mechanic.buffAmount();
                    statuses.add(new ApBattle.CombatStatus(ability.name(), "barrier", mechanic.buffAmount(), Math.max(1, mechanic.duration())));
                }
                default -> { }
            }
            actor = actor.update(nextHp, actor.sp() - spCost, actor.power(), actor.mitigation(), actor.currentAp() - cost, nextGuard,
                    actor.exposedRounds(), actor.defending(), actor.dodging(), statuses, usedAbilities);
            values = replace(values, actor);
            effect = ability.name();
            if (outcome.isBlank()) outcome = "ABILITY";
        }
        String targetId = target == null ? actor.id() : target.id();
        ApBattle.BattleEvent event = new ApBattle.BattleEvent(battle.round(), actor.id(), action.action(), targetId,
                cost, spCost, powerUsed, damage, hpRestored, outcome, effect);
        List<ApBattle.BattleEvent> log = new ArrayList<>(battle.log());
        log.add(event);
        ApBattle.Result result = kind == ApBattle.ActionKind.RETREAT ? ApBattle.Result.ESCAPED : battleResult(values);
        ApBattle.Snapshot nextBattle = battle.with(battle.round(), battle.turnIndex(), values, log,
                result == ApBattle.Result.ACTIVE, result, tactics);
        ApState next = state.withVitality(playerHp(values, state.hpCurrent()), playerSp(values, state.spCurrent()))
                .withSystems(state.systems().withBattle(nextBattle));
        int guard = actor.guard() - guardBefore;
        String actionName = switch (action.action()) {
            case ATTACK -> "普通攻击";
            case DEFEND -> "防御";
            case NARRATIVE -> "叙事行动";
            case REST -> "战斗休息";
            case INSPECT -> "战术观察";
            case CHARGE -> "蓄势";
            case RELEASE -> "扑击";
            case RETREAT -> "撤退";
            case WAIT -> "等待";
            case SKILL, SPELL, ITEM -> effect;
            default -> action.action().name().toLowerCase(Locale.ROOT);
        };
        String description = actor.name() + "使用「" + actionName + "」，消耗 " + cost + " 点行动力、" + spCost + " 点法力。" + detail;
        if (target != null && !outcome.isBlank()) description += "对「" + target.name() + "」造成 " + damage + " 点伤害。";
        if (hpRestored > 0) description += "恢复 " + hpRestored + " 点生命。";
        if (spRestored > 0) description += "恢复 " + spRestored + " 点法力。";
        if (guard > 0) description += "获得 " + guard + " 点护盾。";
        if (result == ApBattle.Result.VICTORY) description += "敌方已被击败。";
        if (result == ApBattle.Result.DEFEAT) description += "玩家已被击败。";
        long amount = kind == ApBattle.ActionKind.REST ? apRestored
                : target != null ? damage : Math.max(hpRestored + spRestored, guard);
        List<ApEvent> confirmed = new ArrayList<>();
        confirmed.add(new ApEvent(eventType, amount, description, actor.id(), targetId));
        confirmed.addAll(statusEvents);
        return new RulesetResolution<>(next, confirmed);
    }

    /** 结算直接命中并消耗这次命中使用的防御和破绽。
     * @param target 受击目标
     * @param hit 直接攻击的判定
     * @param damage 实际生命损失
     */
    private static Combatant applyDirectHit(Combatant target, DamageResult hit, int damage) {
        boolean landed = !"DODGE".equals(hit.outcome());
        List<CombatStatus> statuses = landed ? target.statuses().stream()
                .filter(status -> !VULNERABILITY.equals(status.effect())).toList() : target.statuses();
        return target.update(target.hp() - damage, target.sp(), target.power(), target.mitigation(), target.currentAp(),
                target.guard(), target.exposedRounds(), target.defending() && !landed, false, statuses, target.usedAbilities());
    }

    /** 对存活且刚被命中的目标施加单份破绽或中毒。
     * @param state 当前 AP 角色状态，提供本局难度
     * @param actor 施加状态的战斗单位
     * @param target 被命中的存活目标
     * @param effect 稳定的破绽或中毒标识
     * @param events 累积待返回的状态确认事件
     */
    private Combatant applyStrikeStatus(ApState state, Combatant actor, Combatant target, String effect,
                                       List<ApEvent> events) {
        boolean poison = POISON.equals(effect);
        int amount = poison ? difficultyPresets().get(state.difficulty()).poisonPercent() : VULNERABILITY_LOSS;
        int ticks = poison ? poisonDuration.getAsInt() : 2;
        int duration = target.statuses().stream().filter(status -> effect.equals(status.effect()))
                .mapToInt(CombatStatus::duration).max().orElse(0);
        int remaining = Math.max(ticks, duration);
        String name = poison ? "中毒" : "破绽";
        List<CombatStatus> statuses = new ArrayList<>(target.statuses());
        statuses.removeIf(status -> effect.equals(status.effect()));
        statuses.add(new CombatStatus(name, effect, amount, remaining));
        String detail = poison ? "，每次行动前扣最大生命的 " + amount + "%，剩 " + remaining + " 次。" : "，下次直接受击减免降低 " + amount + " 点。";
        events.add(new ApEvent(poison ? "battle_poison_applied" : "battle_vulnerability_applied", remaining,
                "「" + target.name() + "」获得" + name + detail, actor.id(), target.id()));
        return target.withStatuses(statuses);
    }

    /** 查询战斗单位是否持有指定的状态。
     * @param unit 当前战斗单位
     * @param effect 状态稳定标识
     */
    private static boolean hasStatus(Combatant unit, String effect) {
        return unit.statuses().stream().anyMatch(status -> effect.equals(status.effect()));
    }

    /** 自动轮转到玩家下一次行动，或在当前结算内发放胜利奖励。
     * @param initial 开战或单次玩家行动后的状态和确认事件
     * @param playerActed 是否已消耗当前玩家回合的行动机会
     * @param content 已确认的怪物素材，可为空
     */
    private RulesetResolution<ApState, ApEvent> continueBattle(RulesetResolution<ApState, ApEvent> initial,
                                                               boolean playerActed, ApContent content) {
        ApState state = initial.nextState();
        List<ApEvent> events = new ArrayList<>(initial.events());
        if (playerActed && state.battle().active()) {
            RulesetResolution<ApState, ApEvent> turn = advanceBattle(state);
            state = turn.nextState();
            events.addAll(turn.events());
        }
        while (state.battle().active() && !state.battle().currentActor().player()) {
            BattleAction action = enemyAction(state.battle(), content);
            RulesetResolution<ApState, ApEvent> acted = battleAction(state, action,
                    prepareBattleAction(state, action, false, content), content);
            state = acted.nextState();
            events.addAll(acted.events());
            if (state.battle().active()) {
                RulesetResolution<ApState, ApEvent> turn = advanceBattle(state);
                state = turn.nextState();
                events.addAll(turn.events());
            }
        }
        if (!state.battle().active() && state.battle().result() != ApBattle.Result.ESCAPED) {
            RulesetResolution<ApState, ApEvent> settled = settleBattle(state);
            state = settled.nextState();
            events.addAll(settled.events());
        }
        return new RulesetResolution<>(state, events);
    }

    /** 按已宣布动作、蓄势资格、普攻和休息的优先级选择敌方唯一行动。
     * @param battle 当前由存活敌方行动的战斗快照
     * @param content 已确认的怪物素材，可为空
     */
    private BattleAction enemyAction(ApBattle.Snapshot battle, ApContent content) {
        ApBattle.Combatant actor = battle.currentActor();
        ApBattle.PendingCharge pending = battle.tactics().pendingCharge();
        if (pending != null) {
            return actor.currentAp() >= pending.releaseCost()
                    ? new BattleAction(ApBattle.ActionKind.RELEASE, "player", "", "")
                    : new BattleAction(ApBattle.ActionKind.REST, "", "", "");
        }
        MonsterTactics known = monsterTactics(content, actor);
        if (known != null && !battle.tactics().chargeUsed()
                && 100L * actor.hp() <= (long) known.chargeHpPercent() * actor.maxHp()
                && actor.currentAp() >= known.chargeCost() + known.releaseCost()) {
            return new BattleAction(ApBattle.ActionKind.CHARGE, "", "", "");
        }
        return actor.currentAp() >= BASIC_ATTACK_COST
                ? new BattleAction(ApBattle.ActionKind.ATTACK, "player", "", "")
                : new BattleAction(ApBattle.ActionKind.REST, "", "", "");
    }

    /** 读取当前怪物素材配置的战术规则。
     * @param content 已确认的素材集合，可为空
     * @param enemy 本场的敌方单位
     */
    private MonsterTactics monsterTactics(ApContent content, ApBattle.Combatant enemy) {
        MonsterDefinition monster = content == null ? null : content.monsters().get(enemy.monsterType());
        return monster == null ? null : monster.tactics();
    }

    /** 推进到下一个存活单位，处理轮次效果并保留剩余 AP。
     * @param state 当前 AP 状态
     */
    private RulesetResolution<ApState, ApEvent> advanceBattle(ApState state) {
        ApBattle.Snapshot battle = state.systems().battle();
        int next = battle.turnIndex(); int round = battle.round();
        for (int i = 0; i < battle.turnOrder().size(); i++) { next = (next + 1) % battle.turnOrder().size(); if (battle.combatant(battle.turnOrder().get(next)).alive()) break; }
        boolean newRound = next <= battle.turnIndex();
        int selected = next;
        if (newRound) round++;
        List<ApEvent> events = new ArrayList<>();
        List<ApBattle.Combatant> refreshed = new ArrayList<>();
        for (ApBattle.Combatant combatant : battle.combatants()) {
            refreshed.add(tickCombatant(combatant, newRound, combatant.id().equals(battle.turnOrder().get(selected)), events));
        }
        ApBattle.Result outcome = battleResult(refreshed);
        boolean active = outcome == ApBattle.Result.ACTIVE;
        String nextId = battle.turnOrder().get(next);
        if (active && refreshed.stream().noneMatch(unit -> unit.id().equals(nextId) && unit.alive())) {
            while (true) {
                next = (next + 1) % battle.turnOrder().size();
                String candidate = battle.turnOrder().get(next);
                ApBattle.Combatant alive = refreshed.stream().filter(unit -> unit.id().equals(candidate) && unit.alive())
                        .findFirst().orElse(null);
                if (alive == null) continue;
                refreshed = replace(refreshed, tickCombatant(alive, false, true, events));
                break;
            }
        }
        ApBattle.Snapshot snapshot = battle.with(round, next, refreshed, battle.log(), active, outcome, battle.tactics());
        ApState updated = state.withVitality(playerHp(refreshed, state.hpCurrent()), playerSp(refreshed, state.spCurrent()))
                .withSystems(state.systems().withBattle(snapshot));
        if (!active) {
            events.add(new ApEvent(outcome == ApBattle.Result.VICTORY ? "battle_victory" : "battle_defeat", 0,
                    outcome == ApBattle.Result.VICTORY ? "敌方已被击败。" : "玩家已被击败。", "", ""));
            return new RulesetResolution<>(updated, events);
        }
        ApBattle.Combatant actor = snapshot.currentActor();
        events.add(new ApEvent("battle_turn", round, "第 " + round + " 轮，轮到「" + actor.name() + "」行动。",
                actor.id(), ""));
        return new RulesetResolution<>(updated, events);
    }

    /** 确认战斗结束并结算一次战利奖励。
     * @param state 当前 AP 状态
     */
    private RulesetResolution<ApState, ApEvent> settleBattle(ApState state) {
        ApBattle.Snapshot battle = state.battle();
        if (battle.result() == ApBattle.Result.VICTORY) {
            long xp = battle.combatants().stream().filter(c -> !c.player()).mapToLong(ApBattle.Combatant::experienceReward).sum();
            long copper = battle.combatants().stream().filter(c -> !c.player()).mapToLong(ApBattle.Combatant::copperReward).sum();
            ApState next = applyExperience(state.withResources(state.resources().add(copper, 0, 0)), xp);
            List<Item> inventory = new ArrayList<>(next.inventory());
            for (String loot : battle.combatants().stream().filter(c -> !c.player()).flatMap(c -> c.lootItems().stream()).toList()) {
                inventory.add(new Item(loot, "loot", "", 1));
            }
            next = next.withInventory(inventory);
            return result(next, new ApEvent("battle_settled", xp, "战斗获胜，获得 " + xp + " 点经验和 " + copper + " 枚铜币。",
                    "player", ""));
        }
        return result(state, new ApEvent("battle_settled", 0, "战斗已结束，未获得胜利奖励。", "player", ""));
    }

    private ApBattle.Result battleResult(List<ApBattle.Combatant> combatants) {
        boolean playerAlive = combatants.stream().anyMatch(c -> c.player() && c.alive());
        boolean enemiesAlive = combatants.stream().anyMatch(c -> !c.player() && c.alive());
        return !playerAlive ? ApBattle.Result.DEFEAT : !enemiesAlive ? ApBattle.Result.VICTORY : ApBattle.Result.ACTIVE;
    }

    /** 根据攻击威力和目标防御状态计算伤害。
     * @param power 本次实际攻击威力
     * @param target 受到攻击的存活战斗单位
     */
    private DamageResult damage(int power, ApBattle.Combatant target) {
        if (target.dodging() && target.speed() >= power) return new DamageResult(0, "DODGE", "");
        boolean vulnerable = hasStatus(target, VULNERABILITY);
        int base = Math.max(0, target.mitigation() - (vulnerable ? VULNERABILITY_LOSS : 0));
        int mitigation = base * (target.defending() ? 2 : 1) + target.guard();
        String description = vulnerable ? "命中破绽，基础减免降低 " + (target.mitigation() - base) + " 点。" : "";
        if (target.defending()) description += "防御使基础减免从 " + base + " 翻倍至 " + base * 2 + "，防御已消耗。";
        int effectivePower = target.exposedRounds() > 0 ? scale(power, 150) : power;
        int value = Math.max(1, effectivePower - mitigation);
        if (mitigation > 0 && effectivePower > mitigation * 3) return new DamageResult(Math.multiplyExact(value, 2), "OVERWHELM", description);
        return new DamageResult(value, "HIT", description);
    }

    /** 推进状态效果，轮到该单位时清除上一行动保留的防御姿态。
     * @param combatant 当前战斗单位
     * @param newRound 是否开始新的战斗轮次
     * @param active 是否轮到该单位行动
     * @param events 累积的战斗确认事件
     */
    private ApBattle.Combatant tickCombatant(ApBattle.Combatant combatant, boolean newRound, boolean active, List<ApEvent> events) {
        int hp = combatant.hp();
        int ap = combatant.currentAp();
        int mitigation = combatant.mitigation();
        int exposed = Math.max(0, combatant.exposedRounds() - (newRound ? 1 : 0));
        List<ApBattle.CombatStatus> statuses = new ArrayList<>();
        if (active && combatant.defending()) {
            events.add(new ApEvent("battle_defense_expired", 0,
                    "「" + combatant.name() + "」的防御姿态已结束。", combatant.id(), combatant.id()));
        }
        for (ApBattle.CombatStatus status : combatant.statuses()) {
            if (POISON.equals(status.effect()) || VULNERABILITY.equals(status.effect())) {
                if (!active) {
                    statuses.add(status);
                    continue;
                }
                int remaining = status.duration() - 1;
                if (POISON.equals(status.effect())) {
                    int damage = Math.min(hp, Math.max(1, (int) ((long) combatant.maxHp() * status.amount() / 100)));
                    hp -= damage;
                    events.add(new ApEvent("battle_poison_tick", damage,
                            "「" + combatant.name() + "」在行动前受到 " + damage + " 点毒伤，剩 " + remaining + " 次。",
                            combatant.id(), combatant.id()));
                } else if (remaining == 0) {
                    events.add(new ApEvent("battle_vulnerability_expired", 0,
                            "「" + combatant.name() + "」的破绽已消失。", combatant.id(), combatant.id()));
                }
                if (remaining > 0) statuses.add(new CombatStatus(status.name(), status.effect(), status.amount(), remaining));
                continue;
            }
            int nextDuration = status.duration() > 0 && newRound ? status.duration() - 1 : status.duration();
            if (newRound && "hp_drain".equals(status.effect())) hp = Math.max(0, hp - status.amount());
            if (newRound && "ap_drain".equals(status.effect())) ap = Math.max(0, ap - status.amount());
            if (newRound && "mitigation_restore".equals(status.effect()) && nextDuration <= 0) mitigation += status.amount();
            if (nextDuration != 0) statuses.add(new ApBattle.CombatStatus(status.name(), status.effect(), status.amount(), nextDuration));
        }
        return combatant.update(hp, combatant.sp(), combatant.power(), mitigation, ap,
                newRound && combatant.guard() > 0 ? Math.max(0, combatant.guard() - 1) : combatant.guard(), exposed,
                !active && combatant.defending(), !active && combatant.dodging(), statuses, combatant.usedAbilities());
    }

    private int playerHp(List<ApBattle.Combatant> combatants, int fallback) { return combatants.stream().filter(ApBattle.Combatant::player).mapToInt(ApBattle.Combatant::hp).findFirst().orElse(fallback); }
    private int playerSp(List<ApBattle.Combatant> combatants, int fallback) { return combatants.stream().filter(ApBattle.Combatant::player).mapToInt(ApBattle.Combatant::sp).findFirst().orElse(fallback); }
    /** 记录直接攻击的伤害和用于叙事的减免说明。 */
    private record DamageResult(int damage, String outcome, String description) {}

    private ApBattle.Combatant target(ApBattle.Snapshot battle, String id) { return id == null ? null : battle.combatants().stream().filter(c -> c.id().equals(id) && c.alive()).findFirst().orElse(null); }
    private List<ApBattle.Combatant> replace(List<ApBattle.Combatant> values, ApBattle.Combatant replacement) { return values.stream().map(c -> c.id().equals(replacement.id()) ? replacement : c).toList(); }
    private Ability findAbility(ApState state, String id) { return state.skills().stream().filter(a -> a.id().equals(id)).findFirst().orElseGet(() -> state.spells().stream().filter(a -> a.id().equals(id)).findFirst().orElse(null)); }

    /** 组装持久化能力以及结算使用的能力视图。
     * @param definition AP 解码后的能力定义
     * @param templateId 绑定的登记规则标识，底层独立定义可为空
     */
    private static Ability learnedAbility(AbilityDefinition definition, String templateId) {
        return new Ability(definition.id(), definition.kind(), definition.tier(), definition.apCost(), definition.spCost(),
                definition.power(), definition.name(), definition.effectHint(), definition.description(), definition.mechanic(), templateId);
    }
    /** 根据已确认素材登记 NPC 并应用一次性初始库存。
     * @param input 登记参数和已生成的初始库存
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
                template != null && template.sellsItems(), template != null && template.givesQuests(), scheduleTemplate,
                input.inventory(), input.copper());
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
    private int weaponDamage(ApState state) { return state.inventory().stream().filter(i -> i.name().equals(state.equipment().weapon())).mapToInt(i -> i.weaponDamageBonus() > 0 ? i.weaponDamageBonus() : parseDamage(i.damage(), 3)).findFirst().orElse(3); }
    private int armorMitigation(ApState state) { return state.inventory().stream().filter(i -> i.name().equals(state.equipment().armor())).mapToInt(i -> i.armorMitigationBonus()).findFirst().orElse(state.archetype().equals("swordsman") || "custom".equals(state.archetype()) ? 1 : 0); }
    private int parseDamage(String raw, int fallback) { try { return Integer.parseInt(raw == null ? "" : raw.replace("+", "").trim()); } catch (NumberFormatException exception) { return fallback; } }
    private List<Item> consumeItem(List<Item> inventory, Item used) { var next = new ArrayList<>(inventory); int index = next.indexOf(used); if (used.quantity() <= 1) next.remove(index); else next.set(index, new Item(used.name(), used.type(), used.damage(), used.quantity() - 1, used.effect(), used.price(), used.value(), used.weaponDamageBonus(), used.armorMitigationBonus())); return List.copyOf(next); }
    private int scale(int value, int percent) { return Math.floorDiv(Math.multiplyExact(value, percent), 100); }
    private ApState applyExperience(ApState state, long amount) { long xp = Math.addExact(state.xp(), amount); int level = state.level(); long need = state.xpToNext(); while (xp >= need) { xp -= need; level = Math.addExact(level, 1); need = Math.multiplyExact(level, 100L); } return state.withProgression(level, xp, need); }
    private List<StatusEffect> tickStatusEffects(List<StatusEffect> effects) { return effects.stream().filter(e -> e.duration() > 1).map(e -> new StatusEffect(e.name(), e.duration() - 1, e.penalty())).toList(); }
    /** 判断名称是否指向单独计数的基础药水资源。
     * @param name 物品名称或基础药水标识，可为空
     */
    static boolean isPotion(String name) { return "potion".equalsIgnoreCase(name) || "药水".equals(name); }
    private RulesetResolution<ApState, ApEvent> result(ApState state, ApEvent event) { return new RulesetResolution<>(state, List.of(event)); }
    @Override public ApProjection project(ApState state) { return new ApProjection(state); }

    private record Archetype(int strength, int dexterity, int intelligence, int constitution, int wisdom, int charisma, String weapon, String damage, String armor) {}
    public record ApInitializationRequest(String characterName, int age, String gender, String archetype, String difficulty) {}

    public record ApState(String characterName, int age, String gender, String archetype, String difficulty, int level, long xp, long xpToNext, int strength, int dexterity, int constitution, int intelligence, int wisdom, int charisma, int hpCurrent, int hpMax, int spCurrent, int spMax, List<Item> inventory, Equipment equipment, Resources resources, Talent uniqueTalent, List<StatusEffect> statusEffects, List<Ability> skills, List<Ability> spells, ApSystems systems) implements GameState {
        public ApState { inventory = inventory == null ? List.of() : List.copyOf(inventory); statusEffects = statusEffects == null ? List.of() : List.copyOf(statusEffects); skills = skills == null ? List.of() : List.copyOf(skills); spells = spells == null ? List.of() : List.copyOf(spells); systems = systems == null ? ApSystems.empty() : systems; }
        public ApState(String characterName, int age, String gender, String archetype, String difficulty, int level, long xp, long xpToNext, int strength, int dexterity, int constitution, int intelligence, int wisdom, int charisma, int hpCurrent, int hpMax, int spCurrent, int spMax, List<Item> inventory, Equipment equipment, Resources resources, Talent uniqueTalent) { this(characterName, age, gender, archetype, difficulty, level, xp, xpToNext, strength, dexterity, constitution, intelligence, wisdom, charisma, hpCurrent, hpMax, spCurrent, spMax, inventory, equipment, resources, uniqueTalent, List.of(), List.of(), List.of(), ApSystems.empty()); }
        public ApState(String characterName, int age, String gender, String archetype, String difficulty, int level, long xp, long xpToNext, int strength, int dexterity, int constitution, int intelligence, int wisdom, int charisma, int hpCurrent, int hpMax, int spCurrent, int spMax, List<Item> inventory, Equipment equipment, Resources resources, Talent uniqueTalent, List<StatusEffect> statusEffects) { this(characterName, age, gender, archetype, difficulty, level, xp, xpToNext, strength, dexterity, constitution, intelligence, wisdom, charisma, hpCurrent, hpMax, spCurrent, spMax, inventory, equipment, resources, uniqueTalent, statusEffects, List.of(), List.of(), ApSystems.empty()); }
        /** 应用天赋的初始生命上限加成。
         * @param bonus 非负生命点数
         */
        public ApState withStartingHealthBonus(int bonus) {
            return copy(hpCurrent + bonus, hpMax + bonus, spCurrent, spMax, inventory, equipment, resources,
                    uniqueTalent, statusEffects, skills, spells, systems);
        }
        /** 计算未受饥饿影响的战斗行动力上限。 */
        @JsonProperty(access = JsonProperty.Access.READ_ONLY)
        public int getBaseBattleAp() { return Math.min(12, 4 + dexterity / 3 + level / 3); }

        public ApState withVitality(int hp, int sp) { return copy(hp, hpMax, sp, spMax, inventory, equipment, resources, uniqueTalent, statusEffects, skills, spells, systems); }
        public ApState withResources(Resources value) { return copy(hpCurrent, hpMax, spCurrent, spMax, inventory, equipment, value, uniqueTalent, statusEffects, skills, spells, systems); }
        public ApState withStatusEffect(StatusEffect effect) { var next = new ArrayList<>(statusEffects); next.add(effect); return withStatusEffects(next); }
        public ApState withStatusEffects(List<StatusEffect> value) { return copy(hpCurrent, hpMax, spCurrent, spMax, inventory, equipment, resources, uniqueTalent, value, skills, spells, systems); }
        public ApState withProgression(int value, long nextXp, long nextNeed) { return new ApState(characterName, age, gender, archetype, difficulty, value, nextXp, nextNeed, strength, dexterity, constitution, intelligence, wisdom, charisma, hpCurrent, hpMax, spCurrent, spMax, inventory, equipment, resources, uniqueTalent, statusEffects, skills, spells, systems); }
        public ApState withSkillsAdd(Ability ability) { var next = new ArrayList<>(skills); next.add(ability); return copy(hpCurrent, hpMax, spCurrent, spMax, inventory, equipment, resources, uniqueTalent, statusEffects, next, spells, systems); }
        public ApState withSpellsAdd(Ability ability) { var next = new ArrayList<>(spells); next.add(ability); return copy(hpCurrent, hpMax, spCurrent, spMax, inventory, equipment, resources, uniqueTalent, statusEffects, skills, next, systems); }
        public ApState withEquipment(Equipment value) { return copy(hpCurrent, hpMax, spCurrent, spMax, inventory, value, resources, uniqueTalent, statusEffects, skills, spells, systems); }
        public ApState withInventory(List<Item> value) { return copy(hpCurrent, hpMax, spCurrent, spMax, value, equipment, resources, uniqueTalent, statusEffects, skills, spells, systems); }
        public ApState withSystems(ApSystems value) { return copy(hpCurrent, hpMax, spCurrent, spMax, inventory, equipment, resources, uniqueTalent, statusEffects, skills, spells, value); }
        public List<ApQuest> questLog() { return systems.questLog(); }
        public List<ApNpc> npcs() { return systems.npcs(); }
        public ApBattle.Snapshot battle() { return systems.battle(); }
        private ApState copy(int hp, int maxHp, int sp, int maxSp, List<Item> items, Equipment gear, Resources values, Talent talent, List<StatusEffect> effects, List<Ability> learnedSkills, List<Ability> learnedSpells, ApSystems stateSystems) { return new ApState(characterName, age, gender, archetype, difficulty, level, xp, xpToNext, strength, dexterity, constitution, intelligence, wisdom, charisma, hp, maxHp, sp, maxSp, items, gear, values, talent, effects, learnedSkills, learnedSpells, stateSystems); }
        public boolean hasAbility(String id) { return skills.stream().anyMatch(a -> a.id().equals(id)) || spells.stream().anyMatch(a -> a.id().equals(id)); }
        public long attribute(String name) { return switch (name) { case "STR" -> strength; case "DEX" -> dexterity; case "CON" -> constitution; case "INT" -> intelligence; case "WIS" -> wisdom; case "CHA" -> charisma; case "level" -> level; default -> 0; }; }
    }

    public record Item(String name, String type, String damage, int quantity, ApItemEffect effect,
                       long price, long value, int weaponDamageBonus, int armorMitigationBonus) {
        public Item { if (name == null || name.isBlank() || quantity < 0 || price < 0 || value < 0 || weaponDamageBonus < 0 || armorMitigationBonus < 0) throw new IllegalArgumentException("Invalid item"); effect = effect == null ? ApItemEffect.none() : effect; }
        public Item(String name, String type, String damage, int quantity) { this(name, type, damage, quantity, ApItemEffect.none(), 0, 0, 0, 0); }
        public Item(String name, String type, String damage, int quantity, ApItemEffect effect, long price, long value) { this(name, type, damage, quantity, effect, price, value, 0, 0); }

        /** 复制同一件物品的所有属性，仅替换数量。
         * @param nextQuantity 复制后的非负数量
         */
        public Item withQuantity(int nextQuantity) {
            return new Item(name, type, damage, nextQuantity, effect, price, value, weaponDamageBonus, armorMitigationBonus);
        }
    }
    public record Equipment(String weapon, String armor) { public Equipment withWeapon(String value) { return new Equipment(value, armor); } public Equipment withArmor(String value) { return new Equipment(weapon, value); } }
    public record Resources(long copper, long rations, long potions) { public Resources { if (copper < 0 || rations < 0 || potions < 0) throw new IllegalArgumentException("Resources must not be negative"); } public Resources withRations(long value) { return new Resources(copper, value, potions); } public Resources withPotions(long value) { return new Resources(copper, rations, value); } public Resources add(long c, long r, long p) { return new Resources(Math.addExact(copper, c), Math.addExact(rations, r), Math.addExact(potions, p)); } }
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
    public record EquipItem(String itemName, String slot) implements ApAction { public String type() { return "equip_item"; } }
    public record UseItem(String itemName) implements ApAction { public String type() { return "use_item"; } }
    public record OfferQuest(ApQuest quest) implements ApAction { public String type() { return "offer_quest"; } }
    public record AcceptQuest(String questId) implements ApAction { public String type() { return "accept_quest"; } }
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
    /** 登记一个 NPC 及其初始资产。
     * @param npcId 稳定的 NPC 实例标识
     * @param name 展示名称
     * @param npcType 已确认的 NPC 素材标识
     * @param location 初始地点
     * @param seed 初始性格选择的随机种子
     * @param inventory 初始物品库存，允许为空列表
     * @param copper 初始铜币余额
     */
    public record RegisterNpc(String npcId, String name, String npcType, String location, long seed,
                              List<Item> inventory, long copper) implements ApAction {
        /** 复制库存并拒绝负余额。 */
        public RegisterNpc {
            inventory = List.copyOf(inventory);
            if (copper < 0) throw new IllegalArgumentException("NPC 初始铜币不能为负数");
        }

        /** 返回引擎登记动作标识。 */
        public String type() { return "register_npc"; }
    }

    /** 玩家与一个已登记 NPC 的双向交换意图。
     * @param npcId 交易对象的实例标识
     * @param give 玩家交付的资产，可为空的一侧用空资产表示
     * @param receive NPC 交付的资产，可为空的一侧用空资产表示
     */
    public record ExchangeWithNpc(String npcId, ExchangeSide give, ExchangeSide receive) implements ApAction {
        /** 返回引擎交换动作标识。 */
        public String type() { return "exchange_with_npc"; }
    }

    /** 描述一侧交付的铜币、物品或空资产。
     * @param copper 铜币枚数，非铜币时为零
     * @param itemName 现有库存中的精确物品名，非物品时为空字符串
     * @param quantity 物品件数，非物品时为零
     */
    public record ExchangeSide(long copper, String itemName, int quantity) {
        /** 每侧只允许铜币、物品或空资产之一。 */
        public ExchangeSide {
            if (itemName == null || copper < 0 || quantity < 0 || (itemName.isBlank() != (quantity == 0))
                    || (copper > 0 && quantity > 0)) {
                throw new IllegalArgumentException("交易每侧最多交付一种资产，数量须为正整数");
            }
        }
    }
    public record InteractNpc(String npcId, String action, ApNpc.InteractionResult result, long seed, long day) implements ApAction { public InteractNpc(String npcId, String action, ApNpc.InteractionResult result, long seed) { this(npcId, action, result, seed, 0); } public String type() { return "interact_npc"; } }
    public record TickNpcs(long seed, long day) implements ApAction { public TickNpcs(long seed) { this(seed, 0); } public String type() { return "tick_npcs"; } }
    public record RecordNpcLifeEvent(String npcId, String description, long day) implements ApAction { public String type() { return "record_npc_life_event"; } }
    public record SetNpcStatus(String npcId, ApNpc.Status status) implements ApAction { public String type() { return "set_npc_status"; } }
    public record AcquireItem(String name, String category, String tier, long seed) implements ApAction { public String type() { return "acquire_item"; } }
    /** 按 GM 指定的素材发起普通遭遇。
     * @param encounterName 遭遇展示名称
     * @param monsterId 已登记的怪物素材标识
     * @param retreatOpen GM 已根据场景确认的退路是否畅通
     */
    public record StartBattle(String encounterName, String monsterId, boolean retreatOpen) implements ApAction {
        /** 返回开始战斗的动作标识。 */
        public String type() { return "start_battle"; }
    }
    public record BattleAction(ApBattle.ActionKind action, String targetId, String abilityId, String itemName) implements ApAction { public String type() { return "battle_action"; } }
    /** 记录 AP 引擎确认的状态变化，供叙事和接口返回。
     * @param type AP 事件类型
     * @param amount 实际变化量，单位由事件类型决定
     * @param levelsGained 本次提升的等级数，未升级时为零
     * @param description 供叙事使用的权威结果
     * @param subject 行动者标识，可为空字符串
     * @param target 受影响的实体标识，可为空字符串
     */
    public record ApEvent(String type, long amount, int levelsGained, String description, String subject, String target) {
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
    public record ApProjection(ApState state) {}
}
