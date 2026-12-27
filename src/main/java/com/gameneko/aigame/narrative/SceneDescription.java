package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.content.WorldbookDefinition;
import com.gameneko.aigame.narrative.prompt.PromptText;

import java.util.regex.Pattern;

/** GM 可选的场景展示提议。
 * @param type 符合通用格式的场景类型 ID
 * @param typeLabel 可空的中文分类名，用于界面展示
 * @param description 用于绘制场景的可见环境描述
 * @param changed 是否在同一命名地点发生了明确的场景切换
 * @param skyVisible 画面是否明确能看到天空，缺省或无法判断时为假
 * @param enclosed 是否为光照不随外界昼夜变化的封闭空间
 */
public record SceneDescription(String type, String typeLabel, String description, boolean changed, boolean skyVisible,
                               boolean enclosed) {
    private static final int MAX_DESCRIPTION = 320;
    private static final int MAX_TYPE_LABEL = 32;
    private static final Pattern HAN = Pattern.compile("\\p{IsHan}");

    /** 规范化可选的中文分类名，分类名无效时仍保留场景提议。 */
    public SceneDescription {
        if (enclosed) skyVisible = false;
        if (typeLabel != null) {
            typeLabel = typeLabel.strip();
            if (typeLabel.codePointCount(0, typeLabel.length()) > MAX_TYPE_LABEL || !HAN.matcher(typeLabel).find()
                    || typeLabel.codePoints().anyMatch(Character::isISOControl)) typeLabel = null;
        }
    }

    /** 说明模型如何附带场景信息。 */
    static String instruction() {
        return PromptText.SCENE.text().formatted(WorldbookDefinition.TYPE_ID_PATTERN, MAX_TYPE_LABEL, MAX_DESCRIPTION);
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
        if (!node.isObject() || !node.path("type").isTextual() || !node.path("description").isTextual()) return null;
        String type = node.path("type").textValue();
        String description = node.path("description").textValue().strip();
        JsonNode changed = node.path("changed");
        if (!WorldbookDefinition.isValidTypeId(type) || description.isEmpty() || description.length() > MAX_DESCRIPTION
                || (!changed.isMissingNode() && !changed.isBoolean())) return null;
        JsonNode sky = node.path("skyVisible");
        JsonNode enclosed = node.path("enclosed");
        return new SceneDescription(type, node.path("typeLabel").textValue(), description, changed.asBoolean(false),
                sky.isBoolean() && sky.booleanValue(), enclosed.isBoolean() && enclosed.booleanValue());
    }
}
