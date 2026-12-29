package com.gameneko.aigame.narrative;

import com.gameneko.aigame.engine.ActionProtocol;
import com.gameneko.aigame.engine.SupportedAction;
import com.gameneko.aigame.narrative.prompt.PromptText;

import java.util.List;
import java.util.stream.Collectors;

/** 按提案与已结算描写分别组装游玩消息，模型调用与重试仍由服务负责。 */
final class GameplayPromptBuilder {
    /** 只提供无状态组装方法。 */
    private GameplayPromptBuilder() {}

    /** 组装允许提出动作和世界变更的请求。
     * @param request 玩家输入、历史和权威快照
     * @param actions 当前引擎声明的可用动作，可为空
     * @param correction 上次失败的纠正说明，首次为空
     * @param opening 是否正在生成开场
     */
    static NarrativePrompt proposal(NarrativeRequest request, List<SupportedAction> actions, String correction, boolean opening) {
        StringBuilder system = new StringBuilder(PromptText.GM.text().formatted(
                NarrativeResponse.MAX_OPTIONS, NarrativeResponse.MAX_OPTION_LENGTH));
        system.append(renderActions(actions));
        if (actions != null && !actions.isEmpty()) {
            system.append(ActionProtocol.instruction()).append('\n');
            if (!opening) system.append(PromptText.ITEMS.text());
        }
        system.append(presentation(request));
        if (opening) system.append(PromptText.OPENING.text()).append(PromptText.LOCATION.text());
        else system.append(PromptText.INTENT.text());
        if (correction != null) {
            PromptText retry = opening ? PromptText.OPENING_RETRY : PromptText.RETRY;
            system.append(retry.text().formatted(correction));
        }
        String input = opening ? PromptText.OPENING_INPUT.text() : request.playerInput();
        if (opening && request.snapshot().worldbook() != null) {
            input += request.snapshot().worldbook().focus().openingDirection();
        }
        return new NarrativePrompt(system.toString(), input, request.snapshot(), request.locale(), request.history(), true, true);
    }

    /** 只依据已确认事实组装描写请求，不注入可用动作与提案规则。
     * @param request 含已结算快照与事件的请求
     * @param correction 上次描写的失败说明，首次为空
     * @param opening 是否描写开场
     */
    static NarrativePrompt confirmed(NarrativeRequest request, String correction, boolean opening) {
        String intro = opening ? PromptText.OPENING_INTRO.text() + PromptText.OPENING.text() : PromptText.TURN_INTRO.text();
        String system = intro + PromptText.CONFIRMED.text().formatted(
                NarrativeResponse.MAX_OPTIONS, NarrativeResponse.MAX_OPTION_LENGTH) + presentation(request);
        if (correction != null) system += PromptText.CONFIRMED_RETRY.text().formatted(correction);
        return new NarrativePrompt(system, request.playerInput(), request.snapshot(), request.locale(), request.history(), true, true, true);
    }

    /** 组装不同阶段共享的场景、文风和本局偏好说明。
     * @param request 含当前叙事约定的请求
     */
    private static String presentation(NarrativeRequest request) {
        return SceneDescription.instruction(request.snapshot()) + PromptText.STYLE.text()
                + (request.snapshot().worldbook() == null ? "" : request.snapshot().worldbook().focus().guidance(true))
                + (request.snapshot().agreements().isEmpty() ? "" : PromptText.AGREEMENTS.text());
    }

    /** 将引擎动作清单渲染为提示词里的「可用行动」清单；纯叙事世界为空清单。
     * @param engineActions 引擎动作清单，可为空
     */
    private static String renderActions(List<SupportedAction> engineActions) {
        if (engineActions == null || engineActions.isEmpty()) {
            return "\n## 可用行动\n（当前没有可提交的引擎动作；action 一律返回 null。）\n";
        }
        StringBuilder builder = new StringBuilder("\n## 可用行动\n");
        for (SupportedAction action : engineActions) {
            builder.append("- ").append(action.type()).append("：").append(action.description());
            if (action.parameters().isEmpty()) {
                builder.append(" 参数：无");
            } else {
                builder.append(" 参数：");
                builder.append(action.parameters().stream()
                        .map(parameter -> parameter.name() + "(" + parameter.valueType()
                                + (parameter.required() ? "，必填" : "，可选") + "，" + parameter.description() + ")")
                        .collect(Collectors.joining("、")));
            }
            builder.append('\n');
        }
        return builder.toString();
    }
}
