package com.gameneko.aigame.narrative.prompt;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** 集中登记模型指令。首次使用任一指令时校验并缓存全部资源，统一换行以消除平台差异。 */
public enum PromptText {
    CONFIRMED_RETRY("correction/confirmed-retry"),
    FORMAT("correction/format"),
    OPENING_RETRY("correction/opening-retry"),
    RETRY("correction/retry"),
    AGREEMENTS("gameplay/agreements"),
    CONFIRMED("gameplay/confirmed"),
    CONSULTATION("gameplay/consultation"),
    GM("gameplay/gm"),
    INTENT("gameplay/intent"),
    LOCATION("gameplay/location"),
    OPENING("gameplay/opening"),
    OPENING_INPUT("gameplay/opening-input"),
    OPENING_INTRO("gameplay/opening-intro"),
    SCENE("gameplay/scene"),
    STYLE("gameplay/style"),
    TURN_INTRO("gameplay/turn-intro"),
    EXAMPLE("template/example"),
    GENERATION("template/generation"),
    MATERIALS("template/materials"),
    PROPOSAL("template/proposal"),
    REFERENCES("template/references"),
    REPAIR("template/repair"),
    RULES("template/rules"),
    CRITERIA("world/criteria"),
    FOCUS("world/focus"),
    DRAFT("world/draft"),
    WORLD_STYLE("world/style"),
    JUDGE("world/judge"),
    METADATA("world/metadata");

    private final String text;

    /** 读取 UTF-8 提示词并拒绝缺失或空白文件。
     * @param path 相对 prompts 目录、不含扩展名的资源路径
     */
    PromptText(String path) {
        String resource = "/prompts/" + path + ".md";
        try (InputStream stream = PromptText.class.getResourceAsStream(resource)) {
            if (stream == null) throw new IllegalStateException("提示词不存在 " + resource);
            text = new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            if (text.isBlank()) throw new IllegalStateException("提示词为空 " + resource);
        } catch (IOException failure) {
            throw new IllegalStateException("无法加载提示词 " + resource, failure);
        }
    }

    /** 返回保留末尾换行的提示词正文。 */
    public String text() {
        return text;
    }
}
