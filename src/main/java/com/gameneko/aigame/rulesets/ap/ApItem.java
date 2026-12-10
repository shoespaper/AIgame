package com.gameneko.aigame.rulesets.ap;

import java.util.Set;
import java.util.UUID;

/** 保存背包中一种同质物品的身份、数量、效果和装备属性。
 * @param id 当前背包条目的稳定标识，新建描述可为空，由服务端生成
 * @param name 物品显示名称
 * @param type 规则分类
 * @param count 正整数数量
 * @param effects 已确认的结构化效果，无效果时为空对象
 * @param damage 装备伤害说明，可为空字符串
 * @param weaponDamageBonus 武器伤害加成
 * @param armorMitigationBonus 护甲减伤加成
 */
public record ApItem(String id, String name, String type, long count, ApItemEffect effects,
                     String damage, int weaponDamageBonus, int armorMitigationBonus) {
    public static final long MAX_COUNT = 1_000_000_000L;
    public static final int MAX_NAME_LENGTH = 100;
    public static final Set<String> TYPES = Set.of("currency", "food", "consumable", "weapon", "armor", "accessory", "material", "loot");

    /** 校验所有属性并为新条目生成稳定身份。 */
    public ApItem {
        id = id == null ? UUID.randomUUID().toString() : id;
        if (!id.matches("[A-Za-z0-9_-]{1,100}") || name == null || name.isBlank()
                || name.length() > MAX_NAME_LENGTH || !TYPES.contains(type) || count <= 0 || count > MAX_COUNT
                || weaponDamageBonus < 0 || armorMitigationBonus < 0) {
            throw new IllegalArgumentException("物品标识、分类、数量或属性无效");
        }
        effects = effects == null ? ApItemEffect.none() : effects;
        damage = damage == null ? "" : damage;
        if (damage.length() > 100) throw new IllegalArgumentException("物品伤害说明过长");
        if ("currency".equals(type) && (!"铜币".equals(name) || !effects.equals(ApItemEffect.none()) || !damage.isBlank()
                || weaponDamageBonus != 0 || armorMitigationBonus != 0)) {
            throw new IllegalArgumentException("当前币制仅支持无特殊效果的铜币");
        }
        if (effects.supplyUnits() > 0 && !"food".equals(type)) throw new IllegalArgumentException("补给效果仅适用于食物");
    }

    /** 创建没有装备加成的新物品。
     * @param name 显示名称
     * @param type 规则分类
     * @param damage 伤害说明
     * @param count 正整数数量
     */
    public ApItem(String name, String type, String damage, long count) {
        this(null, name, type, count, ApItemEffect.none(), damage, 0, 0);
    }

    /** 判断两条物品是否可以合并，不比较身份和数量。
     * @param other 待比较的非空物品
     */
    public boolean sameKind(ApItem other) {
        return name.equals(other.name) && type.equals(other.type) && effects.equals(other.effects)
                && damage.equals(other.damage) && weaponDamageBonus == other.weaponDamageBonus
                && armorMitigationBonus == other.armorMitigationBonus;
    }

    /** 保留身份与属性并替换数量。
     * @param value 替换后的正整数数量
     */
    public ApItem withCount(long value) {
        return new ApItem(id, name, type, value, effects, damage, weaponDamageBonus, armorMitigationBonus);
    }
}
