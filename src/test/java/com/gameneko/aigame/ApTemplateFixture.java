package com.gameneko.aigame;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.content.ContentCatalog;
import com.gameneko.aigame.rulesets.ap.ApContent;
import com.gameneko.aigame.content.WorldTemplate;
import com.gameneko.aigame.rulesets.ap.ApTemplateContent;
import com.gameneko.aigame.rulesets.ap.ApTemplatePolicy;

import java.io.IOException;
import org.springframework.test.util.ReflectionTestUtils;
import java.io.UncheckedIOException;

/** 为底层 AP 规则测试组装已确认的异世界模板。 */
final class ApTemplateFixture {
    /** 加载素材并按模板引用建立 AP 规则视图。
     * @param catalog 测试使用的世界内容目录
     */
    static ApContent confirmed(ContentCatalog catalog) {
        Object enabled = ReflectionTestUtils.getField(catalog, "templatesEnabled");
        WorldTemplate template;
        try {
            ReflectionTestUtils.setField(catalog, "templatesEnabled", true);
            template = catalog.template("isekai");
        } finally { ReflectionTestUtils.setField(catalog, "templatesEnabled", enabled); }
        ObjectNode rules = JsonNodeFactory.instance.objectNode();
        try {
            ApTemplatePolicy policy = new ApTemplatePolicy(new ObjectMapper());
            for (JsonNode entry : policy.defaults()) rules.set(entry.path("template_id").asText(), entry);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return ApTemplateContent.configure(template.materials(), rules);
    }
}
