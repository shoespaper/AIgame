package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.engine.WorldState.Period;
import java.util.ArrayList;
import java.util.List;

/** 保存 AP 委托的发布内容、验收人、生命周期与奖励。 */
public record ApQuest(String questId, String title, String region,
                      String questGiverNpcId, String goal, String handInInstructions, Status status,
                      List<Objective> objectives, Reward reward, Moment published, long deadlineDays, Moment accepted, Moment due, String failureReason) {
    public enum Status { AVAILABLE, ACTIVE, COMPLETED, FAILED }

    /** 检查委托标识、验收人、目标和期限，并复制目标列表。 */
    public ApQuest {
        if (questId == null || questId.isBlank()) throw new IllegalArgumentException("Quest id is required");
        title = title == null ? questId : title;
        region = region == null ? "" : region;
        if (questGiverNpcId == null || questGiverNpcId.isBlank()) throw new IllegalArgumentException("委托人标识必填");
        if (goal == null || goal.isBlank()) throw new IllegalArgumentException("委托目标必填");
        handInInstructions = handInInstructions == null ? "" : handInInstructions;
        status = status == null ? Status.AVAILABLE : status;
        objectives = objectives == null ? List.of() : List.copyOf(objectives);
        reward = reward == null ? Reward.none() : reward;
        if (published == null || due != null && due.before(published)) throw new IllegalArgumentException("委托起止时间无效");
        if (deadlineDays < 0) throw new IllegalArgumentException("Quest deadline must not be negative");
        failureReason = failureReason == null ? "" : failureReason;
    }

    /** 接取可用委托并启动其期限。
     * @param now 接取时的权威时段
     */
    public ApQuest accept(Moment now) {
        if (status != Status.AVAILABLE) throw new IllegalArgumentException("Quest is not available");
        if (expired(now)) throw new IllegalArgumentException("委托已逾期");
        Moment end = deadlineDays == 0 ? due : new Moment(Math.addExact(now.day(), deadlineDays - 1), Period.EVENING);
        return new ApQuest(questId, title, region, questGiverNpcId, goal, handInInstructions, Status.ACTIVE,
                objectives, reward, published, deadlineDays, now, end, "");
    }

    /** 推进指定目标。@param objectiveIndex 目标下标 @param amount 正整数进度 */
    public ApQuest progress(int objectiveIndex, int amount) {
        if (status != Status.ACTIVE) throw new IllegalArgumentException("Quest is not active");
        if (objectiveIndex < 0 || objectiveIndex >= objectives.size()) throw new IllegalArgumentException("Unknown quest objective");
        if (amount <= 0) throw new IllegalArgumentException("Objective progress must be positive");
        List<Objective> next = new ArrayList<>(objectives);
        next.set(objectiveIndex, next.get(objectiveIndex).advance(amount));
        return copy(status, next, failureReason);
    }

    /** 判断未终止的任务是否超过最后可交付时段。
     * @param now 当前时段
     */
    public boolean expired(Moment now) {
        return (status == Status.ACTIVE || status == Status.AVAILABLE) && due != null && due.before(now);
    }

    /** 保存游戏日与时段。@param day 游戏日 @param period 世界时段 */
    public record Moment(long day, Period period) {
        /** 校验时间。 */
        public Moment {
            if (day < 1 || period == null) throw new IllegalArgumentException("无效的委托时段");
        }
        /** 比较游戏时间。@param other 另一个时段 */
        boolean before(Moment other) {
            return day < other.day || day == other.day && period.compareTo(other.period) < 0;
        }
    }

    /** 所有已登记目标完成后才能验收。 */
    public ApQuest complete() {
        if (status != Status.ACTIVE) throw new IllegalArgumentException("Quest is not active");
        if (objectives.stream().anyMatch(objective -> !objective.complete())) {
            throw new IllegalArgumentException("Quest objectives are incomplete");
        }
        return copy(Status.COMPLETED, objectives, "");
    }

    /** 终止委托。@param reason 放弃、逾期或剧情失败的原因 */
    public ApQuest fail(String reason) {
        if (status != Status.ACTIVE && status != Status.AVAILABLE) throw new IllegalArgumentException("Quest cannot be failed");
        return copy(Status.FAILED, objectives, reason);
    }

    /** 在保留委托发布内容的情况下更新生命周期数据。
     * @param nextStatus 更新后的任务状态
     * @param nextObjectives 更新后的规则目标列表
     * @param reason 失败原因，未失败时为空字符串
     */
    private ApQuest copy(Status nextStatus, List<Objective> nextObjectives, String reason) {
        return new ApQuest(questId, title, region, questGiverNpcId, goal, handInInstructions, nextStatus, nextObjectives,
                reward, published, deadlineDays, accepted, due, reason);
    }

    public record Objective(String id, String description, int progress, int required) {
        public Objective {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("Objective id is required");
            description = description == null ? "" : description;
            if (progress < 0 || required <= 0) throw new IllegalArgumentException("Invalid objective progress");
            progress = Math.min(progress, required);
        }

        public boolean complete() { return progress >= required; }
        public Objective advance(int amount) { return new Objective(id, description, Math.addExact(progress, amount), required); }
    }

    /** 固定两次发放的实际物品，经验只在完成时发放。
     * @param experience 完成经验
     * @param advance 接取奖励
     * @param completion 验收奖励
     */
    public record Reward(long experience, List<ApItem> advance, List<ApItem> completion) {
        /** 冻结已按同质规则合并的清单。 */
        public Reward {
            if (experience < 0) throw new IllegalArgumentException("经验奖励不能为负");
            advance = List.copyOf(advance);
            completion = List.copyOf(completion);
        }
        /** 将内置或模板资源转换为统一物品。
         * @param experience 经验 @param copper 铜币 @param food 干粮 @param potions 基础药水
         */
        public static Reward fixed(long experience, long copper, long food, long potions) {
            return new Reward(experience, List.of(), ApInventory.supplies(copper, food, potions).items());
        }
        /** 返回空奖励。 */
        public static Reward none() { return new Reward(0, List.of(), List.of()); }
    }
}
