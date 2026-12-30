package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.gameneko.aigame.application.GameRequestException;

import java.util.List;

/** 玩家叙事请求；快照由服务端创建，对话文本仅作为叙事上下文。 */
public record NarrativeRequest(String gameId, long expectedRevision, String playerInput,
                               String locale, NarrativeSnapshot snapshot, List<ConversationMessage> history) {
    /** 兼容不带对话历史的调用。 */
    /** @param gameId 游戏标识 @param expectedRevision 客户端观察到的修订号 @param playerInput 玩家本轮输入 */
    /** @param locale 叙事语言标识 @param snapshot 服务端构建的权威快照 */
    public NarrativeRequest(String gameId, long expectedRevision, String playerInput, String locale, NarrativeSnapshot snapshot) {
        this(gameId, expectedRevision, playerInput, locale, snapshot, List.of());
    }

    /** 规范化玩家输入和语言，并限制叙事请求大小。
     * @param gameId 游戏存档标识
     * @param expectedRevision 客户端提交的修订号
     * @param playerInput 可空的玩家本轮输入
     * @param locale 可空的叙事语言标识
     * @param snapshot 服务端构造的权威快照
     * @param history 可空的近期对话上下文
     */
    public NarrativeRequest {
        if (gameId == null || gameId.isBlank()) throw new IllegalArgumentException("Game id is required");
        playerInput = playerInput == null ? "" : playerInput.trim();
        if (playerInput.length() > 2000) throw GameRequestException.invalid("Player narrative input is too long");
        locale = locale == null || locale.isBlank() ? "zh-CN" : locale.trim();
        if (locale.length() > 32) throw GameRequestException.invalid("Narrative locale is invalid");
        if (snapshot == null) throw new IllegalArgumentException("Narrative snapshot is required");
        history = history == null ? List.of() : List.copyOf(history);
    }

    /** 一条历史消息。仅服务端提供游玩背景，私聊和世界草案仍只接收角色与正文。
     * @param role 对话角色 player 或 gm
     * @param text 原始输入或正文
     * @param opening 是否为本分支开场
     * @param options 当时的文本建议，非建议消息为空
     * @param outcomes 此次输入对应的历史结算摘录，不能视为当前状态
     */
    @JsonIgnoreProperties(value = {"opening", "options", "outcomes"}, allowGetters = true)
    public record ConversationMessage(String role, String text,
                                      @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean opening,
                                      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> options,
                                      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> outcomes) {
        /** 固定可选的展示信息。 */
        public ConversationMessage {
            options = options == null ? List.of() : List.copyOf(options);
            outcomes = outcomes == null ? List.of() : List.copyOf(outcomes);
        }

        /** 创建普通对话。
         * @param role 对话角色
         * @param text 对话正文
         */
        public ConversationMessage(String role, String text) {
            this(role, text, false, List.of(), List.of());
        }
    }
}
