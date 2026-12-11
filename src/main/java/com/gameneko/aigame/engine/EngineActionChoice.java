package com.gameneko.aigame.engine;

import java.util.List;

/** 由引擎根据当前状态提供的玩家行动。
 * @param id 当前对局内的行动标识
 * @param label 展示给玩家并用于结算后叙事的文字
 * @param intent 玩家选择后由引擎校验的动作意图
 * @param confirmation 可空的确认卡内容，存在时优先处理该方案
 * @param presentation 可空的界面展示信息
 */
public record EngineActionChoice(String id, String label, ActionIntent intent, Confirmation confirmation, Presentation presentation) {
    /** 创建无需确认卡的普通选项。
     * @param id 当前可执行选项的稳定标识
     * @param label 供玩家和 GM 阅读的选项文字
     * @param intent 由服务端选项绑定的待结算动作
     */
    public EngineActionChoice(String id, String label, ActionIntent intent) {
        this(id, label, intent, null, null);
    }

    /** 创建带确认卡的玩家选项。
     * @param id 当前对局中的选项标识
     * @param label 选项显示名称
     * @param intent 绑定的结构化动作
     * @param confirmation 可空的确认卡
     */
    public EngineActionChoice(String id, String label, ActionIntent intent, Confirmation confirmation) {
        this(id, label, intent, confirmation, null);
    }

    /** 指定次要候选的显示位置和暂不可用原因。
     * @param secondary 是否放在可展开的更多行动中
     * @param unavailableReason 暂不可用的原因，可为空
     */
    public record Presentation(boolean secondary, String unavailableReason) {}

    /** 展示须先由玩家确认或取消的引擎方案。
     * @param title 确认卡标题
     * @param details 需要玩家查看的方案明细
     * @param cancelChoiceId 与确认选项同时提供的取消选项标识
     * @param exchange 可空的通用资产交换预览，由引擎提供确定的前后数量
     */
    public record Confirmation(String title, List<Detail> details, String cancelChoiceId, AssetExchange exchange) {
        /** 固化本次确认所展示的明细。 */
        public Confirmation { details = List.copyOf(details); }
    }

    /** 展示一笔资产交换，不依赖具体引擎的人物或物品类型。
     * @param counterparty 对手方显示名称
     * @param give 玩家付出清单
     * @param receive 玩家获得清单
     */
    public record AssetExchange(String counterparty, List<AssetChange> give, List<AssetChange> receive) {
        /** 固定双方清单，避免显示内容被后续修改。 */
        public AssetExchange { give = List.copyOf(give); receive = List.copyOf(receive); }
    }

    /** 保存单条交付及整笔交换的前后数量。
     * @param itemId 当前或最终入包的条目标识
     * @param name 物品显示名称
     * @param category 供界面选择图标的分类
     * @param effectSummary 引擎生成的有界效果与装备属性摘要
     * @param count 本侧交付数量，正整数
     * @param beforeCount 整笔提交前该标识的数量
     * @param afterCount 整笔提交后该标识的数量
     */
    public record AssetChange(String itemId, String name, String category, String effectSummary,
                              long count, long beforeCount, long afterCount) {}

    /** 表示供玩家阅读的一项确认明细。
     * @param label 明细名称
     * @param value 供玩家阅读的已确定内容
     */
    public record Detail(String label, String value) {}
}
