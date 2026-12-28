package com.gameneko.aigame.content;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.regex.Pattern;
import java.util.List;

/** 世界书实例只保存模板之外的叙事设定。 */
public record WorldbookDefinition(String id, String contentVersion, String name, String type,
                                  @JsonInclude(JsonInclude.Include.NON_EMPTY) String templateId,
                                  String descriptionHint, WorldFocus focus) {
    /** 手工创建的世界书无预选指导。
     * @param id 世界标识
     * @param contentVersion 内容版本
     * @param name 展示名
     * @param type 世界类型
     * @param templateId 可选模板标识
     * @param descriptionHint 正文
     */
    public WorldbookDefinition(String id, String contentVersion, String name, String type,
                               String templateId, String descriptionHint) {
        this(id, contentVersion, name, type, templateId, descriptionHint, WorldFocus.EMPTY);
    }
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

    /** 创建本局叙事视图，保留世界题材，不改写世界书。@param play 按主次选择的玩法，空时沿用默认 */
    public WorldbookDefinition forPlay(List<String> play) {
        if (play.isEmpty()) return this;
        return new WorldbookDefinition(id, contentVersion, name, type, templateId, descriptionHint,
                new WorldFocus(focus.genres(), play));
    }

    /** 创建并规范化世界书元数据和正文。
     * @param id 世界书稳定标识
     * @param contentVersion 内容版本
     * @param name 世界展示名称
     * @param type 世界类型稳定标识
     * @param templateId 引用的模板标识
     * @param descriptionHint 完整世界设定正文
     * @param focus 已验收的题材与玩法
     */
    public WorldbookDefinition {
        if (focus == null) focus = WorldFocus.EMPTY;
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Worldbook id is required");
        templateId = templateId == null ? "" : templateId;
        contentVersion = contentVersion == null || contentVersion.isBlank() ? "1.0" : contentVersion;
        name = name == null ? id : name;
        type = type == null ? "" : type;
        descriptionHint = descriptionHint == null ? "" : descriptionHint;
    }
}
