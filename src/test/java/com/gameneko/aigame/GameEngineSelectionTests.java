package com.gameneko.aigame;

import com.gameneko.aigame.rulesets.ap.ApItem;
import com.gameneko.aigame.application.GameInstanceService;
import com.gameneko.aigame.application.InitializeWorldRequest;
import com.gameneko.aigame.application.WorldInitializationService;
import com.gameneko.aigame.content.ClasspathContentCatalog;
import com.gameneko.aigame.content.WorldbookDefinition;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.EngineResolution.TimeAdvance;
import com.gameneko.aigame.engine.CharacterProfile;
import com.gameneko.aigame.infrastructure.ClasspathGameEngineFactory;
import com.gameneko.aigame.persistence.FileTemplateRepository;
import com.gameneko.aigame.persistence.FileWorldbookRepository;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.rulesets.ap.ApGameEngineRuntime;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/** 验证引擎选择及 AP 初始化和动作结算的接入行为。 */
class GameEngineSelectionTests {
    /** 验证无模板的世界可使用 AP 默认难度创建角色并推进一天。
     * @param directory 用于保存测试世界书和模板的临时目录
     */
    @Test
    void apUsesEngineDefaultsWithoutWorldTemplate(@TempDir Path directory) {
        ObjectMapper mapper = new ObjectMapper();
        FileWorldbookRepository worldbooks = new FileWorldbookRepository(mapper, directory.resolve("worldbooks"));
        worldbooks.save(new WorldbookDefinition("custom", "1.0", "艾欧尼亚", "fantasy", "",
                "balanced", "", List.of(), List.of(), List.of(), Map.of()));
        ClasspathContentCatalog catalog = new ClasspathContentCatalog(mapper, new DefaultResourceLoader(),
                worldbooks, new FileTemplateRepository(mapper, directory.resolve("templates")));
        ClasspathGameEngineFactory engines = new ClasspathGameEngineFactory();
        GameInstanceService service = new GameInstanceService(new WorldInitializationService(catalog), catalog, engines);
        ApGameEngineRuntime runtime = new ApGameEngineRuntime();

        assertEquals("冒险", runtime.initializationSchema().fields().getLast().optionLabels().get("adventure"));
        GameInstance<?> game = service.initializeWithDefaults("ap-custom", InitializeWorldRequest.defaults("custom"), "ap");
        ApRulesetRuntime.ApState state = assertInstanceOf(ApRulesetRuntime.ApState.class, game.rulesetState());

        assertEquals("adventure", state.difficulty());
        assertEquals(List.of(15L, 2L, 2L), List.of(state.player().inventory().copper(), state.player().inventory().foodCount(), state.inventory().stream().filter(item -> item.effects().requiresMissingHp()).mapToLong(ApItem::count).sum()));
        assertEquals(TimeAdvance.NEXT_DAY, runtime.resolve(state, new ActionIntent("advance_day", "", List.of())).timeAdvance());
    }

    @Test
    void noEngineCreatesNarrativeOnlyGame() {
        var catalog = new ClasspathContentCatalog(new ObjectMapper(), new DefaultResourceLoader());
        var service = new GameInstanceService(new WorldInitializationService(catalog), catalog, new ClasspathGameEngineFactory());
        var game = service.initialize("story", InitializeWorldRequest.defaults("isekai_grey"), null, Map.of(
                "characterName", new InitializationValue.Text("旅人"),
                "age", new InitializationValue.IntegerNumber(16),
                "gender", new InitializationValue.Text("未定")));
        assertNull(game.rulesetId());
        assertNull(game.rulesetState());
    }

    @Test
    void apIsSelectedThroughEngineBoundary() {
        var catalog = new ClasspathContentCatalog(new ObjectMapper(), new DefaultResourceLoader());
        var service = new GameInstanceService(new WorldInitializationService(catalog), catalog, new ClasspathGameEngineFactory());
        var game = service.initialize("ap", InitializeWorldRequest.defaults("isekai_grey"), "ap", Map.of(
                "characterName", new InitializationValue.Text("旅人"),
                "age", new InitializationValue.IntegerNumber(16),
                "gender", new InitializationValue.Text("未定"),
                "archetype", new InitializationValue.Text("swordsman"),
                "difficulty", new InitializationValue.Text("adventure")));
        assertInstanceOf(ApRulesetRuntime.ApState.class, game.rulesetState());
    }

    @Test
    void apAdapterUsesCommonCharacterProfile() {
        ApGameEngineRuntime runtime = new ApGameEngineRuntime();
        var state = runtime.initialize(new CharacterProfile("测试角色", 20, "未定", ""), Map.of(
                "archetype", new InitializationValue.Text("swordsman"),
                "difficulty", new InitializationValue.Text("adventure")));
        assertEquals("测试角色", state.characterName());
    }

    @Test
    void apAdapterValidatesAndResolvesGenericIntent() {
        ApGameEngineRuntime runtime = new ApGameEngineRuntime();
        var state = runtime.initialize(new CharacterProfile("测试角色", 20, "未定", ""), Map.of(
                "archetype", new InitializationValue.Text("swordsman"),
                "difficulty", new InitializationValue.Text("adventure")));
        var intent = new ActionIntent("rest", "", List.of());
        var resolution = runtime.resolve(state, intent);
        assertEquals("rest", resolution.events().getFirst().type());
    }
}
