package com.gameneko.aigame.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.gameneko.aigame.application.port.GameRepository.History;
import com.gameneko.aigame.application.port.GameRepository.Narration;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.CharacterProfile;
import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.engine.EngineActionChoice;

import java.util.List;
import java.util.UUID;

/** 返回权威游戏状态和本次直接动作的确认事件。 */
public record GameInstanceResponse(
        String gameId,
        String worldId,
        String contentVersion,
        String rulesetId,
        String rulesetVersion,
        GameInstance.Lifecycle lifecycle,
        long revision,
        WorldInitializationResponse world,
        CharacterProfile character,
        Object rulesetState,
        List<ConfirmedEvent> confirmedEvents,
        List<ActionChoice> actionChoices,
        @JsonInclude(JsonInclude.Include.NON_NULL) PlayHistory history
) {
    /** 投影未执行引擎动作的游戏状态。
     * @param instance 当前权威游戏实例
     */
    public static GameInstanceResponse from(GameInstance<?> instance) {
        return from(instance, List.of());
    }

    /** 投影动作结算后的游戏状态和本次引擎事件。
     * @param instance 已结算的权威游戏实例
     * @param events 本次引擎确认的事实
     */
    public static GameInstanceResponse from(GameInstance<?> instance, List<ConfirmedEvent> events) {
        return from(instance, events, List.of());
    }

    /** 投影当前状态、结算事件及玩家可执行的选项。
     * @param instance 当前权威游戏实例
     * @param events 本次引擎确认的事件
     * @param choices 当前引擎提供的可执行选项
     */
    public static GameInstanceResponse from(GameInstance<?> instance, List<ConfirmedEvent> events,
                                            List<EngineActionChoice> choices) {
        return from(instance, events, choices, null);
    }

    /** 投影当前状态，并按需附上可在历史记录浏览的内容。
     * @param instance 当前权威实例
     * @param events 本次引擎确认事件
     * @param choices 恢复后当前可执行的选项
     * @param history 读取存档与回溯时返回的完整历史，普通结算为空
     */
    public static GameInstanceResponse from(GameInstance<?> instance, List<ConfirmedEvent> events,
                                            List<EngineActionChoice> choices, History history) {
        return new GameInstanceResponse(instance.gameId(), instance.worldId(), instance.contentVersion(),
                instance.rulesetId(), instance.rulesetVersion(), instance.lifecycle(), instance.revision(),
                WorldInitializationResponse.from(instance.worldState()), instance.character(), instance.rulesetState(),
                List.copyOf(events), choices.stream().map(choice -> new ActionChoice(
                        choice.id(), choice.label(), choice.confirmation(), choice.presentation())).toList(),
                history == null ? null : new PlayHistory(history.opening(), history.turns().stream()
                        .map(turn -> new HistoryTurn(turn.input().id(), turn.input().text(), turn.input().editable(), turn.display(), turn.events())).toList()));
    }

    /** 前端可浏览的开场和按提交顺序排列的回合。
     * @param opening 可空的开场正文及建议
     * @param turns 当前时间线的已归档回合
     */
    public record PlayHistory(Narration opening, List<HistoryTurn> turns) {}

    /** 单条历史回合的输入和回话，不向前端传输权威快照。
     * @param id 回合稳定标识
     * @param text 玩家输入原文或按钮操作文案
     * @param editable 自由输入回合为真，可从历史回溯编辑
     * @param display GM 的正文或系统回执
     * @param confirmedEvents 本轮已归档的引擎回执，用于重载后的结果展示
     */
    public record HistoryTurn(UUID id, String text, boolean editable, Narration display, List<ConfirmedEvent> confirmedEvents) {}

    /** 公开可执行选项的标识和展示文字，动作意图由服务器保管。
     * @param id 当前对局内的行动标识
     * @param label 展示给玩家的文字
     * @param confirmation 可空的引擎确认卡详情
     * @param presentation 可空的界面展示信息
     */
    public record ActionChoice(String id, String label, EngineActionChoice.Confirmation confirmation,
                               EngineActionChoice.Presentation presentation) {}
}
