package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.content.WorldbookDefinition;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

/** 游戏、模型和界面共享的固定场景目录。 */
public final class SceneTypes {
    public static final String UNKNOWN = "unknown";
    public static final Map<String, String> LABELS;
    private static final List<Group> GROUPS;
    private static final Candidates CANDIDATES;
    private static final String FULL_PROMPT;

    /** 仅用于缩短模型提示，完整目录仍负责校验和玩家选图。
     * @param common 各题材共享的类型标识
     * @param genres 按世界书题材标识配置的补充类型
     */
    private record Candidates(List<String> common, Map<String, List<String>> genres) {}

    /** 目录分组只用于浏览和提示，匹配使用类型标识。 */
    private record Group(String id, String label, Map<String, String> types) {}

    static {
        Map<String, String> labels = new LinkedHashMap<>();
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream catalog = SceneTypes.class.getResourceAsStream("/scene-types.json");
             InputStream genres = SceneTypes.class.getResourceAsStream("/scene-genres.json")) {
            GROUPS = List.of(mapper.readValue(catalog, Group[].class));
            CANDIDATES = mapper.readValue(genres, Candidates.class);
            for (Group group : GROUPS) {
                group.types().forEach((id, name) -> {
                    if (!WorldbookDefinition.isValidTypeId(id) || labels.putIfAbsent(id, name) != null || name.isBlank()) {
                        throw new IllegalStateException("无效或重复的场景类型 " + id);
                    }
                });
            }
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
        LABELS = Map.copyOf(labels);
        if (!CANDIDATES.common().contains(UNKNOWN)) throw new IllegalStateException("公共场景缺少未分类类型");
        validate("common", CANDIDATES.common());
        CANDIDATES.genres().forEach(SceneTypes::validate);
        FULL_PROMPT = render(LABELS.keySet());
    }

    /** 检查候选引用，避免目录调整后仍向模型发送失效标识。
     * @param genre 题材标识或公共分组名
     * @param ids 该分组引用的场景标识
     */
    private static void validate(String genre, List<String> ids) {
        Set<String> seen = new HashSet<>();
        for (String id : ids) {
            if (!LABELS.containsKey(id) || !seen.add(id)) {
                throw new IllegalStateException("场景候选配置无效或重复 " + genre + "/" + id);
            }
        }
    }

    /** 合并题材与已知画面。没有题材或新题材尚未配置时，保留完整目录。
     * @param snapshot 当前请求使用的权威叙事快照
     */
    static String prompt(NarrativeSnapshot snapshot) {
        if (snapshot.worldbook() == null) return FULL_PROMPT;
        List<String> genres = snapshot.worldbook().focus().genres();
        if (genres.isEmpty() || !CANDIDATES.genres().keySet().containsAll(genres)) return FULL_PROMPT;
        Set<String> ids = new HashSet<>(CANDIDATES.common());
        for (String genre : genres) ids.addAll(CANDIDATES.genres().get(genre));
        for (NarrativeSnapshot.SceneHint scene : snapshot.knownScenes().values()) ids.add(scene.type());
        return render(ids);
    }

    /** 始终按原目录顺序输出已登记类型，省略没有候选的分组。
     * @param ids 本次可展示的场景标识集合
     */
    private static String render(Set<String> ids) {
        StringJoiner lines = new StringJoiner("\n");
        for (Group group : GROUPS) {
            StringJoiner names = new StringJoiner("、");
            group.types().forEach((id, name) -> {
                if (ids.contains(id)) names.add(id + name);
            });
            if (names.length() > 0) lines.add(group.label() + "：" + names);
        }
        return lines.toString();
    }

    /** 禁止实例化静态目录。 */
    private SceneTypes() {}
}
