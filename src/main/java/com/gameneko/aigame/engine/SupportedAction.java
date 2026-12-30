package com.gameneko.aigame.engine;

import java.util.List;

/** 声明引擎可结算的动作，参数引用仅用于精简模型提示。
 * @param type 动作标识
 * @param description 动作说明，引用参数组时也说明字段变换规则
 * @param parameters 当前动作完整参数
 * @param parameterSource 可复用的参数说明所属动作标识，空串表示直接列出
 */
public record SupportedAction(String type, String description, List<Parameter> parameters, String parameterSource) {
    /** 声明直接列出参数的动作。
     * @param type 动作标识
     * @param description 动作说明
     * @param parameters 当前动作完整参数
     */
    public SupportedAction(String type, String description, List<Parameter> parameters) {
        this(type, description, parameters, "");
    }

    public SupportedAction {
        if (type == null || type.isBlank()) throw new IllegalArgumentException("Supported action type is required");
        type = type.trim();
        parameterSource = parameterSource == null ? "" : parameterSource.trim();
        description = description == null ? "" : description;
        parameters = parameters == null ? List.of() : List.copyOf(parameters);
    }

    /** 描述某个引擎动作所需的单个参数。 */
    /** @param name 参数名 @param valueType 取值类型 @param description 参数说明 @param required 是否必填 */
    public record Parameter(String name, String valueType, String description, boolean required) {
        public Parameter {
            if (name == null || name.isBlank() || valueType == null || valueType.isBlank()) {
                throw new IllegalArgumentException("Parameter name and value type are required");
            }
            name = name.trim();
            valueType = valueType.trim();
            description = description == null ? "" : description;
        }
    }
}
