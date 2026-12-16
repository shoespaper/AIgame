package com.gameneko.aigame.rulesets.ap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.engine.ActionProtocol;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 定义 GM 可提供的物品描述字段，拒绝未知字段和未实现效果。 */
final class ApItemProtocol {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> FIELDS = Set.of("name", "type", "count", "effects", "damage", "weaponDamageBonus", "armorMitigationBonus");
    private static final Map<String, String> EFFECT_TYPES = Map.of(
            "hpRecovery", "整数", "spRecovery", "整数", "battlePowerBonus", "整数", "battleGuardBonus", "整数",
            "durationDays", "整数", "supplyUnits", "整数", "clearStatuses", "布尔值true/false",
            "requiresMissingHp", "布尔值true/false", "statusApplications", "状态对象列表");

    /** 阻止实例化协议工具。 */
    private ApItemProtocol() {}

    /** 读取不含服务端 ID 的物品描述。
     * @param node GM 提交的受限 JSON 对象
     */
    static ApItem read(JsonNode node) {
        ActionProtocol.validateTree(node);
        requireFields(node, FIELDS);
        if (!node.path("name").isTextual() || !node.path("type").isTextual() || !node.path("count").isIntegralNumber()
                || !node.path("count").canConvertToLong() || !node.path("effects").isObject()) throw new IllegalArgumentException(instruction());
        JsonNode effects = node.path("effects");
        requireFields(effects, EFFECT_TYPES.keySet());
        for (Map.Entry<String, String> field : EFFECT_TYPES.entrySet()) {
            String name = field.getKey();
            if (!effects.has(name)) continue;
            if (field.getValue().equals("整数") && (!effects.get(name).isIntegralNumber() || !effects.get(name).canConvertToInt()))
                throw new IllegalArgumentException("effects." + name + " 必须为整数");
            if (field.getValue().equals("布尔值true/false") && !effects.get(name).isBoolean())
                throw new IllegalArgumentException("effects." + name + " 必须为布尔值 true/false，不能填写列表或对象");
        }
        if (effects.has("statusApplications")) {
            if (!effects.get("statusApplications").isArray()) throw new IllegalArgumentException("状态效果必须为列表");
            for (JsonNode status : effects.get("statusApplications")) {
                requireFields(status, Set.of("name", "duration", "penalty"));
                if (!status.path("name").isTextual() || !status.path("duration").isIntegralNumber() || !status.path("duration").canConvertToInt()
                        || status.has("penalty") && !status.get("penalty").isTextual()) throw new IllegalArgumentException("物品状态字段无效");
            }
        }
        try {
            ApItemEffect effect = MAPPER.treeToValue(effects, ApItemEffect.class);
            return new ApItem(null, node.get("name").textValue(), node.get("type").textValue(), node.get("count").longValue(),
                    effect, node.has("damage") ? requireText(node, "damage") : "", integer(node, "weaponDamageBonus"), integer(node, "armorMitigationBonus"));
        } catch (IllegalArgumentException failure) { throw failure; }
        catch (Exception failure) { throw new IllegalArgumentException("物品 effects 不符合已实现协议", failure); }
    }

    /** 校验字段白名单。
     * @param node 当前对象
     * @param allowed 允许的字段集合
     */
    private static void requireFields(JsonNode node, Set<String> allowed) {
        if (!node.isObject()) throw new IllegalArgumentException("物品描述须为对象");
        Set<String> fields = new HashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(fields::add);
        if (!allowed.containsAll(fields)) throw new IllegalArgumentException("物品或效果包含未知字段：" + fields);
    }

    /** 读取可选整数属性。
     * @param node 物品描述
     * @param name 字段名
     */
    private static int integer(JsonNode node, String name) {
        if (!node.has(name)) return 0;
        if (!node.get(name).isIntegralNumber() || !node.get(name).canConvertToInt()) throw new IllegalArgumentException("装备属性须为整数");
        return node.get(name).intValue();
    }

    /** 读取已提供的字符串属性。
     * @param node 物品描述
     * @param name 字段名
     */
    private static String requireText(JsonNode node, String name) {
        if (!node.get(name).isTextual()) throw new IllegalArgumentException("物品文字属性无效");
        return node.get(name).textValue();
    }

    /** 生成与解析字段共用的模型说明。 */
    static String instruction() {
        return "物品描述字段：name（最多" + ApItem.MAX_NAME_LENGTH + "字）、type（" + String.join("、", ApItem.TYPES.stream().sorted().toList())
                + "）、count（1至" + ApItem.MAX_COUNT + "）、effects（必填对象，支持 " + EFFECT_TYPES.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(field -> field.getKey() + "（" + field.getValue() + "）").collect(Collectors.joining("、"))
                + "，无效果为{}；货币使用currency，name为具体币种，effects为空，不自动换汇；clearStatuses=true 清除角色状态列表，战斗中也清除战斗状态列表，不能限定只清除中毒；能充饥的食品必须type=food且supplyUnits=1，只有名称或空effects不算进食；其他物品不得填写补给效果）。可选 damage、weaponDamageBonus、armorMitigationBonus。不提供 id，服务端入包生成或合并。";
    }
}
