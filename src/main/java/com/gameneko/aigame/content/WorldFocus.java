package com.gameneko.aigame.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 保存经目录核对的题材和玩法标识，不含模型生成的指令。
 * @param genres 按主次排列的题材标识
 * @param play 按主次排列的玩法标识
 */
public record WorldFocus(List<String> genres, List<String> play) {
    public static final int MAX_PER_GROUP = 2;
    private static final Catalogue CATALOGUE = load();
    public static final WorldFocus EMPTY = new WorldFocus(List.of(), List.of());

    /** 目录中的单项指导。
     * @param label 识别标签
     * @param build 创作和验收依据
     * @param scene 游玩指导
     * @param hint 玩法说明，题材可空
     * @param opening 主玩法的开场取材，可空
     * @param style 仅用于草案正文的题材文风，可空
     */
    private record Guide(String label, String build, String scene, String hint, String opening, String style) {}

    /** 优先突出主玩法，次玩法只补充风味。 */
    public String openingDirection() {
        if (play.isEmpty()) return "";
        Guide primary = CATALOGUE.play().get(play.getFirst());
        String extra = play.stream().skip(1).map(id -> CATALOGUE.play().get(id).label()).collect(Collectors.joining("、"));
        return "\n本局主玩法是「" + primary.label() + "」。" + (extra.isEmpty() ? "" : "兼顾「" + extra + "」。")
                + (primary.opening() == null ? "" : primary.opening());
    }

    /** 玩家可选的玩法。@param id 稳定标识 @param label 展示名 @param hint 说明 */
    public record PlayChoice(String id, String label, String hint) {}

    /** 导入时可选的题材。@param id 稳定标识 @param label 中文名称 */
    public record GenreChoice(String id, String label) {}

    /** 从指导目录提供题材选项。 */
    public static List<GenreChoice> genreChoices() {
        return CATALOGUE.genres().entrySet().stream()
                .map(entry -> new GenreChoice(entry.getKey(), entry.getValue().label())).toList();
    }

    /** 只公开玩家可见的玩法说明。 */
    public static List<PlayChoice> playChoices() {
        return CATALOGUE.play().entrySet().stream()
                .map(entry -> new PlayChoice(entry.getKey(), entry.getValue().label(), entry.getValue().hint())).toList();
    }

    /** 指导目录。@param genres 题材指导 @param play 玩法指导 */
    private record Catalogue(Map<String, Guide> genres, Map<String, Guide> play) {}

    /** 加载随程序发布的指导，不读取世界模板或外部配置。 */
    private static Catalogue load() {
        try (InputStream stream = WorldFocus.class.getResourceAsStream("/prompts/world/guides.json")) {
            return new ObjectMapper().readValue(stream, Catalogue.class);
        } catch (IOException failure) {
            throw new IllegalStateException("无法读取世界创作指导", failure);
        }
    }

    /** 固定已选标识，拒绝越界、重复或跨组引用。
     * @param genres 题材标识
     * @param play 玩法标识
     */
    public WorldFocus {
        genres = checked(genres, CATALOGUE.genres());
        play = checkedPlay(play);
    }

    /** 校验本局选择并固定主次顺序。@param play 本局玩法标识 */
    public static List<String> checkedPlay(List<String> play) {
        return checked(play, CATALOGUE.play());
    }

    /** 验证一组选择。@param ids 标识列表 @param guides 对应的可选项 */
    private static List<String> checked(List<String> ids, Map<String, Guide> guides) {
        if (ids.size() > MAX_PER_GROUP || !guides.keySet().containsAll(ids)
                || ids.stream().distinct().count() != ids.size()) {
            throw new IllegalArgumentException("世界创作指导标识无效");
        }
        return List.copyOf(ids);
    }

    /** 按字段名解析识别结果或存档。@param value 包含两个标识数组的对象 */
    public static WorldFocus parse(JsonNode value) {
        if (!value.isObject() || value.size() != 2) throw new IllegalArgumentException("缺少题材或玩法");
        return new WorldFocus(ids(value.path("genres")), ids(value.path("play")));
    }

    /** 仅接收字符串数组。@param values 一组候选标识 */
    private static List<String> ids(JsonNode values) {
        if (!values.isArray()) throw new IllegalArgumentException("指导标识须为数组");
        List<String> result = new ArrayList<>();
        for (JsonNode value : values) {
            if (!value.isTextual()) throw new IllegalArgumentException("指导标识须为文本");
            result.add(value.textValue());
        }
        return result;
    }

    /** 仅给识别阶段展示目录，避免将无关题材注入后续提示。 */
    public static String choices() {
        StringBuilder text = new StringBuilder();
        CATALOGUE.genres().forEach((id, guide) -> text.append("genres ").append(id).append(" ").append(guide.label()).append('\n'));
        CATALOGUE.play().forEach((id, guide) -> text.append("play ").append(id).append(" ").append(guide.label()).append('\n'));
        return text.toString();
    }

    /** 按主次提供已选题材的文风参考，缺省时只使用通用文风。 */
    public String draftStyle() {
        StringBuilder text = new StringBuilder();
        for (String id : genres) {
            Guide guide = CATALOGUE.genres().get(id);
            if (guide.style() != null && !guide.style().isBlank()) {
                text.append(guide.label()).append("：").append(guide.style()).append('\n');
            }
        }
        return text.toString();
    }

    /** 组合选中的指导。@param gameplay 为真时用于开场与游玩，否则用于生成与验收 */
    public String guidance(boolean gameplay) {
        if (equals(EMPTY)) return "";
        StringBuilder text = new StringBuilder(gameplay
                ? "\n## 本世界的叙事方向\n按主要玩法提供机会，题材决定表现，次要玩法顺势融入。\n"
                : "\n## 题材和玩法参考（只用符合玩家原意的部分，不是必备清单，不据此增加限制）\n");
        for (String id : genres) append(text, "题材", CATALOGUE.genres().get(id), gameplay);
        for (String id : play) append(text, id.equals(play.getFirst()) ? "主要玩法" : "次要玩法", CATALOGUE.play().get(id), gameplay);
        return text.toString();
    }

    /** 追加一个已选择的片段。@param text 目标提示 @param group 维度 @param guide 指导 @param gameplay 是否游玩 */
    private static void append(StringBuilder text, String group, Guide guide, boolean gameplay) {
        text.append(group).append("·").append(guide.label()).append("：")
                .append(gameplay ? guide.scene() : guide.build()).append('\n');
    }
}
