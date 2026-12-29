package com.gameneko.aigame.narrative;

import com.gameneko.aigame.engine.ActionIntent;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 验证正式正文与待结算意图互斥。 */
class NarrativeBranchTests {
    /** 纯叙事和动作分别遵守正文、选项与场景约束。 */
    @Test
    void requiresExclusiveOutputs() {
        ActionIntent action = new ActionIntent("rest", "", List.of());
        List<String> options = List.of("继续");
        assertDoesNotThrow(() -> new NarrativeResponse(null, action, List.of()).validateProtocol());
        assertDoesNotThrow(() -> new NarrativeResponse("日头升起。", null, options).validateProtocol());
        for (NarrativeResponse bad : List.of(
                new NarrativeResponse(null, null, options),
                new NarrativeResponse(" ", null, options),
                new NarrativeResponse("行动成功", action, options),
                new NarrativeResponse("", action, List.of()),
                new NarrativeResponse(null, action, options),
                new NarrativeResponse(null, action, List.of(), Map.of(), new SceneDescription("town", null, "门", false, false, false)),
                new NarrativeResponse(null, action, List.of(), Map.of(), null, "needs_input"))) {
            assertThrows(NarrativeProviderException.class, bad::validateProtocol);
        }
    }
}
