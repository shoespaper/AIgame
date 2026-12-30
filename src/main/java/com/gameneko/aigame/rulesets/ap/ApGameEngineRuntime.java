package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.rulesets.ap.ApContent.AbilityDefinition;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.Ability;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.InventoryPayment;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ExchangeWithNpc;
import com.gameneko.aigame.rulesets.ap.ApItem;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.RegisterNpc;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.ActionSource;
import com.gameneko.aigame.engine.ActionValidation;
import com.gameneko.aigame.engine.CharacterProfile;
import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.engine.EngineActionChoice;
import com.gameneko.aigame.engine.EngineActionChoice.AssetExchange;
import com.gameneko.aigame.engine.EngineResolution;
import com.gameneko.aigame.engine.EngineResolution.TimeAdvance;
import com.gameneko.aigame.engine.GameEngineRuntime;
import com.gameneko.aigame.engine.InitializationField;
import com.gameneko.aigame.engine.InitializationSchema;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.engine.RulesetResolution;
import com.gameneko.aigame.engine.SupportedAction;
import com.gameneko.aigame.engine.WorldEvent;
import com.gameneko.aigame.engine.WorldState;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import java.util.Locale;
import java.util.Objects;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** 为 AP 规则提供引擎中立接口所需的初始化、动作校验与状态投影适配。 */
public final class ApGameEngineRuntime implements GameEngineRuntime<ApRulesetRuntime.ApState, ApRulesetRuntime.ApProjection> {
    private static final String NARRATIVE_BATTLE_ACTION = "narrative_battle_action";
    private static final String BATTLE_REST = "battle_rest";
    private static final String INSPECT_ENEMY = "inspect_enemy";
    static final String RETREAT = "retreat";
    private static final Set<String> BATTLE_ACTIONS = Set.of(
            "attack", "defend", "use_skill", "cast_spell", "use_item",
            NARRATIVE_BATTLE_ACTION, BATTLE_REST, INSPECT_ENEMY, RETREAT, "battle_special");
    private static final int MAX_QUEST_OFFERS = 4;
    private static final String OFFER_AND_ACCEPT_QUEST = "offer_and_accept_quest";
    private static final String EXCHANGE = "exchange_with_npc";
    private static final String CONFIRM_EXCHANGE = "confirm_npc_exchange";
    private static final String CANCEL_EXCHANGE = "cancel_npc_exchange";
    private static final String QUEST_SELECTION_GUIDANCE =
            "结合地点、已经发生的剧情和角色等级、装备、已学能力选择合适的任务素材。"
                    + "角色受伤或资源不足且情境允许时，提供补给线索或风险更低的选择。"
                    + "已登记的委托沿用原实例和条件；传闻与尚未开放的委托只作叙事线索。";
    private static final Map<String, String> SILHOUETTES = Map.ofEntries(
            Map.entry("wolf", "灰狼"), Map.entry("boar", "野猪"), Map.entry("spider", "巨蛛"),
            Map.entry("bat", "蝙蝠"), Map.entry("goblin", "哥布林"), Map.entry("skeleton", "骷髅兵"),
            Map.entry("dragon", "龙"), Map.entry("bandit", "盗匪"), Map.entry("knight", "重甲兵"),
            Map.entry("archer", "弓手"), Map.entry("mage", "法师"), Map.entry("bear", "熊"),
            Map.entry("tiger", "猛虎"), Map.entry("rat", "巨鼠"), Map.entry("snake", "蛇"),
            Map.entry("slime", "史莱姆"), Map.entry("ghost", "幽灵"), Map.entry("zombie", "行尸"),
            Map.entry("demon", "恶魔"), Map.entry("golem", "石巨人"), Map.entry("robot", "机器人"),
            Map.entry("eagle", "猛禽"), Map.entry(ApBattle.UNKNOWN_SILHOUETTE, "未知"));
    private static final String SILHOUETTE_GUIDANCE =
            "先按剧情确定敌人，再为首名和 others 中每名敌人分别选剪影。优先匹配外形，体态相近且不违背叙事时可近似匹配。"
                    + "没有合适剪影或外形不明时填 " + ApBattle.UNKNOWN_SILHOUETTE
                    + "。剪影仅供显示，不得为匹配剪影改变叙事、敌人身份、外貌或能力。只填英文 ID，可选："
                    + SILHOUETTES.entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .map(entry -> entry.getKey() + "（" + entry.getValue() + "）").collect(Collectors.joining("、"));
    private static final List<SupportedAction.Parameter> START_BATTLE_PARAMETERS = List.of(
            new SupportedAction.Parameter("monsterId", "text", "本局世界素材 monster_types 中的怪物 ID", true),
            new SupportedAction.Parameter("silhouette", "text", "首名敌人外观。" + SILHOUETTE_GUIDANCE, false),
            new SupportedAction.Parameter("others", "list", "除首名敌人外同场其余敌人，每只一个对象 {monsterId, silhouette}，类型可重复，最多 "
                    + (ApBattle.MAX_ENEMIES - 1) + " 个，字段填普通字符串", false),
            new SupportedAction.Parameter("loot", "list", "开战时固定的额外掉落物品列表，沿用 exchange_with_npc 的 receive 格式，胜利后发放。", false),
            new SupportedAction.Parameter("retreatOpen", "flag", "根据开战场景确认有可用退路时填 true；省略按未确认处理，本场沿用该事实", false));
    private static final Set<String> START_BATTLE_FIELDS = START_BATTLE_PARAMETERS.stream()
            .map(SupportedAction.Parameter::name).collect(Collectors.toUnmodifiableSet());
    private static final List<SupportedAction.Parameter> QUEST_OFFER_PARAMETERS = List.of(
            new SupportedAction.Parameter("questId", "text", "任务实例标识，同一委托沿用原标识", true),
            new SupportedAction.Parameter("questTemplateId", "text", "任务素材标识，有模板时省略则取任务实例标识", false),
            new SupportedAction.Parameter("questTitle", "text", "任务标题，无模板时必填", false),
            new SupportedAction.Parameter("questGiverNpcId", "text", "当前快照中已登记且可互动的委托人 NPC 标识", true),
            new SupportedAction.Parameter("questGoal", "text", "面向玩家的任务目标", true),
            new SupportedAction.Parameter("handInInstructions", "text", "可选的汇报或展示线索要求，不得要求转移玩家资产", false),
            new SupportedAction.Parameter("questRegion", "text", "任务区域", false),
            new SupportedAction.Parameter("deadline", "object", ApQuestTerms.DEADLINE, false));
    private static final List<SupportedAction.Parameter> QUEST_COMPLETION_PARAMETERS = List.of(
            new SupportedAction.Parameter("questId", "text", "进行中委托的实例标识", true),
            new SupportedAction.Parameter("npcId", "text", "本轮实际验收的委托人 NPC 标识，须与委托绑定一致", true));
    private static final Set<String> QUEST_COMPLETION_FIELDS = QUEST_COMPLETION_PARAMETERS.stream()
            .map(SupportedAction.Parameter::name).collect(Collectors.toUnmodifiableSet());
    private static final List<SupportedAction.Parameter> NPC_EXCHANGE_PARAMETERS = List.of(
            new SupportedAction.Parameter("npcId", "text", "已登记且活跃的 NPC ID，不校验 NPC 库存或余额", true),
            new SupportedAction.Parameter("give", "list", "玩家付出列表，元素为 {itemId:当前物品ID,count:正整数}，无付出为[]，不能重复ID", true),
            new SupportedAction.Parameter("receive", "list", "玩家获得列表，无获得为[]。" + ApItemProtocol.instruction(), true));
    private static final Set<String> NPC_EXCHANGE_FIELDS = Set.of("npcId", "give", "receive");

    private final ApContent content;
    private final JsonNode materials;
    private final JsonNode rules;
    private final ApRulesetRuntime runtime;
    private final boolean builtIn;
    private final List<SupportedAction.Parameter> questParameters;
    private final List<SupportedAction.Parameter> batchQuestParameters;
    private final Set<String> questFields;
    private final Set<String> batchQuestFields;

    /** 创建用于加载及校验开局配置的 AP 运行时。 */
    public ApGameEngineRuntime() {
        this(ApContent.empty(), MissingNode.getInstance(), MissingNode.getInstance());
    }

    /** 创建使用世界模板或 AP 内置规则的运行时。
     * @param content 已解码的 AP 专用素材
     * @param materials 已确认的叙事条目
     * @param rules 注册的 AP 计算规则
     */
    ApGameEngineRuntime(ApContent content, JsonNode materials, JsonNode rules) {
        this.materials = materials;
        this.rules = rules;
        this.builtIn = !materials.isObject() && rules.isObject();
        this.runtime = new ApRulesetRuntime(rules, builtIn);
        this.content = content;
        List<SupportedAction.Parameter> parameters = builtIn ? QUEST_OFFER_PARAMETERS.stream().map(parameter -> switch (parameter.name()) {
            case "questTemplateId" -> new SupportedAction.Parameter("rewardType", "text", "奖励类型：grant_experience 或 grant_quest_rewards，默认前者", false);
            case "questTitle" -> new SupportedAction.Parameter("questTitle", "text", "任务标题", true);
            default -> parameter;
        }).toList() : QUEST_OFFER_PARAMETERS;
        if (builtIn) {
            parameters = new ArrayList<>(parameters);
            parameters.add(new SupportedAction.Parameter("terms", "object", ApQuestTerms.INSTRUCTION, false));
        }
        this.questParameters = List.copyOf(parameters);
        this.batchQuestParameters = batchOfferParameters(questParameters);
        this.questFields = questParameters.stream().map(SupportedAction.Parameter::name).collect(Collectors.toUnmodifiableSet());
        this.batchQuestFields = batchQuestParameters.stream().map(SupportedAction.Parameter::name).collect(Collectors.toUnmodifiableSet());
    }

