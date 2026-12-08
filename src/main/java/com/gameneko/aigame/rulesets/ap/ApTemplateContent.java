package com.gameneko.aigame.rulesets.ap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.rulesets.ap.ApContent.AbilityDefinition;
import com.gameneko.aigame.rulesets.ap.ApContent.AbilityMechanic;
import com.gameneko.aigame.rulesets.ap.ApContent.IntRange;
import com.gameneko.aigame.rulesets.ap.ApContent.ItemTemplate;
import com.gameneko.aigame.rulesets.ap.ApContent.MonsterDefinition;
import com.gameneko.aigame.rulesets.ap.ApContent.MonsterTactics;
import com.gameneko.aigame.rulesets.ap.ApContent.NpcTemplate;
import com.gameneko.aigame.rulesets.ap.ApContent.TalentDefinition;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 将已登记的 AP 模板转换为可执行的能力、怪物及交互数据。 */
public final class ApTemplateContent {
    private static final Map<String, String> BUILT_IN_NAMES = Map.ofEntries(
            Map.entry("defend", "架挡"), Map.entry("single_target_damage", "单体打击"),
            Map.entry("poison_strike", "施毒攻击"), Map.entry("vulnerability_strike", "破绽攻击"),
            Map.entry("spell_damage", "伤害法术"), Map.entry("self_heal", "自愈法术"),
            Map.entry("basic_attack", "普通野兽"), Map.entry("charging_attack", "蓄势野兽"),
            Map.entry("poison_attack", "带毒生物"), Map.entry("increase_max_hp", "强健体魄"));

    /** 从引擎自带的规则构造基础内容，按效果类型提供给无世界模板的游戏。
     * @param defaults AP 自己提供的已知规则数组
     */
    public static ApGameEngineRuntime builtIn(JsonNode defaults) {
        ObjectNode rules = JsonNodeFactory.instance.objectNode();
        Map<String, AbilityDefinition> abilities = new LinkedHashMap<>();
        Map<String, MonsterDefinition> monsters = new LinkedHashMap<>();
        Map<String, TalentDefinition> talents = new LinkedHashMap<>();
        Map<String, ItemTemplate> items = new LinkedHashMap<>();
        for (JsonNode rule : defaults) {
            String id = rule.path("template_id").asText();
            String effect = rule.path("rule_type").asText();
            String name = BUILT_IN_NAMES.getOrDefault(effect, effect);
            rules.set(id, rule);
            switch (rule.path("entity_type").asText()) {
                case "skill", "spell" -> abilities.put(effect, ability(effect, name, "", rule, id));
                case "monster" -> monsters.put(effect, monster(effect, name, rule, rule.path("parameters")));
                case "talent" -> talents.put(effect, new TalentDefinition(name, "提高生命上限。"));
                case "item" -> items.put(effect + ":common", item(rule));
                default -> { }
            }
        }
        return new ApGameEngineRuntime(new ApContent(talents, abilities, monsters, Map.of(), items), MissingNode.getInstance(), rules);
    }

    /** 创建应用本次世界素材和对应规则定义的 AP 运行时。
     * @param materials 已确认的世界素材，未登记时为空节点
     * @param rules 按模板标识索引的已验证 AP 规则
     */
    public static ApGameEngineRuntime runtime(JsonNode materials, JsonNode rules) {
        if (!materials.path("registered_engines").path("ap").asBoolean()) return new ApGameEngineRuntime();
        return new ApGameEngineRuntime(configure(materials, rules), materials, rules);
    }

    /** 将世界条目映射为本引擎的计算数据。
     * @param materials 已确认的叙事素材
     * @param rules 按标识索引的 AP 规则
     */
    public static ApContent configure(JsonNode materials, JsonNode rules) {
        Map<String, AbilityDefinition> abilities = new LinkedHashMap<>();
        Map<String, MonsterDefinition> monsters = new LinkedHashMap<>();
        Map<String, NpcTemplate> npcs = new LinkedHashMap<>();
        Map<String, TalentDefinition> talents = new LinkedHashMap<>();
        Map<String, ItemTemplate> items = new LinkedHashMap<>();
        for (String group : List.of("skill_types", "spell_types", "monster_types", "npc_types", "talent_types", "item_types")) {
            for (JsonNode item : materials.path(group)) {
                String id = item.path("id").asText();
                String name = item.path("name").asText(id);
                String description = item.path("description").asText();
                JsonNode rule = ruleFor(item, rules);
                JsonNode params = rule.path("parameters");
                switch (group) {
                    case "skill_types", "spell_types" -> abilities.put(id, ability(id, name, description, rule,
                            rule.path("template_id").asText()));
                    case "monster_types" -> monsters.put(id, monster(id, name, rule, params));
                    case "npc_types" -> npcs.put(id, new NpcTemplate(List.of(description), "", 0, false, false, false, false));
                    case "talent_types" -> talents.put(id, new TalentDefinition(name, description));
                    case "item_types" -> items.put(id + ":common", item(rule));
                    default -> throw new IllegalArgumentException("未知素材类别：" + group);
                }
            }
        }
        return new ApContent(talents, abilities, monsters, npcs, items);
    }

