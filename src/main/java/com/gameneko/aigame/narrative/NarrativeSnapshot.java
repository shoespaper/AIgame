package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.gameneko.aigame.content.WorldbookDefinition;
import com.gameneko.aigame.engine.CharacterProfile;
import com.gameneko.aigame.engine.InitializationValue;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 将已确认的角色、世界事实及引擎投影作为只读叙事上下文。
 * @param world 世界动态视图
 * @param confirmedEvents 已确认事件
 * @param engineProjection 可空的引擎中立展示投影
 * @param worldbook 可空的世界书叙事设定
 * @param templateMaterials 可空的创作素材
 * @param character 已确认的通用角色资料，世界模板提案阶段为空
 * @param turnResult 可空，仅结果描写阶段提供的服务端本轮依据
 * @param knownScenes 本局可重访的画面索引
 * @param agreements 玩家确认的本局叙事约定
 */
public record NarrativeSnapshot(WorldView world,
                                List<ConfirmedEvent> confirmedEvents, Object engineProjection,
                                WorldbookDefinition worldbook,
                                @JsonInclude(JsonInclude.Include.NON_NULL) Object templateMaterials, CharacterProfile character,
                                @JsonInclude(JsonInclude.Include.NON_NULL) TurnResult turnResult,
                                @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> agreements,
                                @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<UUID, SceneHint> knownScenes) {
    /** 画面索引只提供辅助识别信息，不影响权威地点和结算。
     * @param location 已确认的地点名称
     * @param region 所属区域，可为空
     * @param type 场景目录标识
     * @param environment 供同名画面消歧的简短环境描述
     * @param current 是否为当前地点的活动画面
     */
    public record SceneHint(String location, String region, String type, String environment, boolean current) {}

    /** 附加本局可引用的场景。
     * @param scenes 已登记画面标识和简要环境
     */
    public NarrativeSnapshot withScenes(Map<UUID, SceneHint> scenes) {
        return new NarrativeSnapshot(world, confirmedEvents, engineProjection, worldbook, templateMaterials, character, turnResult, agreements, scenes);
    }

    /** 只附加玩家已经确认的约定，私聊内容不进入正式上下文。
     * @param rules 当前分支的有效约定
     */
    public NarrativeSnapshot withAgreements(List<String> rules) {
        return new NarrativeSnapshot(world, confirmedEvents, engineProjection, worldbook, templateMaterials, character, turnResult, rules, knownScenes);
    }

    /** 创建尚未附带结算结果的快照。
     * @param world 世界动态视图
     * @param confirmedEvents 已确认事件
     * @param engineProjection 可空的引擎中立展示投影
     * @param worldbook 可空的世界书叙事设定
     * @param templateMaterials 可空的创作素材
     * @param character 可空的已确认角色资料
     */
    public NarrativeSnapshot(WorldView world, List<ConfirmedEvent> confirmedEvents, Object engineProjection,
                             WorldbookDefinition worldbook, Object templateMaterials, CharacterProfile character) {
        this(world, confirmedEvents, engineProjection, worldbook, templateMaterials, character, null, List.of(), Map.of());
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
        knownScenes = Map.copyOf(knownScenes);
        if (world == null) throw new IllegalArgumentException("Narrative snapshot world is required");
        confirmedEvents = confirmedEvents == null ? List.of() : List.copyOf(confirmedEvents);
    }

    /** 为模型补充世界书的完整设定正文。
     * @param setting 世界书叙事资料
     * @return 附带叙事设定的新快照
     */
    public NarrativeSnapshot withWorldbook(WorldbookDefinition setting) {
        return new NarrativeSnapshot(world, confirmedEvents, engineProjection, setting, templateMaterials, character, turnResult, agreements, knownScenes);
    }

    /** 补充确认阶段登记的世界创作素材。
     * @param materials 世界类型对应的叙事素材
     */
    public NarrativeSnapshot withMaterials(Object materials) {
        return new NarrativeSnapshot(world, confirmedEvents, engineProjection, worldbook, materials, character, turnResult, agreements, knownScenes);
    }

    /** 附加服务端本轮结果，只用于正式描写。
     * @param result 本轮确认事实和未执行原因
     */
    public NarrativeSnapshot withTurnResult(TurnResult result) {
        return new NarrativeSnapshot(world, confirmedEvents, engineProjection, worldbook, templateMaterials, character, result, agreements, knownScenes);
    }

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
