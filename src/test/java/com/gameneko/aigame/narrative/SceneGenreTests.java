package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.content.WorldFocus;
import com.gameneko.aigame.content.WorldbookDefinition;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 离线验证场景候选提示、完整协议和各叙事阶段，不访问模型。 */
class SceneGenreTests {
    private final NarrativeSnapshot snapshot = new NarrativeSnapshot(
            new NarrativeSnapshot.WorldView(1, "", "", "", List.of(), List.of(), List.of()), List.of());

    /** 构造仅题材不同的快照。
     * @param genres 零至两个真实题材标识
     */
    private NarrativeSnapshot world(String... genres) {
        WorldFocus focus = new WorldFocus(List.of(genres), List.of("daily"));
        return snapshot.withWorldbook(new WorldbookDefinition("test", "1", "测试", "custom", "", "", focus));
    }

    /** 检查题材配置覆盖真实指导目录，且完整目录与所有题材的并集一致。 */
    @Test
    void coversEveryGenreAndScene() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        Set<String> genres = new HashSet<>();
        Set<String> configured = new HashSet<>();
        try (InputStream guides = getClass().getResourceAsStream("/prompts/world/guides.json");
             InputStream mapping = getClass().getResourceAsStream("/scene-genres.json")) {
            mapper.readTree(guides).required("genres").fieldNames().forEachRemaining(genres::add);
            mapper.readTree(mapping).required("genres").fieldNames().forEachRemaining(configured::add);
        }
        assertEquals(genres, configured);
        String all = SceneTypes.prompt(snapshot);
        assertEquals(all, SceneTypes.prompt(world()));
        Set<String> covered = new HashSet<>();
        for (String genre : genres) {
            String prompt = SceneTypes.prompt(world(genre));
            assertTrue(prompt.length() < all.length(), genre);
            assertTrue(prompt.contains("unknown未分类"));
            assertTrue(prompt.contains("cellar地下室"));
            for (String group : prompt.split("\n")) {
                String names = group.substring(group.indexOf('：') + 1);
                assertFalse(names.isBlank());
                covered.addAll(List.of(names.split("、")));
            }
        }
        assertEquals(SceneTypes.LABELS.size(), covered.size());
        SceneTypes.LABELS.forEach((id, label) -> assertTrue(covered.contains(id + label), id));
    }

    /** 双题材并集与题材顺序无关，重访可找回其他题材类型且不泄漏到其他请求。 */
    @Test
    void combinesGenresAndKnownScenesWithoutChangingValidation() throws IOException {
        NarrativeSnapshot fantasy = world("fantasy");
        String first = SceneTypes.prompt(fantasy);
        assertTrue(first.contains("dungeon地城"));
        assertFalse(first.contains("spaceship飞船内部"));
        String both = SceneTypes.prompt(world("fantasy", "scifi"));
        assertEquals(both, SceneTypes.prompt(world("scifi", "fantasy")));
        assertTrue(both.contains("dungeon地城"));
        assertTrue(both.contains("spaceship飞船内部"));
        assertEquals(both.indexOf("forest森林"), both.lastIndexOf("forest森林"));
        NarrativeSnapshot remembered = fantasy.withScenes(Map.of(UUID.randomUUID(),
                new NarrativeSnapshot.SceneHint("遗址", "北岸", "spaceship", "舱门", false)));
        assertTrue(SceneTypes.prompt(remembered).contains("spaceship飞船内部"));
        assertEquals(first, SceneTypes.prompt(fantasy));
        ObjectMapper mapper = new ObjectMapper();
        assertEquals("spaceship", SceneDescription.parse(mapper.readTree(
                "{\"type\":\"spaceship\",\"description\":\"舱门\"}")).type());
        assertEquals("unknown", SceneDescription.parse(mapper.readTree(
                "{\"type\":\"invented_place\",\"description\":\"舱门\"}")).type());
    }

    /** 开场、普通提案、确认描写及纠错使用同一候选生成路径。 */
    @Test
    void filtersAllPromptStages() {
        NarrativeRequest request = new NarrativeRequest("game", 1, "进门", "zh-CN", world("campus"));
        for (boolean opening : List.of(false, true)) {
            for (NarrativePrompt prompt : List.of(
                    GameplayPromptBuilder.proposal(request, List.of(), null, opening),
                    GameplayPromptBuilder.proposal(request, List.of(), "格式错误", opening),
                    GameplayPromptBuilder.confirmed(request, null, opening),
                    GameplayPromptBuilder.confirmed(request, "格式错误", opening))) {
                assertTrue(prompt.systemInstruction().contains("classroom教室"));
                assertFalse(prompt.systemInstruction().contains("spaceship飞船内部"));
                assertFalse(prompt.systemInstruction().contains("dungeon地城"));
            }
        }
    }
}