    /** 将道具规则转换为可生成的物品定义。
     * @param rule 已确认的 AP 道具规则
     */
    private static ItemTemplate item(JsonNode rule) {
        return new ItemTemplate(new IntRange(1, 1), rule.path("parameters").path("healing").asInt(),
                0, "cure_poison".equals(rule.path("rule_type").asText()), 0, 0);
    }

    /** 将怪物规则转换为已验证的战斗配置。
     * @param id 世界怪物素材标识
     * @param name 显示名称
     * @param rule 已登记的 AP 怪物模板
     * @param parameters 模板的参数对象
     */
    private static MonsterDefinition monster(String id, String name, JsonNode rule, JsonNode parameters) {
        MonsterTactics tactics = "charging_attack".equals(rule.path("rule_type").asText())
                ? new MonsterTactics(parameters.path("charge_hp_percent").intValue(),
                        parameters.path("charge_cost").intValue(), parameters.path("release_cost").intValue(),
                        parameters.path("release_power_percent").intValue(), parameters.path("charge_cue").asText(),
                        parameters.path("weakness_hint").asText(), parameters.path("attack_habit").asText())
                : null;
        return new MonsterDefinition(id, name, parameters.path("max_hp").intValue(),
                parameters.path("attack_power").intValue(), parameters.path("max_ap").asInt(4), tactics,
                "poison_attack".equals(rule.path("rule_type").asText()));
    }

    /** 读取世界素材引用的已登记 AP 模板。
     * @param material 带有 AP 模板引用的世界素材
     * @param rules 按模板标识索引的 AP 规则
     */
    static JsonNode ruleFor(JsonNode material, JsonNode rules) {
        String id = material.path("engines").path("ap").path("template_id").asText();
        JsonNode rule = rules.path(id);
        if (rule.isMissingNode()) throw new IllegalArgumentException("未知 AP 模板：" + id);
        return rule;
    }

    /** 按已注册的规则类型构造具体技能的可执行定义。
     * @param id 本局技能实例标识
     * @param name AI 创作的展示名称
     * @param description 技能的叙事描述
     * @param rule 已验证的 AP 技能或法术模板
     * @param templateId 用于定位计算规则的稳定标识
     */
    static AbilityDefinition ability(String id, String name, String description, JsonNode rule, String templateId) {
        if (rule.isMissingNode()) throw new IllegalArgumentException("未知 AP 能力模板：" + templateId);
        String kind = rule.path("entity_type").asText();
        if (!"skill".equals(kind) && !"spell".equals(kind)) {
            throw new IllegalArgumentException("AP 模板类别不是技能或法术：" + templateId);
        }
        JsonNode p = rule.path("parameters");
        AbilityMechanic.Category category = switch (rule.path("rule_type").asText()) {
            case "single_target_damage", "spell_damage" -> AbilityMechanic.Category.DAMAGE;
            case "poison_strike", "vulnerability_strike" -> AbilityMechanic.Category.DAMAGE_DEBUFF;
            case "self_heal" -> AbilityMechanic.Category.SELF_HEAL;
            case "defend" -> AbilityMechanic.Category.SELF_BUFF;
            default -> throw new IllegalArgumentException("无效的 AP 技能模板");
        };
        String effect = switch (rule.path("rule_type").asText()) {
            case "poison_strike" -> ApRulesetRuntime.POISON;
            case "vulnerability_strike" -> ApRulesetRuntime.VULNERABILITY;
            default -> "";
        };
        AbilityMechanic mechanic = new AbilityMechanic(category, effect, 0, 1, p.path("power").asInt(), 100,
                p.path("healing").asInt(), "guard", p.path("guard").asInt(), false, false, "active");
        return new AbilityDefinition(id, kind, 1, p.path("ap_cost").asInt(),
                p.path("sp_cost").asInt(), p.path("power").asInt(), Map.of(), name, description, description, mechanic);
    }
}
