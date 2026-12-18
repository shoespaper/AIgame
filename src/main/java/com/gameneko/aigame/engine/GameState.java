package com.gameneko.aigame.engine;

/** 引擎拥有的权威规则状态。 */
public interface GameState {
    /** 引擎拒绝提案后，是否必须先征询玩家，禁止重试改做其他动作。
     * @param actionType 被拒动作类型，空提案传空字符串
     */
    default boolean requiresClarificationAfterRejection(String actionType) { return false; }

    /** 当前是否适合向玩家发布自由叙事建议，结构化选项仍由引擎独立校验。 */
    default boolean allowsNarrativeOptions() { return true; }
}
