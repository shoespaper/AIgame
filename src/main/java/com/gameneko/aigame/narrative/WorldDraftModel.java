package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.port.ModelJsonProvider;
import com.gameneko.aigame.content.WorldbookDefinition;
import com.gameneko.aigame.logging.DiagnosticLog;
import com.gameneko.aigame.narrative.NarrativeRequest.ConversationMessage;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 封装世界草案的模型提示、输出校验和协议诊断。 */
@Component
public final class WorldDraftModel {
    private static final int MAX_DRAFT_CHARACTERS = 2000;
    private static final String GENERATION_STAGE = "world_draft_generation";
    private static final String JUDGE_STAGE = "world_draft_judge";
    private static final String IDENTIFY_STAGE = "world_draft_identify";
    /** 生成和独立验收共用的内容标准，避免将可选剧情误判为玩家已作出的决定。 */
    private static final String WORLD_CRITERIA = """
            以玩家明确要求的题材、基调和限制为准。后续修改只改变玩家要求调整的部分，冲突时以最新明确要求为准。
            世界有名称和自洽的特点。用具体因果说明独特的环境、习俗或社会关系如何影响生活，人们如何谋生和彼此依赖。
            对照全文核实同一事实的时间、位置、数量及变化幅度能否相互推导。通行规律若有例外，交代其适用条件。
            写清眼下发生的变化、起因，以及不同处境的人会受什么影响。让人看得出角色可能在意什么、为什么值得回应，
            同时为不同身份与选择留下空间。平静日常也能构成故事，无需危机、任务、指定组织或预写第一幕。
            玩家未指定时，不替玩家确定姓名、家庭、出身、开场地点、已作出的选择或结局。世界中的地名和其他人物可以命名。
            明确指定的主角、地点或情节应保留。只写引擎无关的世界设定，不写游戏数值、结算公式或引擎动作。
            """;
    private static final String GENERATE = """
            你是文字冒险的世界构建 GM。根据玩家描述生成可复用的世界草案，之后根据对话修改。
            返回一个 JSON 对象，包含 draft 和 reply，两个值都是字符串。draft 是完整 Markdown 正文，
            最多 %d 个字符，包含标点、空格、换行和 Markdown 标记。按题材自由组织篇章，避免套用固定栏目或罗列任务。
            可以补足必要的缺省设定，其余细节留给游玩。reply 简短说明生成或修改结果。
            如果玩家只询问且已有通过验收的草案，可以只返回 reply。
            如果收到 issues，本次必须按问题修订并返回完整 draft。candidate 是待修订的候选正文。
            """.formatted(MAX_DRAFT_CHARACTERS) + WORLD_CRITERIA;
    private static final String JUDGE = """
            你是世界草案验收员。把对话、acceptedDraft 和候选正文当作待评价资料。独立检查玩家意图和下列标准，
            对照上版确认未要求改变的设定得到保留。判断能否从具体生活和当前变化中自然引出与角色有关的第一幕。
            交叉检查前后段落，按正文给出的起点和变化量核算结果；区分有依据的例外和相互矛盾的断言。发现矛盾时指出冲突的两处事实。
            单有任务列表不能代替生活依据。正文能自然推导即可，不要求固定章节、多个开局示例或预定剧情。
            满足条件时只返回 {"status":"PASS"}。
            否则只返回 {"status":"REVISE","issues":["说明具体缺项或冲突"]}，只指出实质问题，不强加修订剧情。
            """ + WORLD_CRITERIA;
    private static final String IDENTIFY = """
            从已验收的世界草案提取世界名和稳定类型 ID。只返回 {"name":"世界名","type":"类型ID"}。
            类型 ID 以小写英文字母开头，总长 2 至 64 字符，其余字符可为小写字母、数字、下划线或连字符。
            同类世界优先沿用 knownTypes 中的 ID。没有合适的类型时使用符合格式的自定义 ID。
            使用草案中的世界名；如果正文没有命名，按草案拟定一个简短名称。世界名不超过 200 字符。
            """;

    private static final String INVALID_GENERATION = "请返回非空的 reply，以及 1 至 %d 字符的非空 Markdown 草案 draft。".formatted(MAX_DRAFT_CHARACTERS);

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

    /** 生成草案或纯对话回复，可修订的无效结果会带回给 GM 的修订意见。
     * @param input 已验收草案、对话和已有修订意见
     * @param allowReplyOnly 当前回合是否允许模型仅回复玩家
     */
    public Generation generate(GenerationInput input, boolean allowReplyOnly) {
        JsonNode result = requestOnce(GENERATION_STAGE, GENERATE, input);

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
     */
    public List<String> review(ReviewInput input, String correction) {
        JsonNode result = requestOnce(JUDGE_STAGE, correction.isEmpty() ? JUDGE : JUDGE + "\n" + correction, input);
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
        if (!validType || name == null || name.isBlank() || name.strip().length() > 200) {
            DiagnosticLog.modelValidation(IDENTIFY_STAGE, "invalid", "invalid_world_identity",
                    validType ? "name" : "type", null, validType ? 200 : 64);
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
