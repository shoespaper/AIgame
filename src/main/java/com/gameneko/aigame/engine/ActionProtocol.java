package com.gameneko.aigame.engine;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Iterator;
import java.util.Map;

/** 集中定义结构化动作的通用边界，提示与解析共用相同限制。 */
public final class ActionProtocol {
    public static final int MAX_TEXT = 1000;
    public static final int MAX_ARGUMENTS = 32;
    public static final int MAX_TARGET = 256;
    public static final int MAX_DEPTH = 6;
    public static final int MAX_ENTRIES = 8;
    public static final int MAX_FIELDS = 16;
    public static final int MAX_NODES = 256;

    /** 阻止实例化协议常量。 */
    private ActionProtocol() {}

    /** 校验复杂动作参数，禁止无界结构。
     * @param value 待校验的 JSON 对象或列表
     */
    public static void validateTree(JsonNode value) { check(value, 0, new int[] {0}); }

    /** 递归检查节点、深度、文本和集合边界。
     * @param value 当前节点
     * @param depth 当前嵌套深度
     * @param nodes 共用节点计数器
     */
    private static void check(JsonNode value, int depth, int[] nodes) {
        if (value == null || value.isNull() || depth > MAX_DEPTH || ++nodes[0] > MAX_NODES) throw new IllegalArgumentException("动作结构过深、过大或含空值");
        if (value.isContainerNode()) {
            if (value.size() > (value.isObject() ? MAX_FIELDS : MAX_ENTRIES)) throw new IllegalArgumentException("动作集合条目过多");
            if (value.isObject()) {
                Iterator<Map.Entry<String, JsonNode>> fields = value.fields();
                while (fields.hasNext()) {
                    Map.Entry<String, JsonNode> field = fields.next();
                    if (!field.getKey().matches("[A-Za-z][A-Za-z0-9_]{0,63}")) throw new IllegalArgumentException("动作对象字段名无效");
                    check(field.getValue(), depth + 1, nodes);
                }
            } else for (JsonNode child : value) check(child, depth + 1, nodes);
        } else if (value.isTextual() && value.textValue().length() > MAX_TEXT) throw new IllegalArgumentException("动作文本过长");
        else if (value.isNumber() && !Double.isFinite(value.doubleValue())) throw new IllegalArgumentException("动作数值非有限数");
    }

    /** 返回与校验一致的模型约束说明。 */
    public static String instruction() {
        return "动作参数最多 " + MAX_ARGUMENTS + " 项，文本最多 " + MAX_TEXT + " 字符；list/object 使用原生 JSON 数组或对象，嵌套最多 "
                + MAX_DEPTH + " 层，每个列表最多 " + MAX_ENTRIES + " 项，每个对象最多 " + MAX_FIELDS + " 个字段，总节点最多 " + MAX_NODES + "，不允许 null。";
    }
}
