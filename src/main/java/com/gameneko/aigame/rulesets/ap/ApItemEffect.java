package com.gameneko.aigame.rulesets.ap;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** 保存物品已实现的效果和使用条件，无效果时序列化为空对象。
 * @param hpRecovery 每次恢复的生命点数
 * @param spRecovery 每次恢复的法力点数
 * @param clearStatuses 是否清除状态
 * @param statusApplications 施加的状态列表，可为空
 * @param battlePowerBonus 战斗攻击加成
 * @param battleGuardBonus 战斗防御加成
 * @param durationDays 效果持续天数
 * @param supplyUnits 食品每份补给量，目前仅支持零或一
 * @param requiresMissingHp 是否必须受伤才能使用
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
public record ApItemEffect(int hpRecovery, int spRecovery, boolean clearStatuses,
                           List<StatusApplication> statusApplications,
                           int battlePowerBonus, int battleGuardBonus, int durationDays,
                           int supplyUnits, boolean requiresMissingHp) {
    /** 规范化缺失列表并拒绝未实现或越界的效果。 */
    public ApItemEffect {
        if (hpRecovery < 0 || spRecovery < 0 || durationDays < 0
                || battlePowerBonus < 0 || battleGuardBonus < 0 || supplyUnits < 0 || supplyUnits > 1
                || hpRecovery > 10000 || spRecovery > 10000 || durationDays > 365
                || battlePowerBonus > 10000 || battleGuardBonus > 10000) {
            throw new IllegalArgumentException("物品效果超出已支持范围");
        }
        if (battlePowerBonus != 0 || battleGuardBonus != 0 || durationDays != 0) throw new IllegalArgumentException("物品的战斗增益与按日效果尚未实现，不能登记非零效果");
        statusApplications = statusApplications == null ? List.of() : List.copyOf(statusApplications);
        if (statusApplications.size() > 8) throw new IllegalArgumentException("物品状态效果过多");
    }

    /** 创建现有道具效果，不附加食品或受伤限制。
     * @param hpRecovery 生命恢复量
     * @param spRecovery 法力恢复量
     * @param clearStatuses 是否清除状态
     * @param statusApplications 状态效果列表
     * @param battlePowerBonus 攻击加成
     * @param battleGuardBonus 防御加成
     * @param durationDays 持续天数
     */
    public ApItemEffect(int hpRecovery, int spRecovery, boolean clearStatuses, List<StatusApplication> statusApplications,
                        int battlePowerBonus, int battleGuardBonus, int durationDays) {
        this(hpRecovery, spRecovery, clearStatuses, statusApplications, battlePowerBonus, battleGuardBonus, durationDays, 0, false);
    }

    /** 创建无效果的保留字段。 */
    public static ApItemEffect none() { return new ApItemEffect(0, 0, false, List.of(), 0, 0, 0, 0, false); }
    /** 创建原默认药水的治疗效果和使用限制。 */
    public static ApItemEffect potion() { return new ApItemEffect(10, 0, false, List.of(), 0, 0, 0, 0, true); }
    /** 创建一份食品的时段补给效果。 */
    public static ApItemEffect food() { return new ApItemEffect(0, 0, false, List.of(), 0, 0, 0, 1, false); }
    /** 判断是否有已实现的主动使用效果。 */
    public boolean usable() {
        return hpRecovery > 0 || spRecovery > 0 || clearStatuses || !statusApplications.isEmpty()
                || battlePowerBonus > 0 || battleGuardBonus > 0 || supplyUnits > 0;
    }

    /** 描述已经实现的角色状态效果。
     * @param name 非空状态名称
     * @param duration 正整数持续回合
     * @param penalty 状态描述
     */
    public record StatusApplication(String name, int duration, String penalty) {
        /** 校验状态内容。 */
        public StatusApplication {
            if (name == null || name.isBlank() || name.length() > 100 || duration <= 0 || duration > 365) throw new IllegalArgumentException("物品状态效果无效");
            penalty = penalty == null ? "" : penalty;
            if (penalty.length() > 1000) throw new IllegalArgumentException("物品状态说明过长");
        }
    }
}
