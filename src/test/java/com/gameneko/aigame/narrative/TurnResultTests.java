package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.WorldInitializationService;
import com.gameneko.aigame.content.ClasspathContentCatalog;
import com.gameneko.aigame.engine.ActionProtocol;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.engine.WorldState;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 验证本轮结果上下文仅反映实际世界变化和有界业务事实。 */
class TurnResultTests {
    /** 归档修订不代表玩法变化，空事件不是一个缺失回执异常。 */
    @Test
    void ignoresArchiveRevisionAndKeepsEmptyResultValid() {
        WorldState before = world();
        TurnResult result = TurnResult.from(before, before.withRevision(1), false);
        assertEquals("none", result.ruleResult());
        assertTrue(result.worldChanges().isEmpty());
        assertTrue(result.receiptLines(List.of()).isEmpty());
    }

    /** 实际地点变化进入上下文，来源不依赖未接受的模型更新。 */
    @Test
    void carriesActualWorldChangesWithoutEngineEvents() {
        WorldState before = world();
        WorldState after = before.applyWorldUpdates(Map.of("location", new InitializationValue.Text("镇东木桥")));
        TurnResult result = TurnResult.from(before, after, false);
        assertEquals("none", result.ruleResult());
        assertTrue(result.worldChanges().stream().anyMatch(change -> change.field().equals("location") && change.after().equals("镇东木桥")));
        assertTrue(result.receiptLines(List.of()).stream().anyMatch(line -> line.contains("镇东木桥")));
    }

    /** 长世界描述与拒绝说明生成有界摘要，不拒绝原本合法的状态。 */
    @Test
    void boundsLongSummariesAndRejectsUndefinedCategories() throws Exception {
        String longText = "字".repeat(ActionProtocol.MAX_TEXT + 50);
        TurnResult.WorldChange change = new TurnResult.WorldChange("description", "", longText);
        assertEquals(ActionProtocol.MAX_TEXT, change.after().length());
        assertTrue(change.after().endsWith("…"));
        TurnResult.Rejection rejection = new TurnResult.Rejection("use_item", "x".repeat(ActionProtocol.MAX_TARGET + 5), "ENGINE_ACTION_REJECTED", longText);
        assertEquals(ActionProtocol.MAX_TARGET, rejection.target().length());
        assertEquals(ActionProtocol.MAX_TEXT, rejection.explanation().length());
        TurnResult result = TurnResult.from(world(), world(), true).withRejection(rejection);
        assertEquals(result, new ObjectMapper().readValue(new ObjectMapper().writeValueAsString(result), TurnResult.class));
        assertThrows(IllegalArgumentException.class, () -> new TurnResult("unexplained", List.of(), null));
        assertThrows(IllegalArgumentException.class, () -> new TurnResult("none", Collections.nCopies(ActionProtocol.MAX_FIELDS + 1, change), null));
    }

    /** 创建引擎无关的基础世界，不读取用户存档或调用模型。 */
    private WorldState world() {
        return new WorldInitializationService(new ClasspathContentCatalog(new ObjectMapper(), new DefaultResourceLoader())).initialize("cinder_continent");
    }
}
