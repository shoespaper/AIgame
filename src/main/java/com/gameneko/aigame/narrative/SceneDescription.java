package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.content.WorldbookDefinition;

import java.util.regex.Pattern;

/** GM 可选的场景展示提议。
 * @param type 符合通用格式的场景类型 ID
 * @param typeLabel 可空的中文分类名，用于界面展示
 * @param description 用于绘制场景的可见环境描述
 * @param changed 是否在同一命名地点发生了明确的场景切换
 */
public record SceneDescription(String type, String typeLabel, String description, boolean changed) {
    private static final int MAX_DESCRIPTION = 320;
    private static final int MAX_TYPE_LABEL = 32;
    private static final Pattern HAN = Pattern.compile("\\p{IsHan}");

    /** 规范化可选的中文分类名，分类名无效时仍保留场景提议。 */
    public SceneDescription {
        if (typeLabel != null) {
            typeLabel = typeLabel.strip();
            if (typeLabel.codePointCount(0, typeLabel.length()) > MAX_TYPE_LABEL || !HAN.matcher(typeLabel).find()
                    || typeLabel.codePoints().anyMatch(Character::isISOControl)) typeLabel = null;
        }
    }

    /** 说明模型如何附带场景信息。 */
    static String instruction() {
        return """
                可选场景字段 scene 与 narration、action、options、updates 并列，放在 JSON 对象顶层。
                示例 scene 为 {"type":"dungeon_corridor","typeLabel":"地下城走廊","description":"潮湿的石砌通道，两侧是锈蚀的壁灯","changed":false}。
                同类环境优先沿用 confirmedSnapshot.sceneHints 中的 currentType 或 availableTypes 及其 typeLabels。常用类型包括 town、tavern_interior、forest_path、cave、ruins。
                仅在已有分类无法表现当前画面时提出新类型。type 使用符合 %s 的小写稳定分类，不包含具体地名或房间编号。
                新类型及尚未命名的类型请附上 typeLabel，填写最多 %d 字符的单行分类名，至少包含一个汉字。
                description 只写可见环境，最多 %d 字符。仅在同名地点内明确切换画面时将 changed 设为 true。
                开场或换场时尽量提供 scene，无法判断时可省略。它只影响背景展示。
                """.formatted(WorldbookDefinition.TYPE_ID_PATTERN, MAX_TYPE_LABEL, MAX_DESCRIPTION);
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
        return new SceneDescription(type, node.path("typeLabel").textValue(), description, changed.asBoolean(false));
    }
}
