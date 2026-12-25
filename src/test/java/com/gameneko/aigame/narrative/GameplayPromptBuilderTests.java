package com.gameneko.aigame.narrative;

import com.gameneko.aigame.engine.ActionProtocol;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.engine.SupportedAction;
import com.gameneko.aigame.narrative.prompt.PromptText;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 离线验证各阶段实际组装结果和协议边界，不连接模型。 */
class GameplayPromptBuilderTests {
    private final NarrativeSnapshot snapshot = new NarrativeSnapshot(
            new NarrativeSnapshot.WorldView(1, "", "", "", List.of(), List.of(), List.of()), List.of());
    private final NarrativeRequest request = new NarrativeRequest("game", 1, "确认 50% 的数量", "zh-CN", snapshot);

    /** 纠错只追加说明，原输入、动作标识和约定仍来自本次请求。 */
    @Test
    void proposalKeepsIntentAndSelectedEngine() {
        SupportedAction action = new SupportedAction("test_transfer", "转交", List.of(
                new SupportedAction.Parameter("recipientId", "text", "收件人", true)));
        NarrativeRequest current = new NarrativeRequest("game", 1, request.playerInput(), "zh-CN",
                snapshot.withAgreements(List.of("使用昵称")));
        NarrativePrompt prompt = GameplayPromptBuilder.proposal(current, List.of(action), "错误 %s", false);
        String system = prompt.systemInstruction();
        assertEquals(request.playerInput(), prompt.userInput());
        assertSame(current.snapshot(), prompt.snapshot());
        assertFalse(prompt.confirmedOnly());
        assertTrue(prompt.singleAttempt());
        assertTrue(system.contains("test_transfer"));
        assertTrue(system.contains("recipientId(text，必填，收件人)"));
        assertTrue(system.contains(ActionProtocol.instruction()));
        assertTrue(system.contains("错误 %s"));
        assertTrue(system.contains("不得改做其他动作"));
        assertTrue(system.contains("仅咨询"));
        assertTrue(system.contains("agreements"));
        assertFalse(system.contains("开场叙事"));
    }

    /** 开局和纯叙事不引入无关的背包规则或其他引擎动作。 */
    @Test
    void openingUsesItsOwnInputAndRetry() {
        NarrativePrompt opening = GameplayPromptBuilder.proposal(request, List.of(), "格式错误", true);
        assertEquals(PromptText.OPENING_INPUT.text(), opening.userInput());
        String system = opening.systemInstruction();
        assertTrue(system.contains("开场叙事"));
        assertTrue(system.contains("不返回 needs_input"));
        assertTrue(system.contains("当前没有可提交的引擎动作"));
        assertFalse(system.contains(ActionProtocol.instruction()));
        assertFalse(system.contains(PromptText.ITEMS.text()));
        assertFalse(system.contains(PromptText.INTENT.text()));
        assertFalse(system.contains("agreements"));
    }

    /** 结算后的两种重试都只要求描写，不再提供行动或澄清入口。 */
    @Test
    void confirmedRetriesExcludeProposalProtocol() {
        for (boolean opening : List.of(true, false)) {
            NarrativePrompt prompt = GameplayPromptBuilder.confirmed(request, "回复截断", opening);
            String system = prompt.systemInstruction() + NarrativeProviderConfiguration.CONFIRMED_SCHEMA_DESCRIPTION;
            assertTrue(prompt.confirmedOnly());
            assertSame(snapshot, prompt.snapshot());
            assertTrue(system.contains("回复截断"));
            assertTrue(system.contains("不重做结算"));
            assertEquals(opening, system.contains("开场叙事"));
            assertFalse(system.contains("可用行动"));
            assertFalse(system.contains("needs_input"));
            assertFalse(system.contains("engine action"));
            assertFalse(system.contains("%d"));
        }
    }

    /** 用可控回复验证候选长度、数量和世界字段数量在边界上可接受，超限时拒绝。 */
    @Test
    void protocolLimitsMatchSchema() {
        String schema = NarrativeProviderConfiguration.SCHEMA_DESCRIPTION;
        assertTrue(schema.contains("\"disposition\":\"needs_input\""));
        assertTrue(schema.contains("1 to " + NarrativeResponse.MAX_OPTIONS));
        assertTrue(schema.contains("at most " + NarrativeResponse.MAX_UPDATES + " fields"));
        assertTrue(schema.contains("at most " + NarrativeResponse.MAX_OPTION_LENGTH + " characters"));
        String longest = "甲".repeat(NarrativeResponse.MAX_OPTION_LENGTH);
        List<String> options = Collections.nCopies(NarrativeResponse.MAX_OPTIONS, longest);
        Map<String, InitializationValue> updates = new HashMap<>();
        for (int i = 0; i < NarrativeResponse.MAX_UPDATES; i++) updates.put("field" + i, new InitializationValue.Text("值"));
        new NarrativeResponse("正文", null, options, updates).validateProtocol();
        assertThrows(NarrativeProviderException.class, () ->
                new NarrativeResponse("正文", null, List.of(longest + "乙")).validateProtocol());
        assertThrows(NarrativeProviderException.class, () ->
                new NarrativeResponse("正文", null, Collections.nCopies(options.size() + 1, longest)).validateProtocol());
        updates.put("extra", new InitializationValue.Text("值"));
        assertThrows(NarrativeProviderException.class, () ->
                new NarrativeResponse("正文", null, options, updates).validateProtocol());
    }
}
