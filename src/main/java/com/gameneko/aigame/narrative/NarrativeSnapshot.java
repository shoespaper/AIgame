package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.gameneko.aigame.content.WorldbookDefinition;
import com.gameneko.aigame.engine.CharacterProfile;
import com.gameneko.aigame.engine.InitializationValue;

import java.util.List;
import java.util.Map;

/** 将已确认的角色、世界事实及引擎投影作为只读叙事上下文。
 * @param world 世界动态视图
 * @param confirmedEvents 已确认事件
 * @param engineProjection 可空的引擎中立展示投影
 * @param worldbook 可空的世界书叙事设定
 * @param templateMaterials 可空的创作素材
 * @param character 已确认的通用角色资料，世界模板提案阶段为空
 * @param sceneHints 可空的当前场景及素材类型参考
 * @param turnResult 可空，仅结果描写阶段提供的服务端本轮依据
 * @param agreements 玩家确认的本局叙事约定
 */
public record NarrativeSnapshot(WorldView world,
                                List<ConfirmedEvent> confirmedEvents, Object engineProjection,
                                WorldbookDefinition worldbook,
                                @JsonInclude(JsonInclude.Include.NON_NULL) Object templateMaterials, CharacterProfile character,
                                @JsonInclude(JsonInclude.Include.NON_NULL) SceneHints sceneHints,
                                @JsonInclude(JsonInclude.Include.NON_NULL) TurnResult turnResult,
                                @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> agreements) {
    /** 只附加玩家已经确认的约定，私聊内容不进入正式上下文。
     * @param rules 当前分支的有效约定
     */
    public NarrativeSnapshot withAgreements(List<String> rules) {
        return new NarrativeSnapshot(world, confirmedEvents, engineProjection, worldbook, templateMaterials, character, sceneHints, turnResult, rules);
    }

    /** 创建尚未附带场景类型的快照。
     * @param world 世界动态视图
     * @param confirmedEvents 已确认事件
     * @param engineProjection 可空的引擎中立展示投影
     * @param worldbook 可空的世界书叙事设定
     * @param templateMaterials 可空的创作素材
     * @param character 可空的已确认角色资料
     */
    public NarrativeSnapshot(WorldView world, List<ConfirmedEvent> confirmedEvents, Object engineProjection,
                             WorldbookDefinition worldbook, Object templateMaterials, CharacterProfile character) {
        this(world, confirmedEvents, engineProjection, worldbook, templateMaterials, character, null, null, List.of());
    }
    /** 创建不附带世界书资料的快照。
     * @param world 世界动态视图
     * @param confirmedEvents 已确认事件
     * @param engineProjection 引擎中立的展示投影
     */
    public NarrativeSnapshot(WorldView world, List<ConfirmedEvent> confirmedEvents, Object engineProjection) {
        this(world, confirmedEvents, engineProjection, null, null, null);
    }
    /** 创建不附带引擎和世界书资料的快照。
     * @param world 世界动态视图
     * @param confirmedEvents 已确认事件
     */
    public NarrativeSnapshot(WorldView world, List<ConfirmedEvent> confirmedEvents) {
        this(world, confirmedEvents, null);
    }
    /** 校验叙事快照并复制确认事件。 */
    public NarrativeSnapshot {
        agreements = List.copyOf(agreements);
        if (world == null) throw new IllegalArgumentException("Narrative snapshot world is required");
        confirmedEvents = confirmedEvents == null ? List.of() : List.copyOf(confirmedEvents);
    }

    /** 为模型补充世界书叙事设定，避免开局后丢失故事基调与势力。
     * @param setting 世界书叙事资料
     * @return 附带叙事设定的新快照
     */
    public NarrativeSnapshot withWorldbook(WorldbookDefinition setting) {
        return new NarrativeSnapshot(world, confirmedEvents, engineProjection, setting, templateMaterials, character, sceneHints, turnResult, agreements);
    }

    /** 补充确认阶段登记的世界创作素材。
     * @param materials 世界类型对应的叙事素材
     */
    public NarrativeSnapshot withMaterials(Object materials) {
        return new NarrativeSnapshot(world, confirmedEvents, engineProjection, worldbook, materials, character, sceneHints, turnResult, agreements);
    }

    /** 附加背景匹配类型供 GM 在同类场景复用。
     * @param hints 当前场景和可复用类型，可为空
     */
    public NarrativeSnapshot withSceneHints(SceneHints hints) {
        return new NarrativeSnapshot(world, confirmedEvents, engineProjection, worldbook, templateMaterials, character, hints, turnResult, agreements);
    }

    /** 附加服务端本轮结果，只用于正式描写。
     * @param result 本轮确认事实和未执行原因
     */
    public NarrativeSnapshot withTurnResult(TurnResult result) {
        return new NarrativeSnapshot(world, confirmedEvents, engineProjection, worldbook, templateMaterials, character, sceneHints, result, agreements);
    }

    /** 供 GM 选用的场景类型参考。
     * @param currentType 可空的当前类型 ID
     * @param availableTypes 当前世界可复用的类型 ID
     * @param typeLabels 当前及可复用类型已登记的中文名
     */
    public record SceneHints(String currentType, List<String> availableTypes, Map<String, String> typeLabels) {}

    public record WorldView(long day, String time,
                            String location, String region,
                            List<TimedEventView> deadlines, List<WorldEventView> recentEvents,
                            List<PriceView> prices) {
        public WorldView {
            deadlines = deadlines == null ? List.of() : List.copyOf(deadlines);
            recentEvents = recentEvents == null ? List.of() : List.copyOf(recentEvents);
            prices = prices == null ? List.of() : List.copyOf(prices);
        }
    }

    public record TimedEventView(String id, String description, long daysRemaining, String status) {}
    public record WorldEventView(long day, String type, String description, String materialId) {}
    public record PriceView(String category, int multiplierPercent) {}
    public record ConfirmedEvent(String domain, String type, String subject,
                                 String target, long amount, String outcome,
                                 @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, InitializationValue> details) {
        /** 创建无补充事实的事件。
         * @param domain 所属引擎或世界
         * @param type 事件类型
         * @param subject 行动者
         * @param target 目标
         * @param amount 主要数值
         * @param outcome 权威描述
         */
        public ConfirmedEvent(String domain, String type, String subject, String target, long amount, String outcome) {
            this(domain, type, subject, target, amount, outcome, Map.of());
        }
    }
}
