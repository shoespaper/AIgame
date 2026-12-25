package com.gameneko.aigame.narrative;

import com.gameneko.aigame.application.port.NarrativeProvider;
import com.gameneko.aigame.engine.SupportedAction;
import com.gameneko.aigame.logging.DiagnosticLog;
import org.springframework.stereotype.Service;

import java.util.List;

/** 面向应用层的叙事服务，只接纳经结构校验的叙事结果，以有限类型声明世界字段变化。 */
@Service
public final class DefaultNarrationService implements NarrationService {
    private final NarrativeProvider provider;

    /**
     * 创建叙事服务并注入模型或本地叙事提供器。
     * @param provider 负责生成叙事结构的提供器
     */
    public DefaultNarrationService(NarrativeProvider provider) {
        this.provider = provider;
    }

    /** 在回合预算内生成一次完整答复，纠正说明不改变玩家原文。
     * @param request 玩家本轮输入与确认快照
     * @param engineActions 引擎支持的动作
     * @param correction 上次失败的安全纠正指令，可为空
     */
    @Override
    public NarrativeResponse proposeOnce(NarrativeRequest request, List<SupportedAction> engineActions, String correction) {
        return proposeOnce(request, engineActions, correction, false);
    }

    /** 在开局预算内生成一次开场提案。
     * @param request 包含已确认快照的开局叙事请求
     * @param engineActions 当前引擎可执行的动作清单
     * @param correction 上一次失败的纠正指令，可为空
     */
    @Override
    public NarrativeResponse proposeOpeningOnce(NarrativeRequest request, List<SupportedAction> engineActions, String correction) {
        return proposeOnce(request, engineActions, correction, true);
    }

    /** 生成一次提案并校验回复格式。
     * @param request 玩家输入与权威快照
     * @param engineActions 引擎支持的动作
     * @param correction 上一次失败的纠正指令，可为空
     * @param opening 是否使用开场提案指令
     */
    private NarrativeResponse proposeOnce(NarrativeRequest request, List<SupportedAction> engineActions,
                                          String correction, boolean opening) {
        NarrativeResponse response = provider.respond(GameplayPromptBuilder.proposal(request, engineActions, correction, opening));
        validate(response);
        return response;
    }

    /** 在统一预算中尝试描写一次。
     * @param request 结算后的权威快照及玩家上下文
     * @param correction 上一次描写失败的纠正指令，可为空
     */
    @Override
    public NarrativeResponse describeConfirmedTurnOnce(NarrativeRequest request, String correction) {
        return describe(request, false, correction);
    }

    /** 从同一份已确认的开局状态写出完整第一幕。
     * @param request 包含已结算的开局快照和确认事件
     * @param correction 上一次描写失败的纠正指令，可为空
     */
    @Override
    public NarrativeResponse describeConfirmedOpeningOnce(NarrativeRequest request, String correction) {
        return describe(request, true, correction);
    }

    /** 描写已确认结果并验证模型没有再次提出变更。
     * @param request 已结算的回合快照
     * @param opening 是否描写玩家读到的第一幕
     * @param correction 上一次描写失败的纠正指令，可为空
     */
    private NarrativeResponse describe(NarrativeRequest request, boolean opening, String correction) {
        NarrativeResponse response = provider.respond(GameplayPromptBuilder.confirmed(request, correction, opening));
        validate(response);
        if (response.needsInput() || response.action() != null || !response.updates().isEmpty()) {
            String field = response.action() != null ? "action" : "updates";
            DiagnosticLog.modelValidation("confirmed_narration", "invalid", "confirmed_narration_contains_changes",
                    field, null, null);
            throw NarrativeProviderException.invalidOutput("结算叙事只能描写已确认结果", null);
        }
        return response;
    }

    /**
     * 检查模型响应的结构和协议字段边界。
     * @param response 待验证的模型叙事响应
     */
    private static void validate(NarrativeResponse response) {
        if (response == null) throw NarrativeProviderException.invalidOutput("叙事响应不能为空", null);
        response.validateProtocol();
    }
}
