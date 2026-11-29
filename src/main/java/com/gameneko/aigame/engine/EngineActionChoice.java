package com.gameneko.aigame.engine;

import java.util.List;

/** 由引擎根据当前状态提供的玩家行动。
 * @param id 当前对局内的行动标识
 * @param label 展示给玩家并用于结算后叙事的文字
 * @param intent 玩家选择后由引擎校验的动作意图
 * @param confirmation 可空的确认卡内容，存在时优先处理该方案
 */
public record EngineActionChoice(String id, String label, ActionIntent intent, Confirmation confirmation) {
    /** 创建无需确认卡的普通选项。
     * @param id 当前可执行选项的稳定标识
     * @param label 供玩家和 GM 阅读的选项文字
     * @param intent 由服务端选项绑定的待结算动作
     */
    public EngineActionChoice(String id, String label, ActionIntent intent) {
        this(id, label, intent, null);
    }

    /** 展示须先由玩家确认或取消的引擎方案。
     * @param title 确认卡标题
     * @param details 需要玩家查看的方案明细
     * @param cancelChoiceId 与确认选项同时提供的取消选项标识
     */
    public record Confirmation(String title, List<Detail> details, String cancelChoiceId) {
        /** 固化本次确认所展示的明细。 */
        public Confirmation { details = List.copyOf(details); }
    }

    /** 表示供玩家阅读的一项确认明细。
     * @param label 明细名称
     * @param value 供玩家阅读的已确定内容
     */
    public record Detail(String label, String value) {}
}
