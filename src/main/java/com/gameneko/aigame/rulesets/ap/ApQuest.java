package com.gameneko.aigame.rulesets.ap;

import java.util.List;

/** 保存 AP 委托的发布内容、验收人、生命周期与奖励。 */
public record ApQuest(String questId, String title, String region,
                      String questGiverNpcId, String goal, String handInInstructions, Status status,
                      List<Objective> objectives, Reward reward, long generatedDay,
                      long deadlineDays, long daysRemaining, String failureReason) {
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
        if (deadlineDays < 0 || daysRemaining < 0) throw new IllegalArgumentException("Quest deadline must not be negative");
        failureReason = failureReason == null ? "" : failureReason;
    }

    /** 接取可用委托并启动其期限。 */
    public ApQuest accept() {
        if (status != Status.AVAILABLE) throw new IllegalArgumentException("Quest is not available");
        return copy(Status.ACTIVE, objectives, deadlineDays, "");
    }

    public ApQuest progress(int objectiveIndex, int amount) {
        if (status != Status.ACTIVE) throw new IllegalArgumentException("Quest is not active");
        if (objectiveIndex < 0 || objectiveIndex >= objectives.size()) throw new IllegalArgumentException("Unknown quest objective");
        if (amount <= 0) throw new IllegalArgumentException("Objective progress must be positive");
        var next = new java.util.ArrayList<>(objectives);
        next.set(objectiveIndex, next.get(objectiveIndex).advance(amount));
        return copy(status, next, daysRemaining, failureReason);
    }

    public ApQuest tickDay() {
        if (status != Status.ACTIVE || deadlineDays == 0) return this;
        long remaining = Math.max(0, daysRemaining - 1);
        return copy(remaining == 0 ? Status.FAILED : status, objectives, remaining,
                remaining == 0 ? "deadline_expired" : failureReason);
    }

    public ApQuest complete() {
        if (status != Status.ACTIVE) throw new IllegalArgumentException("Quest is not active");
        if (objectives.stream().anyMatch(objective -> !objective.complete())) {
            throw new IllegalArgumentException("Quest objectives are incomplete");
        }
        return copy(Status.COMPLETED, objectives, daysRemaining, "");
    }

    public ApQuest fail(String reason) {
        if (status != Status.ACTIVE && status != Status.AVAILABLE) throw new IllegalArgumentException("Quest cannot be failed");
        return copy(Status.FAILED, objectives, daysRemaining, reason);
    }

    /** 在保留委托发布内容的情况下更新生命周期数据。
     * @param nextStatus 更新后的任务状态
     * @param nextObjectives 更新后的规则目标列表
     * @param remaining 剩余游戏天数
     * @param reason 失败原因，未失败时为空字符串
     */
    private ApQuest copy(Status nextStatus, List<Objective> nextObjectives, long remaining, String reason) {
        return new ApQuest(questId, title, region, questGiverNpcId, goal, handInInstructions, nextStatus, nextObjectives,
                reward, generatedDay, deadlineDays, remaining, reason);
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

    public record Reward(long experience, long copper, long rations, long potions) {
        public Reward {
            if (experience < 0 || copper < 0 || rations < 0 || potions < 0) {
                throw new IllegalArgumentException("Quest rewards must not be negative");
            }
        }
        public static Reward none() { return new Reward(0, 0, 0, 0); }
    }
}
