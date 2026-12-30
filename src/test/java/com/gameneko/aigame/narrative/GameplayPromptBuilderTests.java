package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.rulesets.ap.ApTemplateContent;
import com.gameneko.aigame.rulesets.ap.ApTemplatePolicy;
import com.gameneko.aigame.content.WorldFocus;
import com.gameneko.aigame.content.WorldbookDefinition;
import com.gameneko.aigame.engine.ActionProtocol;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.engine.SupportedAction;
import com.gameneko.aigame.narrative.prompt.PromptText;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 离线验证各阶段实际组装结果和协议边界，不连接模型。 */
class GameplayPromptBuilderTests {
    /** 自由展开保留原书，手选只替换本局玩法，开场要求不污染普通输入。 */
    @Test
    void preservesWorldAndUsesPrimaryPlayOnlyForOpeningBrief() {
        WorldFocus defaults = new WorldFocus(List.of("fantasy"), List.of("daily"));
        WorldbookDefinition book = new WorldbookDefinition("test", "1", "测试", "custom", "", "王城", defaults);
        List<String> play = List.of("adventure", "romance");
        WorldbookDefinition local = book.forPlay(play);
        assertEquals(defaults, book.forPlay(List.of()).focus());
        assertEquals(new WorldFocus(defaults.genres(), play), local.focus());
        NarrativeRequest player = new NarrativeRequest("game", 1, "买早餐", "zh-CN", snapshot.withWorldbook(local));
        assertTrue(GameplayPromptBuilder.proposal(player, List.of(), null, true).userInput()
                .endsWith(local.focus().openingDirection()));
        assertTrue(local.focus().openingDirection().contains("主玩法是「冒险、探索」"));
        assertFalse(local.focus().openingDirection().contains("让熟人"));
        assertFalse(defaults.openingDirection().contains("按玩家喜欢的节奏"));
        assertEquals("买早餐", GameplayPromptBuilder.proposal(player, List.of(), null, false).userInput());
        assertThrows(IllegalArgumentException.class, () -> WorldFocus.checkedPlay(List.of("fantasy")));
        assertThrows(IllegalArgumentException.class, () -> WorldFocus.checkedPlay(List.of("daily", "daily")));
        assertThrows(IllegalArgumentException.class, () -> WorldFocus.checkedPlay(List.of("daily", "romance", "adventure")));
    }
    private final NarrativeSnapshot snapshot = new NarrativeSnapshot(
            new NarrativeSnapshot.WorldView(1, "", "", "", List.of(), List.of(), List.of()), List.of());
    private final NarrativeRequest request = new NarrativeRequest("game", 1, "确认 50% 的数量", "zh-CN", snapshot);

    /** 开场、日常提案和结算描写只注入所选片段，约定仍可覆盖默认方向。 */
    @Test
    void keepsSelectedFocusAcrossStages() {
        WorldFocus focus = new WorldFocus(List.of("fantasy", "campus"), List.of("romance"));
        WorldbookDefinition book = new WorldbookDefinition("school", "1", "学校", "custom", "", "魔法学院", focus);
        NarrativeRequest current = new NarrativeRequest("game", 1, "上课", "zh-CN",
                snapshot.withWorldbook(book).withAgreements(List.of("先专心学习")));
        for (boolean opening : List.of(true, false)) {
            for (NarrativePrompt prompt : List.of(GameplayPromptBuilder.proposal(current, List.of(), null, opening),
                    GameplayPromptBuilder.confirmed(current, "描写重试", opening))) {
                String system = prompt.systemInstruction();
                assertTrue(system.contains(focus.guidance(true)));
                assertTrue(system.contains(PromptText.AGREEMENTS.text()));
                assertFalse(system.contains("灾前遗存"));
                assertFalse(system.contains(focus.guidance(false)));
                assertFalse(system.contains(PromptText.WORLD_STYLE.text()));
                assertFalse(system.contains("讲述远方见闻"));
                assertFalse(system.contains("同龄人谈起学校生活"));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> new WorldFocus(List.of("daily"), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new WorldFocus(List.of("fantasy", "fantasy"), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new WorldFocus(List.of("fantasy", "campus", "wuxia"), List.of()));
    }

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

    /** 故意打乱动作顺序，验证引用按标识解析，保留完整的批量参数声明。 */
    @Test
    void sharesDefinitionsOnlyWhenPresent() throws IOException {
        List<SupportedAction> actions = ApTemplateContent.builtIn(new ApTemplatePolicy(new ObjectMapper()).defaults())
                .supportedActions().reversed();
        SupportedAction batch = actions.stream().filter(action -> action.type().equals("offer_quests")).findFirst().orElseThrow();
        String system = GameplayPromptBuilder.proposal(request, actions, null, false).systemInstruction();
        assertTrue(system.contains("参数见 offer_quest"));
        assertEquals(system.indexOf("仅明确约定逾期失效"), system.lastIndexOf("仅明确约定逾期失效"));
        assertTrue(system.contains("仅明确约定逾期失效"));
        assertTrue(batch.parameters().stream().anyMatch(field -> field.name().equals("terms4")));
        String alone = GameplayPromptBuilder.proposal(request, List.of(batch), null, false).systemInstruction();
        assertTrue(alone.contains("terms4(object"));
        assertFalse(alone.contains("参数见 offer_quest"));
        assertFalse(NarrativeProviderConfiguration.SCHEMA_DESCRIPTION.contains("usually two"));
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
        assertFalse(system.contains("背包条目"));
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
