package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.Ability;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.Equipment;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.StatusEffect;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.Talent;

import java.util.ArrayList;
import java.util.List;

/** 保存唯一玩家的身份、属性、生命法力、背包和能力，并以新对象返回自身变化。
 * @param characterName 玩家名字
 * @param age 年龄
 * @param gender 性别描述
 * @param archetype 职业标识
 * @param difficulty 难度标识
 * @param level 当前等级
 * @param xp 本级经验
 * @param xpToNext 升级所需经验
 * @param strength 力量
 * @param dexterity 敏捷
 * @param constitution 体质
 * @param intelligence 智力
 * @param wisdom 感知
 * @param charisma 魅力
 * @param hpCurrent 当前生命
 * @param hpMax 生命上限
 * @param spCurrent 当前法力
 * @param spMax 法力上限
 * @param inventory 唯一背包
 * @param equipment 装备选择
 * @param uniqueTalent 可为空的天赋
 * @param statusEffects 角色持续状态
 * @param skills 已学技能
 * @param spells 已学法术
 */
public record ApPlayer(String characterName, int age, String gender, String archetype, String difficulty,
                       int level, long xp, long xpToNext, int strength, int dexterity, int constitution,
                       int intelligence, int wisdom, int charisma, int hpCurrent, int hpMax,
                       int spCurrent, int spMax, ApInventory inventory, Equipment equipment, Talent uniqueTalent,
                       List<StatusEffect> statusEffects, List<Ability> skills, List<Ability> spells) {
    /** 校验生命法力及必需对象并复制能力列表。 */
    public ApPlayer {
        if (characterName == null || characterName.isBlank() || hpCurrent < 0 || hpMax <= 0 || hpCurrent > hpMax
                || spCurrent < 0 || spMax < 0 || spCurrent > spMax || level < 1 || xp < 0 || xpToNext <= 0
                || inventory == null || equipment == null) throw new IllegalArgumentException("玩家状态无效");
        statusEffects = List.copyOf(statusEffects);
        skills = List.copyOf(skills);
        spells = List.copyOf(spells);
    }

    /** 更新生命法力，所有其他玩家资料保持不变。
     * @param hp 当前生命点数
     * @param sp 当前法力点数
     */
    public ApPlayer withVitality(int hp, int sp) { return copy(hp, hpMax, sp, spMax, inventory, equipment, statusEffects, skills, spells); }

    /** 恢复生命与法力，上限截断，不改变原对象。
     * @param hp 非负生命恢复量
     * @param sp 非负法力恢复量
     */
    public ApPlayer recover(int hp, int sp) {
        if (hp < 0 || sp < 0) throw new IllegalArgumentException("恢复量不能为负数");
        return withVitality((int) Math.min(hpMax, (long) hpCurrent + hp), (int) Math.min(spMax, (long) spCurrent + sp));
    }

    /** 更新唯一背包。
     * @param value 经过库存约束校验的新背包
     */
    public ApPlayer withInventory(ApInventory value) { return copy(hpCurrent, hpMax, spCurrent, spMax, value, equipment, statusEffects, skills, spells); }

    /** 更新当前装备。
     * @param value 装备选择
     */
    public ApPlayer withEquipment(Equipment value) { return copy(hpCurrent, hpMax, spCurrent, spMax, inventory, value, statusEffects, skills, spells); }

    /** 更新角色状态列表。
     * @param values 新的持续状态
     */
    public ApPlayer withStatuses(List<StatusEffect> values) { return copy(hpCurrent, hpMax, spCurrent, spMax, inventory, equipment, values, skills, spells); }

    /** 检查是否已掌握一个能力。
     * @param id 能力实例标识
     */
    public boolean hasAbility(String id) { return skills.stream().anyMatch(a -> a.id().equals(id)) || spells.stream().anyMatch(a -> a.id().equals(id)); }

    /** 学习一个未掌握的能力。
     * @param ability 经规则服务确认的能力
     * @param spell 是否为法术
     */
    public ApPlayer learn(Ability ability, boolean spell) {
        if (hasAbility(ability.id())) throw new IllegalArgumentException("能力已经学会");
        List<Ability> next = new ArrayList<>(spell ? spells : skills);
        next.add(ability);
        return copy(hpCurrent, hpMax, spCurrent, spMax, inventory, equipment, statusEffects, spell ? skills : next, spell ? next : spells);
    }

    /** 发放经验并保留溢出经验，必要时连续升级。
     * @param amount 正整数经验
     */
    public ApPlayer gainExperience(long amount) {
        if (amount <= 0) throw new IllegalArgumentException("经验必须为正数");
        long nextXp = Math.addExact(xp, amount);
        int nextLevel = level;
        long nextNeed = xpToNext;
        while (nextXp >= nextNeed) { nextXp -= nextNeed; nextLevel = Math.addExact(nextLevel, 1); nextNeed = Math.multiplyExact(nextLevel, 100L); }
        return withProgression(nextLevel, nextXp, nextNeed);
    }

    /** 更新已结算的等级和经验。
     * @param value 等级
     * @param nextXp 本级经验
     * @param nextNeed 升级所需经验
     */
    public ApPlayer withProgression(int value, long nextXp, long nextNeed) {
        return new ApPlayer(characterName, age, gender, archetype, difficulty, value, nextXp, nextNeed, strength,
                dexterity, constitution, intelligence, wisdom, charisma, hpCurrent, hpMax, spCurrent, spMax,
                inventory, equipment, uniqueTalent, statusEffects, skills, spells);
    }

    /** 在初始化阶段应用生命上限加成。
     * @param bonus 非负生命点数
     */
    public ApPlayer withStartingHealthBonus(int bonus) {
        if (bonus < 0) throw new IllegalArgumentException("生命加成不能为负数");
        return copy(Math.addExact(hpCurrent, bonus), Math.addExact(hpMax, bonus), spCurrent, spMax, inventory, equipment, statusEffects, skills, spells);
    }

    /** 复制玩家并更新局部状态。
     * @param hp 当前生命
     * @param maxHp 生命上限
     * @param sp 当前法力
     * @param maxSp 法力上限
     * @param items 唯一背包
     * @param gear 装备选择
     * @param statuses 状态列表
     * @param learnedSkills 技能列表
     * @param learnedSpells 法术列表
     */
    private ApPlayer copy(int hp, int maxHp, int sp, int maxSp, ApInventory items, Equipment gear,
                           List<StatusEffect> statuses, List<Ability> learnedSkills, List<Ability> learnedSpells) {
        return new ApPlayer(characterName, age, gender, archetype, difficulty, level, xp, xpToNext, strength,
                dexterity, constitution, intelligence, wisdom, charisma, hp, maxHp, sp, maxSp, items, gear,
                uniqueTalent, statuses, learnedSkills, learnedSpells);
    }
}
