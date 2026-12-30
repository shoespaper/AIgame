package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.port.ModelJsonProvider;
import com.gameneko.aigame.content.WorldbookDefinition;
import com.gameneko.aigame.content.WorldFocus;
import com.gameneko.aigame.logging.DiagnosticLog;
import com.gameneko.aigame.narrative.NarrativeRequest.ConversationMessage;
import com.gameneko.aigame.narrative.prompt.CorrectionHints;
import com.gameneko.aigame.narrative.prompt.PromptText;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 封装世界草案的模型提示、输出校验和协议诊断。 */
@Component
public final class WorldDraftModel {
    private static final int MAX_NAME = 200;
    private static final int MAX_DRAFT_CHARACTERS = 4096;
    private static final String GENERATION_STAGE = "world_draft_generation";
    private static final String JUDGE_STAGE = "world_draft_judge";
    private static final String IDENTIFY_STAGE = "world_draft_identify";
    private static final String FOCUS_STAGE = "world_draft_focus";
    private static final String FOCUS = PromptText.FOCUS.text().formatted(WorldFocus.MAX_PER_GROUP, WorldFocus.choices());
    /** 生成和独立验收共用的内容标准，避免将可选剧情误判为玩家已作出的决定。 */
    private static final String WORLD_CRITERIA = PromptText.CRITERIA.text();
    private static final String GENERATE = PromptText.DRAFT.text().formatted(MAX_DRAFT_CHARACTERS) + WORLD_CRITERIA;
    private static final String JUDGE = PromptText.JUDGE.text() + WORLD_CRITERIA;
    private static final String IDENTIFY = PromptText.METADATA.text().formatted(WorldbookDefinition.TYPE_ID_PATTERN, MAX_NAME);

    private static final String INVALID_GENERATION = CorrectionHints.DRAFT_FIELDS.formatted(MAX_DRAFT_CHARACTERS);

    private final ModelJsonProvider model;
    private final ObjectMapper mapper;

    /** 装配世界草案的模型协议适配器。
     * @param model 独立 JSON 模型调用入口
     * @param mapper 模型输入编码器
     */
    public WorldDraftModel(ModelJsonProvider model, ObjectMapper mapper) {
        this.model = model;
        this.mapper = mapper;
    }

    /** 每次玩家提交只识别一次，无法解析时仍能按玩家原话生成通用草案。
     * @param input 本次原始生成请求
     * @param previous 上一版已确认的指导
     */
    public WorldFocus select(GenerationInput input, WorldFocus previous) {
        JsonNode result;
        try {
            result = requestOnce(FOCUS_STAGE, FOCUS, Map.of("request", input, "previous", previous));
        } catch (NarrativeProviderException failure) {
            if (!failure.canRegenerate()) throw failure;
            return WorldFocus.EMPTY;
        }
        try {
            WorldFocus focus = WorldFocus.parse(result);
            DiagnosticLog.modelValidation(FOCUS_STAGE, "valid", "accepted", null, null, null);
            return focus;
        } catch (IllegalArgumentException invalid) {
            DiagnosticLog.modelValidation(FOCUS_STAGE, "invalid", "invalid_world_focus", "focus", null, null);
            return WorldFocus.EMPTY;
        }
    }

    /** 生成草案或纯对话回复，可修订的无效结果会带回给 GM 的修订意见。
     * @param input 已验收草案、对话和已有修订意见
     * @param allowReplyOnly 当前回合是否允许模型仅回复玩家
     * @param focus 本次选中的题材和玩法
     */
    public Generation generate(GenerationInput input, boolean allowReplyOnly, WorldFocus focus) {
        String instruction = GENERATE + focus.guidance(false) + PromptText.WORLD_STYLE.text() + focus.draftStyle();
        JsonNode result = requestOnce(GENERATION_STAGE, instruction, input);

        String reply = result.path("reply").textValue();
        if (reply == null || reply.isBlank()) {
            DiagnosticLog.modelValidation(GENERATION_STAGE, "invalid", "invalid_reply_text", "reply", null, null);
            return new Generation(null, null, INVALID_GENERATION);
        }
        JsonNode body = result.path("draft");
        if (body.isMissingNode() && allowReplyOnly) return new Generation(null, reply, null);
        String draft = body.textValue();
        int characters = draft == null ? 0 : draft.codePointCount(0, draft.length());
        if (draft == null || draft.isBlank() || characters > MAX_DRAFT_CHARACTERS) {
            String reason = characters > MAX_DRAFT_CHARACTERS ? "draft_too_long" : "invalid_draft_text";
            DiagnosticLog.modelValidation(GENERATION_STAGE, "invalid", reason, "draft", characters, MAX_DRAFT_CHARACTERS);
            return new Generation(null, null, INVALID_GENERATION);
        }
        return new Generation(draft, reply, null);
    }

