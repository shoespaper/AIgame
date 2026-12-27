package com.gameneko.aigame.content;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.regex.Pattern;

/** 世界书实例只保存模板之外的叙事设定。 */
public record WorldbookDefinition(String id, String contentVersion, String name, String type,
                                  @JsonInclude(JsonInclude.Include.NON_EMPTY) String templateId,
                                  String descriptionHint) {
    /** 世界与场景类型共用的稳定标识规则。 */
    public static final String TYPE_ID_PATTERN = "[a-z][a-z0-9_-]{1,63}";
    private static final Pattern TYPE_ID = Pattern.compile(TYPE_ID_PATTERN);

    /** 判断世界类型是否使用合法的稳定标识。
     * @param type 待校验的类型标识，可为空
     * @return 以小写字母开头、由小写字母数字下划线或连字符组成的 2 至 64 字符标识返回真
     */
    public static boolean isValidTypeId(String type) {
        return type != null && TYPE_ID.matcher(type).matches();
    }

    /** 创建并规范化世界书元数据和正文。
     * @param id 世界书稳定标识
     * @param contentVersion 内容版本
     * @param name 世界展示名称
     * @param type 世界类型稳定标识
     * @param templateId 引用的模板标识
     * @param descriptionHint 完整世界设定正文
     */
    public WorldbookDefinition {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Worldbook id is required");
        templateId = templateId == null ? "" : templateId;
        contentVersion = contentVersion == null || contentVersion.isBlank() ? "1.0" : contentVersion;
        name = name == null ? id : name;
        type = type == null ? "" : type;
        descriptionHint = descriptionHint == null ? "" : descriptionHint;
    }
}
