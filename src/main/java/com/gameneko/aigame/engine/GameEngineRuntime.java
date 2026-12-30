package com.gameneko.aigame.engine;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/** Minimal contract for an optional, typed game engine selected at game creation. */
public interface GameEngineRuntime<S extends GameState, P> {
    String id();

    String version();

    /** 返回可供兼容创建入口使用的引擎字段默认答案。
     * @return 当前引擎拥有的默认初始化字段
     */
    Map<String, InitializationValue> defaultInitializationAnswers();

    /** 返回引擎配置表单的字段及约束。 */
    InitializationSchema initializationSchema();

    /** 追加依赖多个配置字段或角色资料的引擎规则。
     * @param character 已通过基础校验的角色资料
     * @param config 引擎专用配置字段
     */
    default InitializationSchema.ValidationResult validateInitialization(CharacterProfile character,
                                                                         Map<String, InitializationValue> config) {
        return new InitializationSchema.ValidationResult(true, Map.of());
    }

    /** 返回引擎提供的建角提案协议。 */
    String initializationInstruction();

    /** 根据已确认的资料创建引擎初始状态。
     * @param character 通用角色资料
     * @param config 引擎专用配置字段
     * @param proposal 待引擎校验的 GM 建角提案
     */
    S initialize(CharacterProfile character, Map<String, InitializationValue> config, JsonNode proposal);

    /** 指示本引擎是否启用世界时钟的结构化时段。 */
    default boolean usesTimePeriods() { return false; }

    /** 在新时段开始时结算引擎规则，开局也调用一次。
     * @param state 时段开始前的引擎状态
     * @param world 已进入该时段的权威世界状态
     */
    default EngineResolution<S> onPeriodStarted(S state, WorldState world) {
        return new EngineResolution<>(state, List.of());
    }

    /** 返回当前引擎可执行的动作清单，供叙事层生成结构化意图。 */
    default List<SupportedAction> supportedActions() {
        return List.of();
    }

    /** 返回当前状态下可直接交给玩家选择的动作。
     * @param state 当前权威引擎状态
     */
    default List<EngineActionChoice> actionChoices(S state) {
        return List.of();
    }

    /** 验证当前入口能否提交该动作，拒绝时抛出 IllegalArgumentException。
     * @param intent 待校验的结构化动作意图
     * @param source 服务端确认的动作来源
     */
    default void validateActionSource(ActionIntent intent, ActionSource source) {}

    /** 校验本次行动同时提出的世界变化，默认不增加约束。
     * @param state 结算前规则状态
     * @param world 原世界快照
     * @param updates 通过通用字段筛选的更新
     */
    default void validateWorldUpdates(S state, WorldState world, Map<String, InitializationValue> updates) {}

    /** 检查当前引擎状态是否允许纯叙事回合。
     * @param state 当前权威引擎状态
     */
    default void validateActionlessNarration(S state) {}

    /** 校验并结算动作，动作被拒绝时抛出 IllegalArgumentException。
     * @param state 当前引擎状态
     * @param intent 待校验的结构化动作意图
     */
    EngineResolution<S> resolve(S state, ActionIntent intent);

    /** 校验并结算需要世界上下文的动作。
     * @param state 当前引擎状态
     * @param intent 待校验的结构化动作意图
     * @param world 当前确认的世界状态
     */
    default EngineResolution<S> resolve(S state, ActionIntent intent, WorldState world) {
        return resolve(state, intent);
    }

    /** 接收世界推进后的事实并执行引擎自己的规则。
     * @param state 推进动作结算后的引擎状态
     * @param worldDay 推进后的世界天数
     * @param seed 本轮确定性随机种子
     * @param newEvents 本轮新增的世界事实
     */
    default EngineResolution<S> afterWorldAdvance(S state, long worldDay, long seed, List<WorldEvent> newEvents) {
        return new EngineResolution<>(state, List.of());
    }

    P project(S state);

    /** 根据本轮已确认的事件生成模型专用投影，默认沿用普通投影。
     * @param state 当前引擎状态
     * @param events 本轮引擎确认事件，普通行动提案时为空
     */
    default P projectForNarration(S state, List<ConfirmedEvent> events) {
        return project(state);
    }
}
