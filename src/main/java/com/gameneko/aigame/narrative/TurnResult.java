package com.gameneko.aigame.narrative;

import com.gameneko.aigame.engine.ActionProtocol;
import com.gameneko.aigame.engine.WorldState;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 服务端派生的本轮描写依据，不保存另一份引擎状态。
 * @param ruleResult none 或 confirmed，仅表示本轮有无引擎确认事件
 * @param worldChanges 实际世界字段变化的有界摘要，不含归档修订
 * @param lastRejection 可空，本轮最近一次未执行原因
 */
public record TurnResult(String ruleResult, List<WorldChange> worldChanges, Rejection lastRejection) {
    /** 校验结果分类并固定有限的变化列表。 */
    public TurnResult {
        if (!List.of("none", "confirmed").contains(ruleResult)) throw new IllegalArgumentException("未知回合结果分类");
        worldChanges = List.copyOf(worldChanges);
        if (worldChanges.size() > ActionProtocol.MAX_FIELDS) throw new IllegalArgumentException("世界变化摘要过多");
    }

    /** 从实际世界状态和引擎事件生成描写上下文。
     * @param before 本轮计算前的权威世界
     * @param after 本轮计算后的权威世界
     * @param hasEngineEvents 是否存在本轮引擎确认事件
     */
    public static TurnResult from(WorldState before, WorldState after, boolean hasEngineEvents) {
        List<WorldChange> changes = new ArrayList<>();
        add(changes, "name", before.setting(), after.setting());
        add(changes, "description", before.settingDescription(), after.settingDescription());
        add(changes, "location", before.location(), after.location());
        add(changes, "region", before.currentRegion(), after.currentRegion());
        add(changes, "mainQuest", before.mainQuest(), after.mainQuest());
        add(changes, "originScene", before.originScene(), after.originScene());
        add(changes, "day", before.day(), after.day());
        add(changes, "time", before.time(), after.time());
        add(changes, "period", before.period(), after.period());
        add(changes, "visitedLocations", before.visitedLocations(), after.visitedLocations());
        return new TurnResult(hasEngineEvents ? "confirmed" : "none", changes, null);
    }

    /** 在本次请求内附加拒绝事实，不改变结算状态。
     * @param rejection 最近一次安全业务拒绝，可为空
     */
    public TurnResult withRejection(Rejection rejection) { return new TurnResult(ruleResult, worldChanges, rejection); }

    /** 合并实际事件说明与世界变化，供提交时的系统回执使用。
     * @param outcomes 本轮已确认事件的展示说明
     */
    public List<String> receiptLines(List<String> outcomes) {
        List<String> lines = new ArrayList<>(outcomes);
        for (WorldChange change : worldChanges) {
            if (change.field().equals("period")) continue;
            String label = switch (change.field()) {
                case "name" -> "世界名称";
                case "description" -> "世界说明";
                case "location" -> "地点";
                case "region" -> "区域";
                case "mainQuest" -> "主线方向";
                case "originScene" -> "开场场景";
                case "day" -> "天数";
                case "time" -> "时间";
                case "visitedLocations" -> "到访记录";
                default -> "世界资料";
            };
            lines.add(label + "：" + change.before() + " → " + change.after() + "。");
        }
        return List.copyOf(lines);
    }

    /** 添加实际发生的世界字段变化，文本仅作为有界摘要。
     * @param changes 本轮变化列表
     * @param field 通用世界字段名
     * @param before 原值，可空
     * @param after 新值，可空
     */
    private static void add(List<WorldChange> changes, String field, Object before, Object after) {
        if (!Objects.equals(before, after)) changes.add(new WorldChange(field, String.valueOf(before == null ? "" : before), String.valueOf(after == null ? "" : after)));
    }

    /** 限制摘要文本，不因长世界描述而拒绝原本合法的结算。
     * @param value 原始文本，可空
     * @param limit 对应协议字段上限
     */
    private static String bounded(String value, int limit) {
        String text = value == null ? "" : value;
        return text.length() <= limit ? text : text.substring(0, limit - 1) + "…";
    }

    /** 一项通用世界字段的实际前后值摘要。
     * @param field 白名单世界字段名
     * @param before 原值摘要
     * @param after 新值摘要
     */
    public record WorldChange(String field, String before, String after) {
        /** 统一限制发送给模型的字段和摘要长度。 */
        public WorldChange { field = bounded(field, ActionProtocol.MAX_TARGET); before = bounded(before, ActionProtocol.MAX_TEXT); after = bounded(after, ActionProtocol.MAX_TEXT); }
    }

    /** 只在本轮结果描写中使用的拒绝事实，不携带上游错误正文。
     * @param actionType 被拒绝的引擎动作或 world_updates
     * @param target 动作目标，可空时为空字符串
     * @param reason 归一化业务原因码
     * @param explanation 可以交给 GM 的具体业务说明
     */
    public record Rejection(String actionType, String target, String reason, String explanation) {
        /** 按共用协议限制拒绝摘要，避免重试上下文无限增长。 */
        public Rejection { actionType = bounded(actionType, ActionProtocol.MAX_TARGET); target = bounded(target, ActionProtocol.MAX_TARGET); reason = bounded(reason, ActionProtocol.MAX_TARGET); explanation = bounded(explanation, ActionProtocol.MAX_TEXT); }
    }
}
