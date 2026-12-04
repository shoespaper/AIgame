package com.gameneko.aigame.narrative;

import java.util.List;

/** 提供器无关的叙事提示，明确区分确认事实、玩家输入与历史对话。 */
public record NarrativePrompt(String systemInstruction, String userInput,
                              NarrativeSnapshot snapshot, String locale,
                              List<NarrativeRequest.ConversationMessage> history, boolean repairOutput,
                              boolean singleAttempt, boolean confirmedOnly) {
    /** 兼容不带对话历史的提示构造。 */
    /** @param systemInstruction 系统叙事指令 @param userInput 玩家本轮输入 */
    /** @param snapshot 服务端确认的当前状态快照 @param locale 叙事语言标识 */
    public NarrativePrompt(String systemInstruction, String userInput, NarrativeSnapshot snapshot, String locale) {
        this(systemInstruction, userInput, snapshot, locale, List.of());
    }

    /** 构造无需格式纠错的提示。
     * @param systemInstruction 系统叙事指令
     * @param userInput 玩家本轮输入
     * @param snapshot 服务端确认的当前状态快照
     * @param locale 叙事语言标识
     * @param history 仅供参考的近期对话
     */
    public NarrativePrompt(String systemInstruction, String userInput, NarrativeSnapshot snapshot, String locale,
                           List<NarrativeRequest.ConversationMessage> history) {
        this(systemInstruction, userInput, snapshot, locale, history, false, false);
    }

    /** 创建由提供器管理重试的既有叙事提示。
     * @param systemInstruction 系统叙事指令
     * @param userInput 玩家本轮输入
     * @param snapshot 已确认状态快照
     * @param locale 叙事语言标识
     * @param history 仅供参考的近期对话
     * @param repairOutput 是否允许提供器纠错
     */
    public NarrativePrompt(String systemInstruction, String userInput, NarrativeSnapshot snapshot, String locale,
                           List<NarrativeRequest.ConversationMessage> history, boolean repairOutput) {
        this(systemInstruction, userInput, snapshot, locale, history, repairOutput, false);
    }

    /** 构造可以提出动作和世界更新的叙事提示。
     * @param systemInstruction 系统叙事指令
     * @param userInput 玩家本轮输入
     * @param snapshot 服务端确认的当前状态快照
     * @param locale 叙事语言标识
     * @param history 仅供参考的近期对话
     * @param repairOutput 是否按游玩协议校验输出
     * @param singleAttempt 是否由调用方管理重试预算
     */
    public NarrativePrompt(String systemInstruction, String userInput, NarrativeSnapshot snapshot, String locale,
                           List<NarrativeRequest.ConversationMessage> history, boolean repairOutput, boolean singleAttempt) {
        this(systemInstruction, userInput, snapshot, locale, history, repairOutput, singleAttempt, false);
    }

    /** 规范化提示字段并复制只读对话历史。
     * @param systemInstruction 系统叙事指令
     * @param userInput 玩家本轮输入
     * @param snapshot 服务端确认的当前状态快照
     * @param locale 叙事语言标识
     * @param history 仅供参考的近期对话
     * @param repairOutput 是否按游玩协议校验输出，单次模式由业务流程负责纠错
     * @param singleAttempt 是否由调用方管理预算，禁止提供器内部再调用模型
     * @param confirmedOnly 是否只描写已结算结果，禁止提交动作和世界更新
     */
    public NarrativePrompt {
        systemInstruction = systemInstruction == null ? "" : systemInstruction;
        userInput = userInput == null ? "" : userInput;
        if (snapshot == null) throw new IllegalArgumentException("Narrative prompt snapshot is required");
        locale = locale == null || locale.isBlank() ? "zh-CN" : locale;
        history = history == null ? List.of() : List.copyOf(history);
    }
}