    /** 验收候选草案，通过时返回空列表，退回时返回具体问题。
     * @param input 候选草案与对应的对话上下文
     * @param correction 上一次 Judge 调用失败后的协议修正提示，为空时不追加
     * @param focus 与生成阶段共用的参考方向
     */
    public List<String> review(ReviewInput input, String correction, WorldFocus focus) {
        JsonNode result = requestOnce(JUDGE_STAGE, JUDGE + focus.guidance(false) + "\n" + correction, input);
        String status = result.path("status").asText();
        if ("PASS".equals(status) && result.size() == 1) {
            DiagnosticLog.modelValidation(JUDGE_STAGE, "pass", null, null, null, null);
            return List.of();
        }
        JsonNode issues = result.path("issues");
        if ("REVISE".equals(status) && result.size() == 2 && issues.isArray() && !issues.isEmpty()) {
            List<String> messages = new ArrayList<>();
            for (JsonNode issue : issues) {
                if (!issue.isTextual() || issue.asText().isBlank()) {
                    DiagnosticLog.modelValidation(JUDGE_STAGE, "invalid", "invalid_judge_issue", "issues", null, null);
                    throw NarrativeProviderException.invalidOutput("Judge 返回了无效的修订意见，请重试", null);
                }
                messages.add(issue.asText().strip());
            }
            DiagnosticLog.modelValidation(JUDGE_STAGE, "revise", "draft_revision_requested", "issues", messages.size(), null);
            return messages;
        }
        DiagnosticLog.modelValidation(JUDGE_STAGE, "invalid", "invalid_judge_signal", "status", null, null);
        throw NarrativeProviderException.invalidOutput("Judge 未返回有效的验收信号，请重试", null);
    }

    /** 从已验收正文提取并校验保存需要的身份。
     * @param draft 已通过验收的完整正文
     * @param knownTypes 当前已使用的稳定世界类型 ID
     */
    public Identity identify(String draft, List<String> knownTypes) {
        JsonNode result = request(IDENTIFY_STAGE, IDENTIFY, Map.of("draft", draft, "knownTypes", knownTypes));
        String name = result.path("name").textValue();
        String type = result.path("type").textValue();
        boolean validType = WorldbookDefinition.isValidTypeId(type);
        if (!validType || name == null || name.isBlank() || name.strip().length() > MAX_NAME) {
            DiagnosticLog.modelValidation(IDENTIFY_STAGE, "invalid", "invalid_world_identity",
                    validType ? "name" : "type", null, validType ? MAX_NAME : 64);
            throw NarrativeProviderException.invalidOutput("无法从草案提取有效的世界名或类型，请重试保存", null);
        }
        return new Identity(name.strip(), type);
    }

    /** 编码本轮上下文，并读取模型返回的 JSON 对象。
     * @param operation 用于诊断的固定业务阶段标识
     * @param instruction 系统提示词
     * @param input 待编码的本轮上下文
     */
    private JsonNode request(String operation, String instruction, Object input) {
        return model.completeJson(operation, instruction, mapper.valueToTree(input).toString());
    }

    /** 编码生成或验收上下文，只消耗一次模型调用。
     * @param operation 模型调用的业务阶段
     * @param instruction 本轮输出约定
     * @param input 待编码的上下文
     */
    private JsonNode requestOnce(String operation, String instruction, Object input) {
        return model.completeJsonOnce(operation, instruction, mapper.valueToTree(input).toString());
    }

    /** 草案生成或纯对话结果。
     * @param draft 新的 Markdown 草案，纯对话或需要修订时为空
     * @param reply GM 给玩家的回复，需要修订时为空
     * @param revisionIssue 可用于自动修订的问题，成功时为空
     */
    public record Generation(String draft, String reply, String revisionIssue) {}

    /** 世界书保存所需的已校验身份。
     * @param name 世界书展示名
     * @param type 世界类型稳定 ID
     */
    public record Identity(String name, String type) {}

    /** 生成模型收到的会话和修订上下文。
     * @param acceptedDraft 上一个通过验收的正文，首次生成时为空字符串
     * @param history 已提交的玩家与 GM 消息
     * @param playerInput 玩家本轮输入
     * @param candidate 待修订的候选正文，无可用候选时为空字符串
     * @param issues 需要修订的具体问题，首次生成时为空列表
     */
    public record GenerationInput(String acceptedDraft, List<ConversationMessage> history, String playerInput,
                                   String candidate, List<String> issues) {}

    /** Judge 收到的候选正文和玩家要求来源。
     * @param draft 当前候选正文
     * @param acceptedDraft 上一版通过验收的正文，首次生成时为空字符串
     * @param history 已提交的玩家与 GM 消息
     * @param playerInput 玩家最新输入
     */
    public record ReviewInput(String draft, String acceptedDraft, List<ConversationMessage> history, String playerInput) {}
}
