package com.gameneko.aigame.engine;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.JsonNode;

/** 初始化 schema 与结构化行动参数接受的有限类型数据。 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = InitializationValue.Text.class, name = "text"),
        @JsonSubTypes.Type(value = InitializationValue.IntegerNumber.class, name = "integer"),
        @JsonSubTypes.Type(value = InitializationValue.DecimalNumber.class, name = "decimal"),
        @JsonSubTypes.Type(value = InitializationValue.Flag.class, name = "flag"),
        @JsonSubTypes.Type(value = InitializationValue.ObjectValue.class, name = "object"),
        @JsonSubTypes.Type(value = InitializationValue.ListValue.class, name = "list")
})
public sealed interface InitializationValue permits InitializationValue.Text, InitializationValue.IntegerNumber,
        InitializationValue.DecimalNumber, InitializationValue.Flag, InitializationValue.ObjectValue, InitializationValue.ListValue {
    record Text(String value) implements InitializationValue {
        public Text { if (value == null) throw new IllegalArgumentException("Text value is required"); }
    }

    record IntegerNumber(long value) implements InitializationValue {}

    record DecimalNumber(double value) implements InitializationValue {
        public DecimalNumber { if (!Double.isFinite(value)) throw new IllegalArgumentException("Decimal value must be finite"); }
    }

    record Flag(boolean value) implements InitializationValue {}

    /** 传递受限的引擎无关对象，内部规则由所选引擎解释。
     * @param value JSON 对象，不可为空
     */
    record ObjectValue(JsonNode value) implements InitializationValue {
        /** 复制并校验对象结构。 */
        public ObjectValue { if (value == null || !value.isObject()) throw new IllegalArgumentException("参数须为对象"); ActionProtocol.validateTree(value); value = value.deepCopy(); }
    }

    /** 传递受限的引擎无关列表。
     * @param value JSON 数组，不可为空
     */
    record ListValue(JsonNode value) implements InitializationValue {
        /** 复制并校验列表结构。 */
        public ListValue { if (value == null || !value.isArray()) throw new IllegalArgumentException("参数须为列表"); ActionProtocol.validateTree(value); value = value.deepCopy(); }
    }
}
