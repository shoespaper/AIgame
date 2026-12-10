package com.gameneko.aigame.api;

import com.fasterxml.jackson.databind.JsonNode;

/** Bounded JSON representation of one engine-neutral action argument. */
public record ActionArgumentRequest(String name, String type, String text, Long integer,
                                    Double decimal, Boolean flag, JsonNode object, JsonNode list) {
    /** 创建一个标量参数。
     * @param name 参数名称
     * @param type 参数类型
     * @param text 可为空的文本值
     * @param integer 可为空的整数值
     * @param decimal 可为空的小数值
     * @param flag 可为空的布尔值
     */
    public ActionArgumentRequest(String name, String type, String text, Long integer, Double decimal, Boolean flag) {
        this(name, type, text, integer, decimal, flag, null, null);
    }
}
