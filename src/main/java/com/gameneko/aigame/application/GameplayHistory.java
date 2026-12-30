package com.gameneko.aigame.application;

import com.gameneko.aigame.application.port.GameRepository.History;
import com.gameneko.aigame.application.port.GameRepository.Narration;
import com.gameneko.aigame.application.port.GameRepository.TurnEntry;
import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.engine.WorldEvent;
import com.gameneko.aigame.narrative.NarrativeRequest.ConversationMessage;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.stream.Stream;

/** 按时间倒序选择可容纳的完整回合，按原顺序交给提案和描写。开场单独保留一次。 */
final class GameplayHistory {
    private static final int MAX_TURNS = 40;
    static final int DEFAULT_TEXT_CHARS = 24_000;
    private static final int MAX_OUTCOME_CHARS = 1_600;

    /** 仅提供无状态的历史投影。 */
    private GameplayHistory() {}

    /** 未推进修订号的完整问答，避免裁剪出半次咨询。
     * @param question 玩家问题
     * @param answer 本次答复
     * @param options 答复给出的建议
     */
    record Exchange(String question, String answer, List<String> options) {}

    /** 从本分支投影剧情背景。字符预算只计算文本，不等同于模型的 token 上限。
     * @param history 当前修订对应的开场和有效回合
     * @param supplied 无开场且未回溯时可使用的客户端背景，可空
     * @param pending 同修订下成对保存的咨询或澄清问答
     * @param textBudget 近期完整回合共享的字符预算，不含开场
     */
    static List<ConversationMessage> messages(History history, List<ConversationMessage> supplied,
                                              List<Exchange> pending, int textBudget) {
        Deque<ConversationMessage> window = new ArrayDeque<>();
        int remaining = textBudget;
        int count = 0;
        int outcomeBudget = MAX_OUTCOME_CHARS;
        int turns = history.turns().size();
        int questions = pending.size();
        for (int i = turns + questions - 1; i >= 0 && count < MAX_TURNS; i--) {
            ConversationMessage input;
            ConversationMessage reply;
            if (i >= turns) {
                Exchange exchange = pending.get(i - turns);
                input = new ConversationMessage("player", exchange.question());
                reply = new ConversationMessage("gm", exchange.answer(), false,
                        count == 0 ? exchange.options() : List.of(), List.of());
            } else {
                TurnEntry turn = history.turns().get(i);
                List<String> outcomes = outcomes(turn, outcomeBudget);
                outcomeBudget -= length(outcomes);
                input = new ConversationMessage("player", turn.input().text(), false, List.of(), outcomes);
                Narration display = turn.display();
                reply = display.receiptOnly() ? null : new ConversationMessage("gm", display.narration(),
                        false, count == 0 ? display.options() : List.of(), List.of());
            }
            int cost = input.text().length() + length(input.outcomes());
            if (reply != null) cost += reply.text().length() + length(reply.options());
            if (cost > remaining) break;
            remaining -= cost;
            if (reply != null) window.addFirst(reply);
            window.addFirst(input);
            count++;
        }
        Narration opening = history.opening();
        if (opening != null && !opening.receiptOnly()) {
            window.addFirst(new ConversationMessage("gm", opening.narration(), true,
                    turns + questions == 0 ? opening.options() : List.of(), List.of()));
        } else if (opening == null && history.lastRewind() == null && supplied != null && count == turns + questions) {
            for (ConversationMessage message : supplied.reversed()) {
                if (message.text().length() > remaining) break;
                remaining -= message.text().length();
                window.addFirst(new ConversationMessage(message.role(), message.text()));
            }
        }
        return List.copyOf(window);
    }

    /** 只取玩家可见的完整结果描述，不截断数值或附带引擎内部字段。
     * @param turn 已保存回合
     * @param budget 剩余摘录字符数
     */
    private static List<String> outcomes(TurnEntry turn, int budget) {
        if (budget == 0 || (turn.events().isEmpty() && turn.worldEvents().isEmpty())) return List.of();
        List<String> lines = Stream.concat(turn.events().stream().map(ConfirmedEvent::description),
                        turn.worldEvents().stream().map(WorldEvent::description))
                .filter(line -> line != null && !line.isBlank()).toList();
        return length(lines) <= budget ? lines : List.of();
    }

    /** 计算一组文本的总长度。
     * @param lines 非空文本列表，允许没有条目
     */
    private static int length(List<String> lines) {
        return lines.stream().mapToInt(String::length).sum();
    }
}