    /** 返回此规则引擎的稳定标识。
     * @return 引擎标识
     */
    @Override public String id() { return runtime.id(); }
    /** 返回此规则引擎的版本。
     * @return 引擎版本
     */
    @Override public String version() { return runtime.version(); }

    /** 返回 AP 引擎可用的默认难度。
     * @return AP 引擎拥有的类型化默认字段值
     */
    @Override
    public Map<String, InitializationValue> defaultInitializationAnswers() {
        InitializationSchema schema = initializationSchema();
        InitializationField difficulty = schema.fields().stream().filter(field -> "difficulty".equals(field.id())).findFirst().orElseThrow();
        String defaultDifficulty = difficulty.options().contains("adventure") ? "adventure" : difficulty.options().getFirst();
        return Map.of("difficulty", new InitializationValue.Text(defaultDifficulty));
    }

    /** 返回 AP 引擎专属初始化字段及其合法选项。
     * @return AP 初始化 schema
     */
    @Override
    public InitializationSchema initializationSchema() {
        Map<String, String> difficultyLabels = ApRulesetRuntime.difficultyPresets().entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().label()));
        return new InitializationSchema(List.of(
                new InitializationField("difficulty", "难度", InitializationField.ValueType.TEXT, true,
                        difficultyLabels.keySet().stream().sorted().toList(), null, null, "", difficultyLabels)));
    }

    /** 根据当前生效的规则生成建角协议。 */
    @Override public String initializationInstruction() { return ApStartingKit.instruction(rules); }

    /** 校验并创建 AP 初始状态。
     * @param proposal GM 提议的初始属性、装备和能力
     * @param character 玩家确认的通用角色资料
     * @param config 已确认的 AP 配置
     * @return AP 初始规则状态
     */
    @Override
    public ApRulesetRuntime.ApState initialize(CharacterProfile character, Map<String, InitializationValue> config, JsonNode proposal) {
        InitializationSchema.ValidationResult validation = initializationSchema().validate(config);
        if (!validation.accepted()) throw new IllegalArgumentException("Invalid AP initialization fields: " + validation.errors());
        String difficulty = ((InitializationValue.Text) config.get("difficulty")).value();
        ApRulesetRuntime.ApState state = runtime.initialize(new ApRulesetRuntime.ApInitializationRequest(
                character.name(), character.age(), character.gender(), proposal, difficulty), content);
        if (state.uniqueTalent() != null) {
            String type = state.uniqueTalent().type();
            JsonNode rule = builtIn ? builtInRule(type, "talent") : ApTemplateContent.ruleFor(material("talent_types", type), rules);
            int bonus = rule.path("parameters").path("max_hp_bonus").intValue();
            return state.withStartingHealthBonus(bonus);
        }
        return state;
    }

    /** 返回 AP 可执行动作和模型创作能力时可引用的模板。 */
    @Override
    public List<SupportedAction> supportedActions() {
        List<String> skillRules = new ArrayList<>();
        for (JsonNode rule : rules) {
            if (List.of("skill", "spell").contains(rule.path("entity_type").asText())) {
                String effect = rule.path("rule_type").asText();
                skillRules.add(builtIn ? effect : rule.path("template_id").asText() + "（" + effect + "）");
            }
        }
        return List.of(
                new SupportedAction("rest", "战斗外就地休息，恢复少量生命和法力。", List.of()),
                new SupportedAction("advance_time", "剧情进入下一时段时提交。战斗中不可推进。餐段规则见 engineProjection.mealRules。", List.of()),
                new SupportedAction("advance_day", "推进到次日上午，逐餐检查漏餐并触发一次日结，不自动扣食品。战斗中不可推进。", List.of()),
                new SupportedAction("grant_experience", "获得经验值。", List.of(
                        new SupportedAction.Parameter("amount", "integer", "经验值数量", true))),
                new SupportedAction("start_battle", "由玩家行动和场景决定是否发生遭遇。玩家亲自迎战、双方已就位就用本动作，包含不致死的正式比试，每场单独开战。不要先用纯叙事让玩家选招。旁观或练习无需开战。结合角色等级、能力和当前生命、法力、口粮、状态，选择符合已知环境的敌人，首名用 monsterId，多名务必在 others 中列出其余敌人。"
                        + "危险可提前发现时，给出足迹、地形等具体线索；情境允许时可给受伤角色绕路或暂缓的机会。"
                        + "有明确畅通退路时务必提交 retreatOpen=true，否则为 false。保留已确认的敌人和危险；玩家主动挑战时按已确认事实选择素材。"
                        + (builtIn ? "AP 按内置怪物规则和本局开局难度生成敌人。" : "AP 按素材模板和本局开局难度生成敌人。")
                        + "本场总数上限 " + ApBattle.MAX_ENEMIES + " 名，开战前尽量让玩家看清数量和退路。",
                        builtIn ? START_BATTLE_PARAMETERS.stream().map(field -> "monsterId".equals(field.name())
                                ? new SupportedAction.Parameter(field.name(), "text", "AP 敌人类型："
                                + String.join("、", content.monsters().keySet().stream().sorted().toList()), true)
                                : field).toList() : START_BATTLE_PARAMETERS),
                new SupportedAction("attack", "普通攻击。", List.of(new SupportedAction.Parameter("targetId", "text", "战斗目标标识", true))),
                new SupportedAction("use_skill", "使用已学技能，包括防御技。", List.of(new SupportedAction.Parameter("abilityId", "text", "技能实例标识", true), new SupportedAction.Parameter("targetId", "text", "战斗目标标识", false))),
                new SupportedAction("cast_spell", "施放已学法术。", List.of(new SupportedAction.Parameter("abilityId", "text", "技能实例标识", true), new SupportedAction.Parameter("targetId", "text", "战斗目标标识", false))),
                new SupportedAction(BATTLE_REST, "仅玩家明确选择休息或让过时使用，禁止代替咨询或撤退。战斗中用整回合喘息，恢复最多 3 点行动点，敌方照常行动。lv2饥饿仍可恢复，但不超过有效上限。lv3仅让过回合，不恢复AP。", List.of()),
                new SupportedAction(RETREAT, "玩家明确立即撤退（含同时询问能否走）且退路已确认、当前至少 " + ApBattleRules.RETREAT_COST + " AP 时使用。仅咨询、行动点不足或退路未确认时用 disposition=needs_input，action=null、updates={}，无scene，回答限制并询问下一步，不占回合。禁止替玩家休息、进食、观望或推进回合。战斗行动含撤退不更新地点、区域、到访记录，成功撤出不代表抵达目的地。", List.of()),
                new SupportedAction(INSPECT_ENEMY, "玩家明确观察弱点、战斗习惯或预判敌方动作时使用。观察消耗 " + ApBattleRules.BASIC_ATTACK_COST + " AP，首次观察解锁本场战术机会。按确认事件描写发现。",
                        List.of(new SupportedAction.Parameter("targetId", "text", "本场存活敌方单位的标识", true))),
                new SupportedAction(NARRATIVE_BATTLE_ACTION, "玩家在战斗中选择喊话、虚张声势或随口观望等通用叙事行动时使用本动作。"
                        + "实际行动须提交一次合法战斗动作。仅咨询或无法执行时先用 needs_input，不占回合。"
                        + "本动作消耗 1 AP 和本回合的行动机会，不施加伤害或状态。引擎自动轮转，确认后结合玩家原文描写行动与回应。"
                        + "涉及战术观察、攻击、技能、道具等规则效果时，使用相应的结构化动作。", List.of()),
                new SupportedAction("register_npc", "仅登记尚未登记且需要持续互动的 NPC。临时带路、同行或提供线索本身不要求登记，"
                        + "不要用登记人物代替玩家要求的出发或探索。涉及正式委托、交易时仍遵循对应动作的登记前提。"
                        + "不提供库存或初始金额。已有商人沿用原 npcId，到货或新增商品不重复登记。", List.of(
                        new SupportedAction.Parameter("npcId", "text", "人物 ID", true),
                        new SupportedAction.Parameter("npcType", "text", builtIn ? "叙事人物类别，默认 other" : "世界人物素材类别", !builtIn),
                        new SupportedAction.Parameter("name", "text", "人物名称", true))),
                new SupportedAction("talk_npc", "与已登记角色交谈。", List.of(new SupportedAction.Parameter("npcId", "text", "角色标识", true))),
                new SupportedAction(EXCHANGE, "玩家明确交易意愿且 NPC 同意具体条件时，直接提出待玩家确认的交易或赠礼方案。"
                        + "到货、报价和是否出售由剧情决定。单纯到货、询价或协商只叙述，不交付。NPC没有库存前置，新商品可直接写入 receive，无需补货、拾取或预先登记。"
                        + "give 按 use_item 的指代规则选取背包物品，receive 无需已持有。商品、数量或价格不清先询问。功效和限制只按已知事实，不能兑现约定效果时先说明差异并重新协商，不擅自替换或省略。"
                        + "赠送只有 give，收礼只有 receive，易物两侧都填；交付不是玩家使用物品，不能用 use_item 代替赠送。实际收礼人未登记时先 register_npc，本轮只准备，下一轮正常对话承接原意图；协助者不替代实际收礼人。只付出玩家授权的资产。", NPC_EXCHANGE_PARAMETERS),
                new SupportedAction("supply_event", "处理已发生的补给事件。", List.of(new SupportedAction.Parameter("eventId", "text",
                        builtIn ? "AP 事件类型：grant_rations" : "世界事件素材标识", true))),
                new SupportedAction("create_skill", "创作并学习技能或法术。" + (builtIn ? "可用效果：" : "可用模板：") + String.join("、", skillRules), List.of(
                        new SupportedAction.Parameter("abilityId", "text", "新能力的实例标识，施放时使用此标识", true),
                        new SupportedAction.Parameter("name", "text", "展示名称", true),
                        new SupportedAction.Parameter("description", "text", "能力的叙事描述", false),
                        new SupportedAction.Parameter(builtIn ? "abilityEffect" : "template_id", "text",
                                builtIn ? "AP 内置技能或法术的效果类型" : "已注册的 AP 计算模板标识", true))),
                new SupportedAction("defend", "消耗 2 AP，至下次自身行动前，直接受击基础减免翻倍。", List.of()),
                new SupportedAction("learn_ability", "学习一个能力。" + (builtIn ? "可学效果：" + String.join("、", skillRules) : ""), List.of(
                        new SupportedAction.Parameter("abilityId", "text", "能力标识", true))),
                new SupportedAction("equip_item", "装备当前背包的武器或护甲。按属性区分同名条目，不能唯一确定时用 needs_input 询问。", List.of(
                        new SupportedAction.Parameter("itemId", "text", "背包条目 ID，自动确定槽位", true))),
                new SupportedAction("use_item", "使用当前玩家背包中指定ID的一份物品。按明确名称或属性唯一定位。模糊指代即使仅有一个候选也用 needs_input 列出名称与差异，禁止按来源或旧正文猜测、替换。", List.of(
                        new SupportedAction.Parameter("itemId", "text", "engineProjection.state.player.inventory 中物品的稳定id，禁止使用名称或旧资源引用", true))),
                new SupportedAction("accept_quest", "仅接取当前快照 engineProjection.state.systems.questLog 中状态为 AVAILABLE 的任务。"
                        + "复用条目中的 questId，禁止猜测。剧情中已提出且唯一匹配的委托尚未登记时，见 offer_and_accept_quest。"
                        + "有多个匹配时请玩家选定；没有明确的委托时先询问。", List.of(
                        new SupportedAction.Parameter("questId", "text", "当前可接任务的实例标识", true))),
                new SupportedAction("complete_quest", "仅当玩家在当前对话中向绑定的委托人汇报，且委托人根据已确认的经历和证据接受时提交。"
                        + "普通交谈、依据不足或玩家单方面宣称完成时，只描写对话。结算确认前勿宣布完成或发奖。",
                        QUEST_COMPLETION_PARAMETERS),
                new SupportedAction("fail_quest", "任务已明确失败时提交，主动放弃用reason=abandoned，保留预付。委托人暂不接受汇报时保持任务进行中。", List.of(
                        new SupportedAction.Parameter("questId", "text", "任务标识", true),
                        new SupportedAction.Parameter("reason", "text", "失败原因", false))),
                new SupportedAction("acquire_item", "野外找到并实际拾取物品时使用。仅查看不入包。NPC 交付的物品使用 exchange_with_npc。不得用拾取补发任务或战利品。", builtIn ? List.of(
                        new SupportedAction.Parameter("items", "list", "一次可拾取多种、多份，提交非空物品列表，格式同 exchange_with_npc 的 receive。", true)) : List.of(
                        new SupportedAction.Parameter("itemName", "text", "物品名称", true),
                        new SupportedAction.Parameter("itemCategory", "text", "世界道具素材标识", true),
                        new SupportedAction.Parameter("itemTier", "text", "物品品质", true))),
                new SupportedAction("offer_quest", "承担职责换取日后交付的钱物或凭证属于委托。展示可接委托前先登记。"
                        + QUEST_SELECTION_GUIDANCE
                        + "委托人未登记时先登记 NPC，后续回合再发布。仅支持汇报或展示凭据，不得要求交出玩家资产。"
                        + (builtIn ? "约定具体物品或币种时必须用terms固定两阶段清单。约定时限另传deadline，未约定时限只省略deadline。只按确认条款发奖，不用交易补付。无具体物品可选奖励类型。" : "templateMaterials 为 null 时省略 questTemplateId，提供标题和目标。")
                        + "玩家本轮已明确接取唯一的未登记委托时，改用 offer_and_accept_quest。接取按钮由引擎生成。", questParameters),
                new SupportedAction(OFFER_AND_ACCEPT_QUEST, "本轮玩家明确同意接取，且能从当前场景和历史中唯一确定一项已由委托人提出、"
                        + "当前快照尚未登记的委托时，使用此动作一次完成发布和接取。委托人须已登记且可互动。"
                        + "沿用剧情中已给出的条件。已登记的可接委托使用 accept_quest。"
                        + "开场、打听详情、意图不明或存在多个匹配时，不得代玩家接取。", questParameters, "offer_quest"),
                new SupportedAction("offer_quests", "一次发布 2 至 " + MAX_QUEST_OFFERS + " 项新委托，沿用 offer_quest 的发布条件。"
                        + "每组均须满足单项必填规则，仅外层字段名加从 1 开始的连续序号，如 questId1、questTitle1、questId2、questTitle2。",
                        batchQuestParameters, "offer_quest"));
    }

    /** 校验委托、交换确认和开战退路条件的动作来源。
     * @param intent 待校验的动作意图
     * @param source 由服务端确定的提交来源
     */
    @Override
    public void validateActionSource(ActionIntent intent, ActionSource source) {
        String type = intent.type().toLowerCase(Locale.ROOT);
        if ("battle_special".equals(type) && source != ActionSource.PLAYER_CHOICE) throw new IllegalArgumentException("特殊行动须选择本轮选项");
        if (builtIn && Set.of("offer_quest", "offer_quests", "acquire_item").contains(type) && source != ActionSource.NARRATIVE_PROPOSAL) {
            throw new IllegalArgumentException("委托发布和自由拾取须由 GM 的叙事提案发起");
        }
        if ((EXCHANGE.equals(type) || "complete_quest".equals(type) || OFFER_AND_ACCEPT_QUEST.equals(type))
                && source != ActionSource.NARRATIVE_PROPOSAL) {
            throw new IllegalArgumentException("此动作须由 GM 的叙事提案发起");
        }
        if ((CONFIRM_EXCHANGE.equals(type) || CANCEL_EXCHANGE.equals(type)) && source != ActionSource.PLAYER_CHOICE) {
            throw new IllegalArgumentException("须由玩家通过当前确认卡处理交易");
        }
        if ("start_battle".equals(type) && source != ActionSource.NARRATIVE_PROPOSAL
                && intent.arguments().stream().anyMatch(argument -> "retreatOpen".equals(argument.name()))) {
            throw new IllegalArgumentException("退路须由 GM 在开战时确认");
        }
    }

    /** 阻止已开战的行动同时改变旅行地点，撤退只结束战斗。
     * @param state 行动前的 AP 状态
     * @param world 原世界快照
     * @param updates 本轮候选世界字段
     */
    @Override
    public void validateWorldUpdates(ApRulesetRuntime.ApState state, WorldState world, Map<String, InitializationValue> updates) {
        if (state.battle() == null || !state.battle().active()) return;
        WorldState candidate = world.applyWorldUpdates(updates);
        if (!Objects.equals(world.location(), candidate.location()) || !Objects.equals(world.currentRegion(), candidate.currentRegion())
                || !world.visitedLocations().equals(candidate.visitedLocations())) {
            throw new IllegalArgumentException("本次只提交战斗行动，不能修改地点、区域或到访记录，移动留到脱战后");
        }
    }

    /** 为每一项批量发布的委托生成带序号的结构化参数。
     * @param questParameters 当前规则来源允许的单项委托参数
     */
    private static List<SupportedAction.Parameter> batchOfferParameters(List<SupportedAction.Parameter> questParameters) {
        List<SupportedAction.Parameter> parameters = new ArrayList<>();
        for (int number = 1; number <= MAX_QUEST_OFFERS; number++) {
            for (SupportedAction.Parameter field : questParameters) {
                parameters.add(new SupportedAction.Parameter(field.name() + number, field.valueType(),
                        field.description(), number <= 2 && field.required()));
            }
        }
        return List.copyOf(parameters);
    }

    /** 优先处理待确认交易，战斗中提供合法战斗动作，平时提供可接委托。
     * @param state 当前权威 AP 状态
     */
    @Override
    public List<EngineActionChoice> actionChoices(ApRulesetRuntime.ApState state) {
        if (state.hpCurrent() <= 0) return List.of();
        ApPendingExchange pending = state.systems().pendingExchange();
        if (pending != null) {
            String cancelId = CANCEL_EXCHANGE + ":" + pending.id();
            EngineActionChoice.Confirmation confirmation = new EngineActionChoice.Confirmation(
                    "与" + pending.npcName() + "交易", List.of(
                    new EngineActionChoice.Detail("你付出", ApExchangePresentation.describe(pending.assets().give())),
                    new EngineActionChoice.Detail("你获得", ApExchangePresentation.describe(pending.assets().receive()))), cancelId, pending.assets());
            return List.of(new EngineActionChoice(CONFIRM_EXCHANGE + ":" + pending.id(), "确认交易",
                            new ActionIntent(CONFIRM_EXCHANGE, pending.id(), List.of()), confirmation),
                    new EngineActionChoice(cancelId, "取消交易", new ActionIntent(CANCEL_EXCHANGE, pending.id(), List.of())));
        }
        if (state.battle() != null && state.battle().active()) return battleChoices(state);
        List<EngineActionChoice> choices = new ArrayList<>(state.systems().questLog().stream()
                .filter(quest -> quest.status() == ApQuest.Status.AVAILABLE)
                .map(quest -> {
                    ActionValidation validation = runtime.validate(state, new ApRulesetRuntime.AcceptQuest(quest.questId()), content);
                    return new EngineActionChoice("accept_quest:" + quest.questId(), "接取「" + quest.title() + "」",
                            new ActionIntent("accept_quest", quest.questId(), List.of()), null,
                            new EngineActionChoice.Presentation(false, validation.accepted() ? null : validation.reason()));
                })
                .toList());
        for (ApItem item : state.inventory()) {
            if (state.equipment().contains(item.id())
                    || !("weapon".equals(item.type()) || "armor".equals(item.type()))) continue;
            ActionIntent equip = new ActionIntent("equip_item", "", List.of(new ActionIntent.Argument("itemId", new InitializationValue.Text(item.id()))));
            choices.add(new EngineActionChoice("equip_item:" + item.id(), "装备「" + item.name() + "」", equip));
        }
        addItemChoices(state, choices);
        return List.copyOf(choices);
    }

    /** 从权威战斗状态生成常用、可展开及暂不可用的撤退选项。
     * @param state 当前正在战斗的权威 AP 状态
     */
    private List<EngineActionChoice> battleChoices(ApRulesetRuntime.ApState state) {
        List<EngineActionChoice> choices = new ArrayList<>();
        for (ApBattle.Combatant enemy : state.battle().combatants()) {
            if (enemy.player() || !enemy.alive()) continue;
            String discovery = !state.battle().surveyed() ? "观察战场并解锁特殊行动"
                    : state.battle().inspected(enemy.id()) ? "复查敌情，不重复获得弱点暴击" : "寻找目标弱点";
            ActionIntent inspect = new ActionIntent(INSPECT_ENEMY, enemy.id(), List.of());
            String label = discovery + " → " + enemy.name() + " · " + ApBattleRules.BASIC_ATTACK_COST + " AP";
            if (state.battle().canInspect(enemy.id())) {
                addMoreChoice(state, choices, "inspect:" + enemy.id(), label, inspect);
            } else {
                choices.add(new EngineActionChoice("inspect:" + enemy.id(), label, inspect, null,
                        new EngineActionChoice.Presentation(true, "已观察，目标受伤或改变姿态后可复查")));
            }
            ActionIntent attack = new ActionIntent("attack", enemy.id(), List.of());
            if (runtime.validate(state, toAction(attack, state, null), content).accepted()) {
                choices.add(new EngineActionChoice("attack:" + enemy.id(), "攻击" + enemy.name(), attack));
            }
        }
        ActionIntent defend = new ActionIntent("defend", "", List.of());
        if (runtime.validate(state, toAction(defend, state, null), content).accepted()) {
            choices.add(new EngineActionChoice("defend", "防御", defend));
        }
        ActionIntent rest = new ActionIntent(BATTLE_REST, "", List.of());
        if (runtime.validate(state, toAction(rest, state, null), content).accepted()) {
            choices.add(new EngineActionChoice(BATTLE_REST, state.battle().currentActor().maxAp() == 0 ? "休息让过回合（不恢复AP）" : "战斗休息", rest));
        }
        ApBattle.Combatant player = state.battle().currentActor();
        if (player.player() && player.alive()) {
            addMoreBattleChoices(state, choices);
            ActionIntent retreat = new ActionIntent(RETREAT, "", List.of());
            ActionValidation valid = runtime.validate(state, toAction(retreat, state, null), content);
            choices.add(new EngineActionChoice(RETREAT, "撤退", retreat, null,
                    new EngineActionChoice.Presentation(true, valid.accepted() ? null : valid.reason())));
        }
        return List.copyOf(choices);
    }

    /** 追加已学技能、背包道具和撤退，按钮与回合均绑定权威标识。
     * @param state 当前玩家可行动的 AP 状态
     * @param choices 累加展示所用的列表
     */
    private void addMoreBattleChoices(ApRulesetRuntime.ApState state, List<EngineActionChoice> choices) {
        List<Ability> abilities = new ArrayList<>(state.skills());
        abilities.addAll(state.spells());
        for (Ability ability : abilities) {
            boolean spell = "spell".equals(ability.kind());
            String type = spell ? "cast_spell" : "use_skill";
            for (ApBattle.Combatant unit : state.battle().combatants()) {
                if (!unit.alive() || unit.player() == ApBattleRules.targetsOpponent(ability)) continue;
                ActionIntent intent = new ActionIntent(type, ability.id(),
                        List.of(new ActionIntent.Argument("targetId", new InitializationValue.Text(unit.id()))));
                addMoreChoice(state, choices, type + ":" + unit.id() + ":" + ability.id(),
                        (spell ? "施放" : "使用") + ability.name() + " → " + unit.name(), intent);
            }
        }
        addItemChoices(state, choices);
    }

    /** 按具体背包条目提供战斗内外共用的使用入口。
     * @param state 当前权威状态
     * @param choices 累加选项
     */
    private void addItemChoices(ApRulesetRuntime.ApState state, List<EngineActionChoice> choices) {
        for (ApItem item : state.inventory()) {
            boolean food = item.effects().supplyUnits() > 0;
            if (food ? !state.choicesOnly() : !item.effects().usable()) continue;
            ActionIntent intent = new ActionIntent("use_item", "", List.of(new ActionIntent.Argument("itemId", new InitializationValue.Text(item.id()))));
            ActionValidation valid = runtime.validate(state, itemAction(state, item.id()), content);
            String label = food ? "进食「" + item.name() + "」" : "使用「" + item.name() + "」（恢复HP " + item.effects().hpRecovery() + "，SP " + item.effects().spRecovery() + "）";
            choices.add(new EngineActionChoice("use_item:" + item.id(), label, intent, null,
                    new EngineActionChoice.Presentation(true, valid.accepted() ? null : valid.reason())));
        }
    }

    /** 仅将通过当前 AP 规则校验的动作放到更多行动中。
     * @param state 当前玩家可行动的 AP 状态
     * @param choices 累加合法选项的列表
     * @param id 选项标识
     * @param label 玩家看到的行动文字
     * @param intent 当前选项绑定的动作
     */
    private void addMoreChoice(ApRulesetRuntime.ApState state, List<EngineActionChoice> choices,
                               String id, String label, ActionIntent intent) {
        if (runtime.validate(state, toAction(intent, state, null), content).accepted()) {
            choices.add(new EngineActionChoice(id, label, intent, null, new EngineActionChoice.Presentation(true, null)));
        }
    }

    /** 拒绝战斗中省略结构化行动的模型提案。
     * @param state 当前权威 AP 状态
     */
    @Override
    public void validateActionlessNarration(ApRulesetRuntime.ApState state) {
        if (state.battle() != null && state.battle().active()) {
            throw new IllegalArgumentException("只有明确行动才提交战斗动作。咨询或不能执行时必须用 disposition=needs_input 澄清，不占回合。");
        }
    }

    /** 校验并结算 AP 动作，推进天数时应用有效难度的生命恢复加成。
     * @param state 执行动作前的 AP 状态，包含所选难度标识
     * @param intent 待结算的引擎中立动作意图
     * @return AP 新状态及已确认的动作事件
     */
    @Override
    public EngineResolution<ApRulesetRuntime.ApState> resolve(ApRulesetRuntime.ApState state, ActionIntent intent) {
        return resolve(state, intent, null);
    }

    /** 在 AP 入口解释结构化意图并执行一次校验和结算。
     * @param state 当前 AP 角色状态
     * @param intent 待结算的结构化动作
     * @param worldState 当前世界事实，直接使用引擎时可为空
     */
    @Override
    public EngineResolution<ApRulesetRuntime.ApState> resolve(ApRulesetRuntime.ApState state, ActionIntent intent,
                                                            WorldState worldState) {
        if (state == null) throw new IllegalArgumentException("AP 角色状态缺失");
        if (intent == null) throw new IllegalArgumentException("Action intent is required");
        String type = intent.type().toLowerCase(Locale.ROOT);
        if (CONFIRM_EXCHANGE.equals(type) || CANCEL_EXCHANGE.equals(type)) {
            return resolveExchangeChoice(state, intent, CONFIRM_EXCHANGE.equals(type));
        }
        if (state.systems().pendingExchange() != null) throw new IllegalArgumentException("请先确认或取消当前交易。");
        if (state.battle() != null && state.battle().active() && !BATTLE_ACTIONS.contains(type)) {
            throw new IllegalArgumentException("战斗中只能提交战斗动作。");
        }
        if ("offer_quests".equals(type)) {
            return offerQuests(state, intent, worldState);
        }
        if (OFFER_AND_ACCEPT_QUEST.equals(type)) {
            return offerAndAcceptQuest(state, intent, worldState);
        }
        if ("advance_time".equals(type) || "advance_day".equals(type)) {
            if (!intent.arguments().isEmpty() || !intent.target().isBlank()) {
                throw new IllegalArgumentException("推进时间无需参数或目标");
            }
            ActionValidation validation = runtime.validate(state, new ApRulesetRuntime.AdvanceDay(), content);
            if (!validation.accepted()) throw new IllegalArgumentException(validation.reason());
            return new EngineResolution<>(state, List.of(),
                    "advance_time".equals(type) ? TimeAdvance.NEXT_PERIOD : TimeAdvance.NEXT_DAY);
        }
        ApRulesetRuntime.ApAction action = toAction(intent, state, worldState);
        if (action instanceof ApRulesetRuntime.CompleteQuest complete && worldState != null
                && state.questLog().stream().anyMatch(q -> q.questId().equals(complete.questId()) && q.expired(moment(worldState)))) {
            throw new IllegalArgumentException("委托已逾期");
        }
        if (action instanceof ExchangeWithNpc exchange) return proposeExchange(state, exchange);
        RulesetResolution<ApRulesetRuntime.ApState, ApRulesetRuntime.ApEvent> result =
                runtime.resolve(state, action, 0, content);
        List<ConfirmedEvent> events = result.events().stream().map(this::confirmed).toList();
        return new EngineResolution<>(result.nextState(), events);
    }

    /** 检查提案双方的资产并登记确认卡。
     * @param state 登记前的权威 AP 状态
     * @param exchange NPC 已同意、等待玩家确认的双方交付内容
     */
    private EngineResolution<ApRulesetRuntime.ApState> proposeExchange(ApRulesetRuntime.ApState state, ExchangeWithNpc exchange) {
        RulesetResolution<ApRulesetRuntime.ApState, ApRulesetRuntime.ApEvent> checked = runtime.resolve(state, exchange, 0, content);
        String npcName = state.npcs().stream().filter(npc -> npc.npcId().equals(exchange.npcId()))
                .findFirst().orElseThrow().name();
        ApPendingExchange pending = new ApPendingExchange(UUID.randomUUID().toString(), npcName, exchange,
                ApExchangePresentation.assets(state, checked.nextState(), exchange, npcName));
        return exchangeStatus(state.withSystems(state.systems().withPendingExchange(pending)), pending,
                "npc_exchange_proposed", "「" + npcName + "」的交换方案已登记，等待玩家确认，双方资产尚未变化。"
                        + "玩家付出" + ApExchangePresentation.describe(pending.assets().give()) + "，获得" + ApExchangePresentation.describe(pending.assets().receive()) + "。");
    }

    /** 使用确认卡上绑定的原始条件结算，或清除取消及失效的方案。
     * @param state 玩家处理方案时的权威 AP 状态
     * @param intent 服务端选项绑定的方案标识
     * @param confirm 玩家是否选择确认，取消时为 false
     */
    private EngineResolution<ApRulesetRuntime.ApState> resolveExchangeChoice(ApRulesetRuntime.ApState state,
                                                                              ActionIntent intent, boolean confirm) {
        ApPendingExchange pending = state.systems().pendingExchange();
        if (pending == null || !pending.id().equals(intent.target()) || !intent.arguments().isEmpty()) {
            throw new IllegalArgumentException("此交易方案已不可用。");
        }
        ApRulesetRuntime.ApState cleared = state.withSystems(state.systems().withPendingExchange(null));
        if (!confirm) return exchangeStatus(cleared, pending, "npc_exchange_cancelled", "玩家已取消交易，双方资产未变化。");
        try {
            RulesetResolution<ApRulesetRuntime.ApState, ApRulesetRuntime.ApEvent> result =
                    runtime.resolve(cleared, pending.exchange(), 0, content);
            List<ConfirmedEvent> events = result.events().stream().map(event -> {
                ConfirmedEvent value = confirmed(event);
                Map<String, InitializationValue> details = new HashMap<>(value.details());
                details.put("exchangeId", new InitializationValue.Text(pending.id()));
                return new ConfirmedEvent(value.source(), value.type(), value.description(), value.amount(), value.subject(), value.target(), details);
            }).toList();
            return new EngineResolution<>(result.nextState(), events);
        } catch (IllegalArgumentException exception) {
            return exchangeStatus(cleared, pending, "npc_exchange_expired", "交易方案失效：" + exception.getMessage());
        }
    }

    /** 返回未发生产权变更的交换状态和确认事件。
     * @param state 已更新方案状态的 AP 状态
     * @param pending 当前事件关联的方案
     * @param type 引擎记录的事件类型
     * @param description 供回执和 GM 描写使用的事实
     */
    private EngineResolution<ApRulesetRuntime.ApState> exchangeStatus(ApRulesetRuntime.ApState state,
            ApPendingExchange pending, String type, String description) {
        String stage = switch (type) { case "npc_exchange_proposed" -> "proposed"; case "npc_exchange_cancelled" -> "cancelled"; default -> "expired"; };
        AssetExchange assets = stage.equals("proposed") ? pending.assets() : ApExchangePresentation.unchanged(pending.assets(), state);
        return new EngineResolution<>(state, List.of(new ConfirmedEvent(id(), type, description, 0, "player", pending.exchange().npcId(),
                ApExchangePresentation.details(assets, pending.exchange().npcId(), stage, pending.id()))));
    }

    /** 复用发布和接取的校验与结算，只返回两步都成功后的状态和事件。
     * @param state 发布前的权威 AP 状态
     * @param intent 包含委托实例标识和发布参数的叙事提案
     * @param worldState 当前世界状态，可为空
     */
    private EngineResolution<ApRulesetRuntime.ApState> offerAndAcceptQuest(ApRulesetRuntime.ApState state,
                                                                         ActionIntent intent, WorldState worldState) {
        EngineResolution<ApRulesetRuntime.ApState> offered = resolve(state,
                new ActionIntent("offer_quest", intent.target(), intent.arguments()), worldState);
        String questId = textArg(intent, "questId", intent.target());
        EngineResolution<ApRulesetRuntime.ApState> accepted = resolve(offered.nextState(),
                new ActionIntent("accept_quest", questId, List.of()), worldState);
        List<ConfirmedEvent> events = new ArrayList<>(offered.events());
        events.addAll(accepted.events());
        return new EngineResolution<>(accepted.nextState(), events);
    }

    /** 在同一次结算中发布多张委托，任意一张失败时不返回部分结果。
     * @param state 发布前的权威 AP 状态
     * @param intent 包含带序号任务参数的批量发布意图
     * @param worldState 当前世界状态，可为空
     */
    private EngineResolution<ApRulesetRuntime.ApState> offerQuests(ApRulesetRuntime.ApState state,
                                                                 ActionIntent intent, WorldState worldState) {
        Set<String> fields = new HashSet<>();
        List<List<ActionIntent.Argument>> groups = new ArrayList<>();
        for (int index = 0; index < MAX_QUEST_OFFERS; index++) groups.add(new ArrayList<>());
        for (ActionIntent.Argument argument : intent.arguments()) {
            String name = argument.name();
            if (!batchQuestFields.contains(name) || !fields.add(name)) {
                throw new IllegalArgumentException("批量委托参数无效或重复：" + name + "。仅外层参数名加序号。" + ApQuestTerms.DEADLINE);
            }
            int last = name.length() - 1;
            groups.get(name.charAt(last) - '1').add(new ActionIntent.Argument(name.substring(0, last), argument.value()));
        }
        ApRulesetRuntime.ApState next = state;
        List<ConfirmedEvent> events = new ArrayList<>();
        for (int index = 0; index < MAX_QUEST_OFFERS; index++) {
            List<ActionIntent.Argument> group = groups.get(index);
            if (group.isEmpty() && index >= 2
                    && groups.subList(index + 1, MAX_QUEST_OFFERS).stream().allMatch(List::isEmpty)) break;
            EngineResolution<ApRulesetRuntime.ApState> offered;
            try {
                offered = resolve(next, new ActionIntent("offer_quest", "", group), worldState);
            } catch (IllegalArgumentException failure) {
                throw new IllegalArgumentException("第" + (index + 1) + "项委托：" + failure.getMessage(), failure);
            }
            next = offered.nextState();
            events.addAll(offered.events());
        }
        return new EngineResolution<>(next, events);
    }

    /** 启用结构化世界时段。 */
    @Override
    public boolean usesTimePeriods() { return true; }

    /** 按世界时段检查漏餐及委托过期，保留各自的确认事件。
     * @param state 时段开始前的AP状态
     * @param world 已开始的新权威时段
     */
    @Override
    public EngineResolution<ApRulesetRuntime.ApState> onPeriodStarted(ApRulesetRuntime.ApState state, WorldState world) {
        EngineResolution<ApRulesetRuntime.ApState> meals = ApMealRules.onPeriodStarted(state, world);
        ApRulesetRuntime.ApState next = meals.nextState();
        List<ConfirmedEvent> events = new ArrayList<>(meals.events());
        ApQuest.Moment now = moment(world);
        for (ApQuest quest : next.questLog()) {
            if (!quest.expired(now)) continue;
            ApQuest failed = quest.fail("deadline_expired");
            next = next.withSystems(next.systems().replaceQuest(failed));
            events.add(confirmed(ApQuestTerms.event(failed, next, next)));
        }
        return new EngineResolution<>(next, events);
    }

    /** 执行 AP 日结、更新 NPC，并按模板解释的新世界事件事实。
     * @param state 已检查跨餐漏餐的 AP 状态
     * @param worldDay 推进后的游戏天数
     * @param seed NPC 日结使用的确定性种子
     * @param events 本日新增的确认事件
     */
    @Override
    public EngineResolution<ApRulesetRuntime.ApState> afterWorldAdvance(ApRulesetRuntime.ApState state, long worldDay,
                                                                       long seed, List<WorldEvent> events) {
        int recovery = ApRulesetRuntime.difficultyPresets().get(state.difficulty()).hpRecoveryBonus();
        RulesetResolution<ApRulesetRuntime.ApState, ApRulesetRuntime.ApEvent> daily =
                runtime.resolve(state, new ApRulesetRuntime.AdvanceDay(), recovery, content);
        ApRulesetRuntime.ApState next = runtime.resolve(daily.nextState(), new ApRulesetRuntime.TickNpcs(seed, worldDay), 0, content).nextState();
        List<ConfirmedEvent> confirmed = new ArrayList<>();
        daily.events().stream().map(this::confirmed).forEach(confirmed::add);
        for (WorldEvent event : events) {
            ApRulesetRuntime.SupplyEvent supply = deadlineSupply(event);
            if (supply == null) continue;
            RulesetResolution<ApRulesetRuntime.ApState, ApRulesetRuntime.ApEvent> settled = runtime.resolve(next, supply);
            next = settled.nextState();
            settled.events().stream().map(this::confirmed).forEach(confirmed::add);
        }
        return new EngineResolution<>(next, confirmed);
    }

    /** 将到期世界事件中实际配置了发粮规则的条目转换为 AP 效果。
     * @param event 当前日结新产生的世界事件
     */
    private ApRulesetRuntime.SupplyEvent deadlineSupply(WorldEvent event) {
        if (builtIn && "grant_rations".equals(event.materialId())) return builtInSupply(event.id(), event.materialId());
        JsonNode material = findMaterial("event_templates", event.materialId());
        if (material.isMissingNode()) return null;
        JsonNode rule = ApTemplateContent.ruleFor(material, rules);
        if (!"grant_rations".equals(rule.path("rule_type").asText())) return null;
        return new ApRulesetRuntime.SupplyEvent(event.id(), material.path("name").asText(), rule.path("parameters").path("rations").intValue());
    }

    /** 把 AP 结算结果转换为引擎中立的确认事件。
     * @param event AP 确认的结算事实
     */
    private ConfirmedEvent confirmed(ApRulesetRuntime.ApEvent event) {
        Map<String, InitializationValue> details = event.itemUse() == null ? event.details() : useDetails(event.itemUse());
        return new ConfirmedEvent(id(), event.type(), event.description(), event.amount(), event.subject(), event.target(), details);
    }

    /** 供结算和纠错共同核对完整用药凭据。@param use 使用物品的真实结果 */
    static Map<String, InitializationValue> useDetails(ApItemUseReceipt use) {
        return Map.of(
                "itemId", new InitializationValue.Text(use.itemId()), "itemName", new InitializationValue.Text(use.itemName()),
                "count", new InitializationValue.IntegerNumber(use.count()), "hpRecovery", new InitializationValue.IntegerNumber(use.hpRecovery()),
                "spRecovery", new InitializationValue.IntegerNumber(use.spRecovery()),
                "remainingCount", new InitializationValue.IntegerNumber(use.remainingCount()));
    }

    @Override public ApRulesetRuntime.ApProjection project(ApRulesetRuntime.ApState state) { return runtime.project(state); }

    /** 仅在叙事视图省略过往已结束的战斗，保留当轮战果和仍限制行动的战败状态。
     * @param state 当前权威状态
     * @param events 本轮已确认的引擎事件，提案时为空列表
     */
    @Override
    public ApRulesetRuntime.ApProjection projectForNarration(ApRulesetRuntime.ApState state, List<ConfirmedEvent> events) {
        ApBattle.Snapshot battle = state.battle();
        boolean battleTurn = events.stream().anyMatch(event -> event.type().startsWith("battle_"));
        if (battle != null && !battle.active() && battle.result() != ApBattle.Result.DEFEAT && !battleTurn) {
            state = state.withSystems(state.systems().withBattle(null));
        }
        ApRulesetRuntime.ApProjection view = project(state);
        if (events.isEmpty()) return view;
        StringBuilder result = new StringBuilder();
        if (events.stream().anyMatch(event -> event.type().startsWith("npc_exchange"))) {
            result.append("give 为玩家付出，receive 为获得。beforeCount 和 afterCount 是整笔交换前后数量。"
                    + "proposed 的后值只是预计，提示查看确认卡，待确认时不可交付、代管或使用。仅 completed 才交接，取消或失效不交付。"
                    + "按确认清单写数量、总价和效果，无单价不反推，不编造附加效果。交换不等于使用。");
        }
        if (events.stream().anyMatch(event -> event.details().containsKey("remainingCount"))) {
            result.append("用同一句话说清完整消耗 count 份和该条目剩余 remainingCount 份，实际效果以本轮为准。");
        }
        if (events.stream().anyMatch(event -> event.type().startsWith("quest_") || event.type().equals("npc_registered"))) {
            result.append("区分登记人物、发布、接取和验收，报酬以登记条款为限。预付与验收发放分开，未办完的手续说明下一步。");
        }
        if (battleTurn) {
            result.append("按实际命中、减伤和伤害交代战况与仍有效的预告。开始遭遇或退路畅通不代表已经移动。");
        }
        return new ApRulesetRuntime.ApProjection(view.state(), view.mealRules(), view.hungerEffect(),
                view.battleGuidance(), result.toString());
    }

    /** 按精确标识查找已确认的世界素材。
     * @param group 世界模板中的素材集合
     * @param id 素材标识
     */
    private JsonNode material(String group, String id) {
        JsonNode material = findMaterial(group, id);
        if (material.isMissingNode()) throw new IllegalArgumentException("未知素材：" + id);
        return material;
    }

    /** 查询本局世界素材，找不到时返回缺失节点。
     * @param group 世界模板中的素材集合
     * @param id 素材标识，可为空
     */
    private JsonNode findMaterial(String group, String id) {
        if (id == null || id.isBlank()) return MissingNode.getInstance();
        for (JsonNode entry : materials.path(group)) {
            if (id.equals(entry.path("id").asText())) return entry;
        }
        return MissingNode.getInstance();
    }

    /** 校验仅用于外观的素材标识。@param key 模型选择的剪影类型 */
    private static String silhouette(String key) {
        if (!SILHOUETTES.containsKey(key)) throw new IllegalArgumentException("剪影 ID 无效。" + SILHOUETTE_GUIDANCE);
        return key;
    }

    /** 将 AI 的结构化意图转换成已支持的 AP 动作。
     * @param intent 已解析的动作及其参数
     * @param state 当前 AP 角色状态
     * @param worldState 可空的世界状态，提供当前区域、地点和天数
     */
    private ApRulesetRuntime.ApAction toAction(ActionIntent intent, ApRulesetRuntime.ApState state, WorldState worldState) {
        Set<String> fields = new HashSet<>();
        for (ActionIntent.Argument argument : intent.arguments()) {
            if (!fields.add(argument.name())) throw new IllegalArgumentException("动作参数重复：" + argument.name());
        }
        long day = worldState == null ? 1 : worldState.day();
        String region = worldState == null || worldState.currentRegion() == null ? "" : worldState.currentRegion();
        String location = worldState == null || worldState.location() == null ? "" : worldState.location();
        return switch (intent.type().toLowerCase(Locale.ROOT)) {
            case "rest" -> new ApRulesetRuntime.Rest();
            case "grant_experience" -> new ApRulesetRuntime.GrantExperience(longArg(intent, "amount", 0));
            case "start_battle" -> {
                if (!START_BATTLE_FIELDS.containsAll(fields)) throw new IllegalArgumentException("遭遇包含不支持的参数");
                List<ApRulesetRuntime.Opponent> others = new ArrayList<>();
                if (fields.contains("others")) {
                    for (JsonNode unit : listArg(intent, "others")) {
                        if (!unit.path("monsterId").isTextual() || unit.size() != (unit.has("silhouette") ? 2 : 1)) {
                            throw new IllegalArgumentException("其他敌人只支持 monsterId 和 silhouette");
                        }
                        if (unit.has("silhouette") && !unit.get("silhouette").isTextual()) {
                            throw new IllegalArgumentException("其他敌人的 silhouette 必须是文本");
                        }
                        others.add(new ApRulesetRuntime.Opponent(unit.get("monsterId").textValue(),
                                silhouette(unit.path("silhouette").asText(ApBattle.UNKNOWN_SILHOUETTE))));
                    }
                }
                yield new ApRulesetRuntime.StartBattle("遭遇", textArg(intent, "monsterId", ""), retreatOpen(intent),
                        fields.contains("loot") ? readItems(listArg(intent, "loot")) : List.of(),
                        silhouette(textArg(intent, "silhouette", ApBattle.UNKNOWN_SILHOUETTE)), others);
            }
            case "battle_special" -> new ApRulesetRuntime.BattleAction(ApBattle.ActionKind.SPECIAL, intent.target(), textArg(intent, "kind", ""), "");
            case "attack" -> new ApRulesetRuntime.BattleAction(ApBattle.ActionKind.ATTACK, textArg(intent, "targetId", intent.target()), "", "");
            case "use_skill" -> new ApRulesetRuntime.BattleAction(ApBattle.ActionKind.SKILL, textArg(intent, "targetId", ""), textArg(intent, "abilityId", intent.target()), "");
            case "cast_spell" -> new ApRulesetRuntime.BattleAction(ApBattle.ActionKind.SPELL, textArg(intent, "targetId", ""), textArg(intent, "abilityId", intent.target()), "");
            case BATTLE_REST -> {
                if (!fields.isEmpty() || !intent.target().isBlank()) throw new IllegalArgumentException("战斗休息无需参数或结算目标。");
                yield new ApRulesetRuntime.BattleAction(ApBattle.ActionKind.REST, "", "", "");
            }
            case RETREAT -> {
                if (!fields.isEmpty() || !intent.target().isBlank()) throw new IllegalArgumentException("撤退无需参数或目标。");
                yield new ApRulesetRuntime.BattleAction(ApBattle.ActionKind.RETREAT, "", "", "");
            }
            case INSPECT_ENEMY -> {
                if (!Set.of("targetId").containsAll(fields)) throw new IllegalArgumentException("战术观察只接受目标标识。");
                yield new ApRulesetRuntime.BattleAction(ApBattle.ActionKind.INSPECT, textArg(intent, "targetId", intent.target()), "", "");
            }
            case NARRATIVE_BATTLE_ACTION -> {
                if (!fields.isEmpty() || !intent.target().isBlank()) throw new IllegalArgumentException("战斗叙事动作无需参数或结算目标。");
                yield new ApRulesetRuntime.BattleAction(ApBattle.ActionKind.NARRATIVE, "", "", "");
            }
            case "register_npc" -> registerNpc(intent, location, day);
            case "talk_npc" -> new ApRulesetRuntime.InteractNpc(textArg(intent, "npcId", ""), "talk",
                    ApNpc.InteractionResult.NEUTRAL, day, day);
            case EXCHANGE -> exchangeWithNpc(intent, fields);
            case "supply_event" -> supplyEvent(intent);
            case "create_skill" -> createdSkill(intent);
            case "defend" -> new ApRulesetRuntime.BattleAction(ApBattle.ActionKind.DEFEND, "", "", "");
            case "learn_ability" -> learnAbility(textArg(intent, "abilityId", intent.target()));
            case "equip_item" -> {
                if (!fields.equals(Set.of("itemId")) || !intent.target().isBlank()) throw new IllegalArgumentException("装备只接受 itemId");
                yield new ApRulesetRuntime.EquipItem(textArg(intent, "itemId", ""));
            }
            case "use_item" -> {
                if (!fields.equals(Set.of("itemId")) || !intent.target().isBlank()) throw new IllegalArgumentException("use_item 仅接受必填文本 itemId，不能按名称或旧资源引用使用");
                String itemId = textArg(intent, "itemId", "");
                if (!itemId.matches("[A-Za-z0-9_-]{1,100}")) throw new IllegalArgumentException("itemId 格式无效");
                yield itemAction(state, itemId);
            }
            case "accept_quest" -> {
                if (!Set.of("questId").containsAll(fields)) throw new IllegalArgumentException("接取只允许指定任务");
                yield new ApRulesetRuntime.AcceptQuest(textArg(intent, "questId", intent.target()), moment(worldState));
            }
            case "complete_quest" -> {
                if (!QUEST_COMPLETION_FIELDS.containsAll(fields)) throw new IllegalArgumentException("委托验收包含不支持的参数");
                yield new ApRulesetRuntime.CompleteQuest(textArg(intent, "questId", intent.target()), textArg(intent, "npcId", ""));
            }
            case "fail_quest" -> {
                if (!Set.of("questId", "reason").containsAll(fields)) throw new IllegalArgumentException("失败参数无效");
                yield new ApRulesetRuntime.FailQuest(textArg(intent, "questId", intent.target()), textArg(intent, "reason", ""));
            }
            case "acquire_item" -> {
                if (!intent.target().isBlank()) throw new IllegalArgumentException("拾取不接受额外目标");
                if (builtIn) {
                    if (!fields.equals(Set.of("items"))) throw new IllegalArgumentException("拾取仅接受 items 列表");
                    yield new ApRulesetRuntime.AcquireItem(readItems(listArg(intent, "items")));
                }
                if (!fields.equals(Set.of("itemName", "itemCategory", "itemTier"))) throw new IllegalArgumentException("模板拾取需要名称、素材和品质");
                ApContent.ItemTemplate template = content.itemTemplates().get(textArg(intent, "itemCategory", "") + ":" + textArg(intent, "itemTier", ""));
                if (template == null) throw new IllegalArgumentException("未知物品模板");
                ApItemEffect effect = new ApItemEffect(template.hpRecovery(), template.spRecovery(), template.clearsStatuses(), List.of(), 0, 0, 0);
                yield new ApRulesetRuntime.AcquireItem(List.of(new ApItem(null, textArg(intent, "itemName", ""), "consumable", 1, effect, "", 0, 0)));
            }
            case "offer_quest" -> {
                if (!questFields.containsAll(fields)) {
                    fields.removeAll(questFields);
                    throw new IllegalArgumentException("委托不支持顶层参数 " + String.join("、", fields) + "。" + ApQuestTerms.DEADLINE);
                }
                yield offerQuest(intent, moment(worldState), region);
            }
            default -> throw new IllegalArgumentException("Unsupported AP intent: " + intent.type());
        };
    }

    /** 解析 NPC 身份登记，拒绝旧库存与余额参数。
     * @param intent NPC 身份登记意图
     * @param location 登记时的当前世界地点
     * @param day 当前世界日，用于确定性初始化人物资料
     */
    private RegisterNpc registerNpc(ActionIntent intent, String location, long day) {
        Set<String> names = intent.arguments().stream().map(ActionIntent.Argument::name).collect(Collectors.toSet());
        if (!Set.of("npcId", "name", "npcType").containsAll(names)) throw new IllegalArgumentException("NPC 登记不接受库存或资金参数");
        return new RegisterNpc(textArg(intent, "npcId", ""), textArg(intent, "name", ""),
                textArg(intent, "npcType", builtIn ? "other" : ""), location, day);
    }

    /** 解析一笔 NPC 交换并拒绝没有定义的参数。
     * @param intent 已去重的结构化交换意图
     * @param fields 实际提交的参数名集合
     */
    private static ExchangeWithNpc exchangeWithNpc(ActionIntent intent, Set<String> fields) {
        if (!NPC_EXCHANGE_FIELDS.equals(fields)) throw new IllegalArgumentException("交换参数必须为 npcId、give、receive");
        JsonNode give = listArg(intent, "give");
        JsonNode receive = listArg(intent, "receive");
        List<InventoryPayment> payments = new ArrayList<>();
        for (JsonNode entry : give) {
            Set<String> names = new HashSet<>(); entry.fieldNames().forEachRemaining(names::add);
            if (!entry.isObject() || !names.equals(Set.of("itemId", "count")) || !entry.path("itemId").isTextual()
                    || !entry.path("count").isIntegralNumber() || !entry.path("count").canConvertToLong()) throw new IllegalArgumentException("give 条目必须是 itemId 与整数 count");
            payments.add(new InventoryPayment(entry.path("itemId").textValue(), entry.path("count").longValue()));
        }
        List<ApItem> items = new ArrayList<>();
        for (JsonNode entry : receive) items.add(ApItemProtocol.read(entry));
        return new ExchangeWithNpc(textArg(intent, "npcId", ""), payments, items);
    }

    /** 获取受限的通用列表参数。@param intent 当前意图 @param name 参数名 */
    private static JsonNode listArg(ActionIntent intent, String name) {
        InitializationValue value = intent.arguments().stream().filter(arg -> arg.name().equals(name)).map(ActionIntent.Argument::value).findFirst().orElseThrow();
        if (!(value instanceof InitializationValue.ListValue list)) throw new IllegalArgumentException(name + " 必须为 list 参数");
        return list.value();
    }



    /** 解析要发放的补给事件，补给量来自该素材关联的 AP 模板。
     * @param intent 包含补给事件素材标识的动作
     */
    private ApRulesetRuntime.SupplyEvent supplyEvent(ActionIntent intent) {
        String id = textArg(intent, "eventId", "");
        if (builtIn) return builtInSupply(id, id);
        JsonNode event = material("event_templates", id);
        JsonNode rule = ApTemplateContent.ruleFor(event, rules);
        if (!"grant_rations".equals(rule.path("rule_type").asText())) {
            throw new IllegalArgumentException("事件素材没有 AP 补给规则：" + id);
        }
        int rations = rule.path("parameters").path("rations").intValue();
        return new ApRulesetRuntime.SupplyEvent(id, event.path("name").asText(id), rations);
    }

    /** 依据 AP 的固定补给规则生成确认效果。
     * @param id 本次事件标识
     * @param effect 已公布的 AP 事件效果类型
     */
    private ApRulesetRuntime.SupplyEvent builtInSupply(String id, String effect) {
        JsonNode rule = builtInRule(effect, "event");
        return new ApRulesetRuntime.SupplyEvent(id, "补给发放", rule.path("parameters").path("rations").intValue());
    }

    /** 将当前世界时段传给委托，独立规则调用默认第一天上午。
     * @param world 可为空的世界快照
     */
    private static ApQuest.Moment moment(WorldState world) {
        return new ApQuest.Moment(world == null ? 1 : world.day(),
                world == null || world.period() == null ? WorldState.Period.MORNING : world.period());
    }

    /** 创建任务实例，奖励由登记规则或无模板局的通用规则决定。
     * @param intent 提供任务实例标识和可选叙事信息的动作
     * @param now 当前游戏时段
     * @param region 当前区域标识，用于补齐任务区域
     */
    private ApRulesetRuntime.OfferQuest offerQuest(ActionIntent intent, ApQuest.Moment now, String region) {
        String id = textArg(intent, "questId", intent.target());
        if (id.isBlank()) throw new IllegalArgumentException("任务标识无效。");
        String templateId = textArg(intent, "questTemplateId", "");
        boolean generic = materials.isMissingNode() && templateId.isBlank();
        JsonNode quest = generic ? MissingNode.getInstance()
                : material("quest_templates", templateId.isBlank() ? id : templateId);
        JsonNode rewardParameters = builtIn ? builtInRule(textArg(intent, "rewardType", "grant_experience"), "quest").path("parameters")
                : generic ? MissingNode.getInstance() : ApTemplateContent.ruleFor(quest, rules).path("parameters");
        ApQuest.Reward reward = ApQuest.Reward.fixed(rewardParameters.path("experience").longValue(),
                rewardParameters.path("copper").longValue(), rewardParameters.path("rations").longValue(),
                rewardParameters.path("potions").longValue());
        String title = textArg(intent, "questTitle", quest.path("name").asText());
        if (generic && title.isBlank()) throw new IllegalArgumentException("委托需要任务标题。");
        ApQuestTerms terms = ApQuestTerms.read(intent, reward);
        if (terms.days() > Long.MAX_VALUE - now.day()) throw new IllegalArgumentException("期限过长");
        return new ApRulesetRuntime.OfferQuest(new ApQuest(id, title,
                textArg(intent, "questRegion", region), textArg(intent, "questGiverNpcId", ""),
                textArg(intent, "questGoal", ""), textArg(intent, "handInInstructions", ""),
                ApQuest.Status.AVAILABLE, List.of(),
                terms.reward(), now, terms.days(), null, terms.due(), ""));
    }

    /** 学习世界素材对应的能力并保存其模板标识。
     * @param id 技能或法术的素材标识
     */
    private ApRulesetRuntime.LearnAbility learnAbility(String id) {
        if (builtIn) {
            JsonNode rule = builtInRule(id, "skill", "spell");
            return new ApRulesetRuntime.LearnAbility(id, content.abilities().get(id), rule.path("template_id").asText());
        }
        if (!materials.isObject()) return new ApRulesetRuntime.LearnAbility(id);
        AbilityDefinition definition = content.abilities().get(id);
        if (definition == null) throw new IllegalArgumentException("未知能力素材：" + id);
        String group = "spell".equals(definition.kind()) ? "spell_types" : "skill_types";
        JsonNode rule = ApTemplateContent.ruleFor(material(group, id), rules);
        return new ApRulesetRuntime.LearnAbility(id, definition, rule.path("template_id").asText());
    }

    /** 将固定的获得列表读取为引擎物品，禁止由 GM 指定内部 ID。
     * @param values 经通用协议约束的原生 JSON 列表
     */
    private static List<ApItem> readItems(JsonNode values) {
        List<ApItem> items = new ArrayList<>();
        for (JsonNode value : values) items.add(ApItemProtocol.read(value));
        return List.copyOf(items);
    }

    /** 根据当前战斗状态选择统一的物品结算。
     * @param state 当前 AP 状态
     * @param itemId 本次明确选中的背包条目 ID
     */
    private static ApRulesetRuntime.ApAction itemAction(ApRulesetRuntime.ApState state, String itemId) {
        if (state.battle() != null && state.battle().active()) {
            return new ApRulesetRuntime.BattleAction(ApBattle.ActionKind.ITEM, "", "", itemId);
        }
        return new ApRulesetRuntime.UseItem(itemId);
    }

    /** 以已注册的计算模板创建可保存的具名能力。
     * @param intent 含稳定技能标识、技能名称及规则模板标识的意图
     */
    private ApRulesetRuntime.LearnAbility createdSkill(ActionIntent intent) {
        String selector = builtIn ? "abilityEffect" : "template_id";
        Set<String> fields = Set.of("abilityId", "name", "description", selector);
        if (intent.arguments().stream().anyMatch(argument -> !fields.contains(argument.name()))) {
            throw new IllegalArgumentException("此模式的能力创建参数为 " + selector + "。");
        }
        String id = textArg(intent, "abilityId", "");
        String name = textArg(intent, "name", "");
        if (!id.matches("[a-zA-Z0-9_-]{1,80}") || name.isBlank() || content.abilities().containsKey(id)) throw new IllegalArgumentException("新技能标识或名称无效");
        String effect = textArg(intent, selector, "");
        JsonNode rule = builtIn ? builtInRule(effect, "skill", "spell") : rules.path(effect);
        if (rule.isMissingNode()) throw new IllegalArgumentException("未知 AP 能力模板：" + effect);
        String templateId = rule.path("template_id").asText();
        String description = textArg(intent, "description", "");
        return new ApRulesetRuntime.LearnAbility(id, ApTemplateContent.ability(id, name, description, rule, templateId), templateId);
    }

    /** 根据 AP 动作声明的效果和实体类别选择内置规则。
     * @param effect AP 对外公布的规则效果类型
     * @param kinds 允许用于该动作的规则实体类别
     */
    private JsonNode builtInRule(String effect, String... kinds) {
        List<String> allowed = List.of(kinds);
        for (JsonNode rule : rules) {
            if (effect.equals(rule.path("rule_type").asText()) && allowed.contains(rule.path("entity_type").asText())) return rule;
        }
        throw new IllegalArgumentException("未知 AP 效果：" + effect);
    }

    /** 读取文本动作参数，缺省时使用预设值。
     * @param intent 待解析的结构化意图
     * @param name 参数名
     * @param fallback 省略参数时的默认值
     */
    private static String textArg(ActionIntent intent, String name, String fallback) {
        for (ActionIntent.Argument argument : intent.arguments()) {
            if (!name.equals(argument.name())) continue;
            if (argument.value() instanceof InitializationValue.Text text) return text.value();
            throw new IllegalArgumentException("动作参数必须是文本：" + name);
        }
        return fallback == null ? "" : fallback;
    }

    /** 读取整数动作参数，兼容直接接口提交的整数字符串。
     * @param intent 待解析的结构化意图
     * @param name 参数名
     * @param fallback 省略参数时的默认值
     */
    private static long longArg(ActionIntent intent, String name, long fallback) {
        for (ActionIntent.Argument argument : intent.arguments()) if (name.equals(argument.name())) {
            if (argument.value() instanceof InitializationValue.IntegerNumber number) return number.value();
            if (argument.value() instanceof InitializationValue.Text text) {
                try { return Long.parseLong(text.value()); }
                catch (NumberFormatException exception) {
                    throw new IllegalArgumentException("动作参数必须是整数：" + name, exception);
                }
            }
            throw new IllegalArgumentException("动作参数必须是整数：" + name);
        }
        return fallback;
    }

    /** 读取开战时已确认的退路条件，缺省表示未确认。
     * @param intent 发起遭遇的结构化意图
     */
    private static boolean retreatOpen(ActionIntent intent) {
        for (ActionIntent.Argument argument : intent.arguments()) {
            if (!"retreatOpen".equals(argument.name())) continue;
            if (argument.value() instanceof InitializationValue.Flag flag) return flag.value();
            throw new IllegalArgumentException("retreatOpen 必须是布尔值");
        }
        return false;
    }
}
