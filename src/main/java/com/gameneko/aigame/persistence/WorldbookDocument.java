package com.gameneko.aigame.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.content.WorldFocus;
import com.gameneko.aigame.content.WorldbookDefinition;

import java.util.Map;

/** 让单人文件和共享数据库使用相同的世界书格式。 */
final class WorldbookDocument {
    /** 生成目录可直接读取的世界书。
     * @param objectMapper JSON 编码器
     * @param worldbook 自定义世界书
     * @param templatesEnabled 是否保存模板引用
     */
    static ObjectNode encode(ObjectMapper objectMapper, WorldbookDefinition worldbook, boolean templatesEnabled) {
        ObjectNode document = objectMapper.createObjectNode();
        document.set("_meta", objectMapper.valueToTree(Map.of(
                "version", worldbook.contentVersion(), "worldbook_id", worldbook.id(),
                "world_name", worldbook.id(), "type", worldbook.type())));
        ObjectNode setting = objectMapper.createObjectNode();
        setting.put("world_name_hint", worldbook.name());
        setting.put("world_desc_hint", worldbook.descriptionHint());
        if (templatesEnabled) {
            ((ObjectNode) document.path("_meta")).put("template_id", worldbook.templateId());
            setting.put("template_id", worldbook.templateId());
        }
        setting.put("type", worldbook.type());
        if (!worldbook.focus().equals(WorldFocus.EMPTY)) {
            setting.set("focus", objectMapper.valueToTree(worldbook.focus()));
        }
        document.set("world_setting", setting);
        return document;
    }
}
