package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.narrative.prompt.PromptText;

import java.util.UUID;

/** GM 可选的场景展示提议。
 * @param type 符合通用格式的场景类型 ID
 * @param revisitId 重访已知画面时引用的本局标识，可为空
 * @param description 用于绘制场景的可见环境描述
 * @param changed 是否在同一命名地点发生了明确的场景切换
 * @param skyVisible 画面是否明确能看到天空，缺省或无法判断时为假
 * @param enclosed 是否为光照不随外界昼夜变化的封闭空间
 */
public record SceneDescription(String type, UUID revisitId, String description, boolean changed, boolean skyVisible,
                               boolean enclosed) {
    private static final int MAX_DESCRIPTION = 320;
    /** 分类异常不影响叙事与有效环境描述。 */
    public SceneDescription {
        if (type == null || !SceneTypes.LABELS.containsKey(type)) type = SceneTypes.UNKNOWN;
        if (enclosed) skyVisible = false;
    }

    /** 说明模型如何附带场景信息。
     * @param snapshot 本轮叙事快照，只影响候选提示，不限制合法类型
     */
    static String instruction(NarrativeSnapshot snapshot) {
        return PromptText.SCENE.text().formatted(MAX_DESCRIPTION, SceneTypes.prompt(snapshot));
    }

    /** 将误放在世界更新里的场景展示字段取出，优先采用有效的顶层展示信息。
     * @param reply 模型回复的 JSON 对象，需在世界字段校验前处理
     */
    static SceneDescription extract(JsonNode reply) {
        SceneDescription topLevel = parse(reply.path("scene"));
        if (!(reply.path("updates") instanceof ObjectNode updates)) return topLevel;
        JsonNode misplaced = updates.remove("scene");
        if (topLevel != null || misplaced == null) return topLevel;
        SceneDescription recovered = parse(misplaced);
        if (recovered != null && reply instanceof ObjectNode object) object.set("scene", misplaced);
        return recovered;
    }

    /** 尝试读取可选场景信息，缺失或无效时返回空。
     * @param node GM 输出中 scene 字段的 JSON 节点
     */
    static SceneDescription parse(JsonNode node) {
        if (!node.isObject() || !node.path("description").isTextual()) return null;
        String type = node.path("type").textValue();
        String description = node.path("description").textValue().strip();
        JsonNode changed = node.path("changed");
        if (description.isEmpty() || description.length() > MAX_DESCRIPTION
                || (!changed.isMissingNode() && !changed.isBoolean())) return null;
        JsonNode sky = node.path("skyVisible");
        JsonNode enclosed = node.path("enclosed");
        UUID revisitId = null;
        String reference = node.path("revisitId").textValue();
        if (reference != null) {
            try {
                revisitId = UUID.fromString(reference);
            } catch (IllegalArgumentException ignored) {
                // 非法引用不能阻止新场景展示。
            }
        }
        return new SceneDescription(type, revisitId, description, changed.asBoolean(false),
                sky.isBoolean() && sky.booleanValue(), enclosed.isBoolean() && enclosed.booleanValue());
    }
}
