package com.gameneko.aigame.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.GameplayHistory.Exchange;
import com.gameneko.aigame.application.port.GameRepository.History;
import com.gameneko.aigame.application.port.GameRepository.Narration;
import com.gameneko.aigame.application.port.GameRepository.RewindReceipt;
import com.gameneko.aigame.application.port.GameRepository.TurnEntry;
import com.gameneko.aigame.application.port.GameRepository.TurnInput;
import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.narrative.NarrativeRequest.ConversationMessage;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 离线检查叙事历史的分支、预算与序列化，不调用模型。 */
class GameplayHistoryTests {
    /** 开场独立保留，超过窗口时按完整回合淘汰，建议只保留最后一组。 */
    @Test
    void keepsOpeningAndWholeTurns() {
        Narration opening = new Narration("初见", List.of("出发"), false);
        List<TurnEntry> turns = IntStream.rangeClosed(1, 41).mapToObj(i -> turn(i, "答" + i)).toList();
        List<ConversationMessage> messages = GameplayHistory.messages(new History(opening, turns, null),
                List.of(new ConversationMessage("gm", "客户端副本")), List.of(), GameplayHistory.DEFAULT_TEXT_CHARS);
        assertEquals(81, messages.size());
        assertTrue(messages.getFirst().opening());
        assertTrue(messages.getFirst().options().isEmpty());
        assertEquals("问2", messages.get(1).text());
        assertEquals("答41", messages.getLast().text());
        assertEquals(1, messages.stream().filter(m -> !m.options().isEmpty()).count());
    }

    /** 长正文仍按整轮保留，只有最近一条回复的选项占预算。 */
    @Test
    void accountsOnlyForCurrentOptions() {
        String text = "文".repeat(5900);
        History history = new History(null, List.of(turn(1, text), turn(2, text), turn(3, text), turn(4, text)), null);
        int exact = 4 * (text.length() + "问1".length()) + "继续".length();
        assertEquals(8, GameplayHistory.messages(history, null, List.of(), GameplayHistory.DEFAULT_TEXT_CHARS).size());
        assertEquals(8, GameplayHistory.messages(history, null, List.of(), exact).size());
        assertEquals(6, GameplayHistory.messages(history, null, List.of(), exact - 1).size());
    }

    /** 同修订咨询优先，长回复整轮裁剪，回溯后不读客户端未来消息。 */
    @Test
    void trimsByTextAndHonorsBranch() {
        String longReply = "文".repeat(5900);
        Exchange pending = new Exchange("怎么选", longReply, List.of("回去"));
        History history = new History(null, List.of(turn(1, longReply), turn(2, longReply)), null);
        List<ConversationMessage> messages = GameplayHistory.messages(history, null, List.of(pending), 16_000);
        assertEquals(4, messages.size());
        assertEquals("问2", messages.getFirst().text());
        assertEquals(List.of("回去"), messages.getLast().options());
        History rewind = new History(null, List.of(), new RewindReceipt(UUID.randomUUID(), 3, ""));
        assertTrue(GameplayHistory.messages(rewind, messages, List.of(), 16_000).isEmpty());
    }

    /** 只投影回执对应的确认结果，历史附加字段不能通过私聊反序列化伪造。 */
    @Test
    void exposesOnlyServerBackground() throws Exception {
        ConfirmedEvent event = new ConfirmedEvent("sample", "change", "已交付", 1);
        TurnEntry entry = new TurnEntry(new TurnInput(UUID.randomUUID(), "交付", true), 2,
                Narration.receipt(List.of("回执"), null), List.of(event), List.of());
        List<ConversationMessage> messages = GameplayHistory.messages(
                new History(null, List.of(entry), null), null, List.of(), GameplayHistory.DEFAULT_TEXT_CHARS);
        assertEquals(1, messages.size());
        ObjectMapper mapper = new ObjectMapper();
        JsonNode json = mapper.valueToTree(messages.getFirst());
        assertEquals("已交付", json.path("outcomes").path(0).asText());
        assertFalse(json.has("options"));
        assertEquals(new ConversationMessage("player", "交付"), mapper.treeToValue(json, ConversationMessage.class));
    }

    /** 构造带一条建议的纯叙事回合。
     * @param revision 本轮修订号
     * @param text 本轮 GM 正文
     */
    private static TurnEntry turn(int revision, String text) {
        return new TurnEntry(new TurnInput(UUID.randomUUID(), "问" + revision, true), revision,
                new Narration(text, List.of("继续"), false), List.of(), List.of());
    }
}
