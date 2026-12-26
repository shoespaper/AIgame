package com.gameneko.aigame.engine;

import java.util.List;
import java.util.Optional;

/** 引擎拥有的权威规则状态。 */
public interface GameState {
    /** 当前是否仅接受界面授权的选项。 */
    default boolean choicesOnly() { return false; }

    /** 生成和已保存建议绑定的额外动作。@param options 当前回合的模型建议 */
    default List<EngineActionChoice> suggestedChoices(List<String> options) { return List.of(); }

    /** 判断能否替换一条模型建议。@param before 原建议 @param after 新建议 */
    default boolean allowsOptionChange(String before, String after) { return false; }

    /** 当前是否允许确认叙事修订和约定，缺省拒绝未知引擎。 */
    default boolean allowsGmChanges() { return false; }

    /** 由引擎验证的单项修复，不向客户端或模型暴露类型化状态。
     * @param objectId 受影响的实例标识
     * @param before 旧值说明
     * @param after 新值说明
     * @param result 仅修正该差异的引擎状态
     */
    record Repair(String objectId, String before, String after, GameState result) {}

    /** 根据归档证据核算允许修复的唯一差异。缺省不提供该能力。
     * @param previous 回合前的引擎状态
     * @param events 本轮确认事件
     */
    default Optional<Repair> verifyRepair(GameState previous, List<ConfirmedEvent> events) {
        return Optional.empty();
    }

    /** 引擎拒绝提案后，是否必须先征询玩家，禁止重试改做其他动作。
     * @param actionType 被拒动作类型，空提案传空字符串
     */
    default boolean requiresClarificationAfterRejection(String actionType) { return false; }

    /** 当前是否适合向玩家发布自由叙事建议，结构化选项仍由引擎独立校验。 */
    default boolean allowsNarrativeOptions() { return true; }
}
