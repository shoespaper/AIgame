package com.gameneko.aigame.api;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.content.WorldFocus;
import com.gameneko.aigame.content.WorldbookDefinition;
import org.springframework.web.multipart.MultipartFile;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 世界书交换文件只携带展示信息、题材和正文。
 * @param name 书内名称，可为空
 * @param descriptionHint 完整正文
 * @param genres 依主次排列的题材
 * @param version 内容版本
 */
public record WorldbookFile(String name, String descriptionHint, List<String> genres, String version) {
    public static final int MAX_BYTES = 1024 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final Pattern END = Pattern.compile("(?m)^---(?:\\r?\\n|\\z)");
    private static final Pattern MARKER = Pattern.compile("(?m)^format_version[ \\t]*:");
    private static final Set<String> FIELDS = Set.of("format_version", "version", "name", "genres", "type", "play");

    /** 读取单份 UTF-8 文件，不信任文件中的身份和玩法。
     * @param file 玩家上传的原始文件
     */
    public static WorldbookFile read(MultipartFile file) {
        if (file.getSize() > MAX_BYTES) throw GameRequestException.invalid("世界书文件不能超过 1 MiB。");
        String filename = file.getOriginalFilename();
        if (filename == null || !filename.contains(".")) throw GameRequestException.invalid("请提供文件扩展名。");
        String ext = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        try {
            String raw = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file.getBytes())).toString();
            if (raw.startsWith("\uFEFF")) raw = raw.substring(1);
            return switch (ext) {
                case "json" -> json(JSON.readTree(raw));
                case "md", "markdown" -> markdown(raw);
                case "txt" -> plain(raw);
                default -> throw GameRequestException.invalid("请选择 MD、TXT 或 JSON 文件。");
            };
        } catch (JsonProcessingException e) {
            throw GameRequestException.invalid("JSON 格式错误，请检查语法和重复字段。");
        } catch (IOException e) {
            throw GameRequestException.invalid("无法读取文件，请使用 UTF-8 编码。");
        } catch (YAMLException e) {
            throw GameRequestException.invalid("Markdown 文件头格式错误。");
        }
    }

    /** 保留纯正文的全部空白。@param raw 解码后的全文 */
    private static WorldbookFile plain(String raw) {
        if (raw.isBlank()) throw GameRequestException.invalid("文件没有世界设定正文。");
        return new WorldbookFile("", raw, List.of(), "1.0");
    }

    /** 校验题材数组，禁止导入默认玩法。@param ids 文件中的题材列表 */
    private static List<String> genres(JsonNode ids) {
        if (ids.isMissingNode()) return List.of();
        if (!ids.isArray()) throw GameRequestException.invalid("genres 必须是题材数组。");
        List<String> values = new ArrayList<>();
        for (JsonNode id : ids) {
            if (!id.isTextual()) throw GameRequestException.invalid("题材标识必须是文本。");
            values.add(id.textValue());
        }
        return focus(values).genres();
    }

    /** 校验文件预选或玩家提交的题材。@param values 有序题材标识 */
    public static WorldFocus focus(List<String> values) {
        if (values == null || values.stream().anyMatch(id -> id == null)) throw GameRequestException.invalid("请提交题材列表。");
        try {
            return new WorldFocus(values, List.of());
        } catch (IllegalArgumentException e) {
            throw GameRequestException.invalid("题材须来自目录、不能重复且最多选 " + WorldFocus.MAX_PER_GROUP + " 项。");
        }
    }

    /** 识别交换 JSON 和当前仓储文件。@param root 文档根节点 */
    private static WorldbookFile json(JsonNode root) {
        JsonNode meta = root.path("_meta");
        JsonNode setting = root.path("world_setting");
        JsonNode format = meta.path("format_version");
        if (!meta.isObject() || !setting.path("world_desc_hint").isTextual()
                || (format.isMissingNode() && !meta.hasNonNull("worldbook_id"))) {
            throw GameRequestException.invalid("请选择 AIgame 世界书 JSON，需包含版本和 world_setting.world_desc_hint。");
        }
        if (!format.isMissingNode() && (!format.isInt() || format.intValue() != 1)) {
            throw GameRequestException.invalid("不支持此世界书格式版本。");
        }
        if ((setting.has("focus") && !setting.get("focus").isObject())
                || (setting.has("world_name_hint") && !setting.get("world_name_hint").isTextual())
                || (meta.has("version") && !meta.get("version").isTextual())) {
            throw GameRequestException.invalid("请检查世界名称、内容版本和 focus 字段类型。");
        }
        return new WorldbookFile(setting.path("world_name_hint").asText(""), setting.get("world_desc_hint").textValue(),
                genres(setting.path("focus").path("genres")), meta.path("version").asText("1.0"));
    }

    /** 仅读取无锚点的简单标量，禁止对象构造。
     * @param node YAML 字段节点
     */
    private static String scalar(Node node) {
        if (node.getAnchor() != null || !(node instanceof ScalarNode value)
                || !Set.of(Tag.STR, Tag.INT, Tag.FLOAT).contains(node.getTag())) {
            throw GameRequestException.invalid("文件头只支持简单文本、版本和题材列表。");
        }
        return value.getValue();
    }

    /** 仅识别文首带协议标记的文件头，正文不经过 YAML 解析。
     * @param raw Markdown 原文
     */
    private static WorldbookFile markdown(String raw) {
        if (!raw.startsWith("---\n") && !raw.startsWith("---\r\n")) return plain(raw);
        int start = raw.indexOf('\n') + 1;
        Matcher end = END.matcher(raw);
        boolean closed = end.find(start);
        String header = raw.substring(start, closed ? end.start() : raw.length());
        if (!MARKER.matcher(header).find()) return plain(raw);
        if (!closed) throw GameRequestException.invalid("Markdown 文件头缺少结束行 ---。");
        LoaderOptions options = new LoaderOptions();
        options.setMaxAliasesForCollections(0);
        options.setNestingDepthLimit(4);
        Node root = new Yaml(options).compose(new StringReader(header));
        if (!(root instanceof MappingNode map) || root.getAnchor() != null || !Tag.MAP.equals(root.getTag())) {
            throw GameRequestException.invalid("文件头必须是字段表。");
        }
        ObjectNode fields = JSON.createObjectNode();
        for (NodeTuple pair : map.getValue()) {
            String key = scalar(pair.getKeyNode());
            Node value = pair.getValueNode();
            if (!FIELDS.contains(key) || fields.has(key)) throw GameRequestException.invalid("文件头存在未知或重复字段。");
            if (key.equals("genres") || key.equals("play")) {
                if (!(value instanceof SequenceNode sequence) || !Tag.SEQ.equals(value.getTag()) || value.getAnchor() != null) {
                    throw GameRequestException.invalid("文件头中的题材和玩法必须是列表。");
                }
                fields.putArray(key);
                for (Node item : sequence.getValue()) fields.withArray(key).add(scalar(item));
            } else fields.put(key, scalar(value));
        }
        if (!"1".equals(fields.path("format_version").asText())) throw GameRequestException.invalid("不支持此世界书格式版本。");
        return new WorldbookFile(fields.path("name").asText(""), raw.substring(end.end()),
                genres(fields.path("genres")), fields.path("version").asText("1.0"));
    }

    /** 按白名单生成下载内容，不暴露本地标识、模板或玩法。
     * @param book 已保存的世界书
     * @param format 下载格式
     */
    public static String encode(WorldbookDefinition book, String format) throws JsonProcessingException {
        String body = book.descriptionHint();
        switch (format) {
            case "txt":
                if (body.isBlank()) throw GameRequestException.invalid("正文为空，无法导出 TXT。");
                return body;
            case "md":
                return "---\nformat_version: 1\nversion: " + JSON.writeValueAsString(book.contentVersion())
                        + "\nname: " + JSON.writeValueAsString(book.name())
                        + "\ngenres: " + JSON.writeValueAsString(book.focus().genres()) + "\n---\n" + body;
            case "json":
                ObjectNode root = JSON.createObjectNode();
                root.putObject("_meta").put("format_version", 1).put("version", book.contentVersion());
                ObjectNode setting = root.putObject("world_setting");
                setting.put("world_name_hint", book.name()).put("world_desc_hint", body);
                setting.putObject("focus").set("genres", JSON.valueToTree(book.focus().genres()));
                return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(root);
            default:
                throw GameRequestException.invalid("不支持此导出格式。");
        }
    }
}
