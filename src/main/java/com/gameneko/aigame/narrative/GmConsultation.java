package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.JsonNode;
import com.gameneko.aigame.application.port.ModelJsonProvider;
import com.gameneko.aigame.logging.DiagnosticLog;
import com.gameneko.aigame.narrative.prompt.CorrectionHints;
import com.gameneko.aigame.narrative.prompt.PromptText;
import org.springframework.stereotype.Service;

import java.util.Set;

/** 独立的剧情外问答协议，只产生解释或一项供玩家预览的建议。 */
@Service
public final class GmConsultation {
    public static final int MAX_QUESTION = 2000;
    public static final int MAX_ANSWER = 1600;
    public static final int MAX_RULE = 160;
    public static final int MAX_MESSAGES = 12;
    public static final int MAX_RULES = 8;
    private static final String OPERATION = "gm_consultation";
    private static final Set<String> FIELDS = Set.of("answer", "kind", "original", "replacement", "source");
    private static final String SYSTEM = PromptText.CONSULTATION.text().formatted(MAX_ANSWER, NarrativeResponse.MAX_NARRATION_LENGTH, MAX_RULE, NarrativeResponse.MAX_OPTION_LENGTH);
    private final ModelJsonProvider model;

    /** 装配共用模型调用端口。@param model 现有结构化模型连接 */
    public GmConsultation(ModelJsonProvider model) { this.model = model; }

    /** 问答解析结果。@param answer 回复 @param kind 建议种类 @param original 原片段
     * @param replacement 修改片段或约定 @param source 可选的约定出处 */
    public record Reply(String answer, String kind, String original, String replacement, String source) {}

    /** 仅对协议失败纠正一次，两次使用相同问题和证据。
     * @param input 已序列化的可见事实、引用与当前提问
     * @param narration 服务端引用的完整正文
     */
    public Reply ask(String input, String narration) {
        String instruction = SYSTEM;
        for (int attempt = 1; ; attempt++) {
            try {
                Reply reply = parse(model.completeJsonOnce(OPERATION, instruction, input), narration);
                DiagnosticLog.modelValidation(OPERATION, "valid", "accepted", "kind", null, null);
                return reply;
            } catch (NarrativeProviderException error) {
                if ("invalid_model_output".equals(error.reasonCode())) {
                    DiagnosticLog.modelValidation(OPERATION, "invalid", error.reasonCode(), "reply", null, null);
                }
                if (attempt >= 2 || !error.canRegenerate() || error.retryable()) throw error;
                instruction = SYSTEM + "\n上次格式错误：" + ("invalid_model_output".equals(error.reasonCode())
                        ? error.getMessage() : error.regenerationHint())
                        + CorrectionHints.CONSULTATION;
            }
        }
    }

    /** 校验封闭字段集和各建议的适用字段。@param value 模型输出 @param text 引用原文 */
    private Reply parse(JsonNode value, String text) {
        if (value == null || !value.isObject()) throw invalid("必须返回对象");
        value.properties().forEach(field -> {
            if (!FIELDS.contains(field.getKey()) || !field.getValue().isTextual()) throw invalid("字段未知或类型错误");
        });
        String answer = value.path("answer").asText("").strip();
        String kind = value.path("kind").asText("");
        String original = value.path("original").asText("");
        String replacement = value.path("replacement").asText("");
        String source = value.path("source").asText("");
        if (answer.isEmpty() || answer.length() > MAX_ANSWER) throw invalid("答复长度无效");
        switch (kind) {
            case "ANSWER", "REPAIR" -> {
                if (!original.isEmpty() || !replacement.isEmpty() || !source.isEmpty()) throw invalid("解释不能带修改");
            }
            case "OPTION" -> {
                if (original.isBlank() || replacement.isBlank() || original.equals(replacement)
                        || !source.isEmpty() || replacement.length() > NarrativeResponse.MAX_OPTION_LENGTH) {
                    throw invalid("需要原选项及符合长度的替换选项");
                }
            }
            case "TEXT" -> {
                if (original.isBlank() || replacement.isBlank() || original.equals(replacement) || !source.isEmpty()
                        || !text.contains(original) || text.indexOf(original) != text.lastIndexOf(original)
                        || text.length() - original.length() + replacement.length() > NarrativeResponse.MAX_NARRATION_LENGTH) {
                    throw invalid("需要唯一的原文片段和有效替换内容");
                }
            }
            case "RULE" -> {
                if (!original.isEmpty() || replacement.isBlank() || replacement.length() > MAX_RULE
                        || !text.contains(source)) throw invalid("约定长度或出处无效");
            }
            default -> throw invalid("未知建议类型");
        }
        return new Reply(answer, kind, original, replacement, source);
    }

    /** 构造不含原始回复的协议错误。@param reason 失败说明 */
    private NarrativeProviderException invalid(String reason) {
        return NarrativeProviderException.invalidOutput(reason, null);
    }
}
